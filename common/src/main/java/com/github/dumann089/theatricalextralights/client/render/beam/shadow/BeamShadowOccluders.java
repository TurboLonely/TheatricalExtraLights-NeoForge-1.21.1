package com.github.dumann089.theatricalextralights.client.render.beam.shadow;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Light-space 2D block-depth shadow map + exact interpolated entity AABBs for volumetric beams
 * and gobo projection.
 *
 * <p>Replaces the legacy coarse 3D voxel occupancy grid: casting one early-terminating Amanatides
 * &amp; Woo 3D DDA ray per shadow-map texel catches every 1-block-thick wall at any cone angle
 * (including wide 45–65 deg LED Fountain / PAR56 cones) with constant O(1) GPU lookup cost and
 * zero wall-bleeding shadows.
 */
public final class BeamShadowOccluders {

    /** Shadow map resolution per axis (RES x RES 16-bit axial depth in RG channels). */
    public static final int RES = 64;
    public static final int MAX_BOXES = 8;
    private static final float MAX_SHADOW_DIST = 96.0f;
    private static final int REBUILD_TICKS = 10;
    private static final int MIN_MOVING_REBUILD_TICKS = 2;
    private static final long EXPIRE_TICKS = 200;

    /** Immutable snapshot pushed to shader uniforms (safe across deferred LazyRenderer passes). */
    public record Snapshot(int textureId, float maxDist, int res, List<AABB> boxes) {
    }

    private record CacheKey(long packedPos, int facetId) {
    }

    private static final class Entry {
        DynamicTexture texture;
        NativeImage image;
        double originX, originY, originZ;
        double dirX, dirY, dirZ;
        double uX, uY, uZ;
        float tanHalfAngle;
        float baseRadius;
        float widthScale;
        float heightScale;
        float maxDist = 1.0f;
        long lastBuildTick = Long.MIN_VALUE;
        long lastUseTick;
        long lastEntityFrame = Long.MIN_VALUE;
        List<AABB> cachedBoxes = List.of();

        boolean matchesGeometry(Vec3 origin, Vec3 dir, Vec3 axisU, float tan, float baseR,
                                float wScale, float hScale, float dist) {
            double odx = origin.x - originX;
            double ody = origin.y - originY;
            double odz = origin.z - originZ;
            if (odx * odx + ody * ody + odz * odz > 0.0025) return false;
            if (dir.x * dirX + dir.y * dirY + dir.z * dirZ < 0.99985) return false;
            if (axisU.x * uX + axisU.y * uY + axisU.z * uZ < 0.9995) return false;
            if (Math.abs(tan - tanHalfAngle) > Math.max(0.005f, tan * 0.02f)) return false;
            if (Math.abs(baseR - baseRadius) > 0.02f) return false;
            if (Math.abs(wScale - widthScale) > 0.02f || Math.abs(hScale - heightScale) > 0.02f) return false;
            return dist <= maxDist + 0.5f && maxDist <= dist * 1.5f + 8.0f;
        }
    }

    private static final Map<CacheKey, Entry> CACHE = new HashMap<>();
    private static final List<AABB> SCRATCH_BOXES = new ArrayList<>(32);
    private static final double[] SCRATCH_DISTS = new double[64];
    private static final int[] SCRATCH_ORDER = new int[64];
    private static long lastSweepTick;
    private static long frameCounter;

    private BeamShadowOccluders() {
    }

    public static void beginFrame() {
        frameCounter++;
    }

    public static Snapshot get(Level level, BlockPos fixture, Vec3 origin, Vec3 dir, Vec3 axisU, Vec3 axisV,
                               float length, float tanHalfAngle, float baseRadius,
                               float widthScale, float heightScale, float partialTick, int facetId) {
        long tick = level.getGameTime();
        CacheKey key = new CacheKey(fixture.asLong(), facetId);
        Entry e = CACHE.computeIfAbsent(key, k -> new Entry());
        e.lastUseTick = tick;

        float safeTan = Math.max(tanHalfAngle, 1.0e-4f);
        float safeBaseR = Math.max(baseRadius, 0.0f);
        float safeW = Math.max(widthScale, 0.05f);
        float safeH = Math.max(heightScale, 0.05f);
        float shadowDist = Mth.clamp(length, 4.0f, MAX_SHADOW_DIST);

        long age = tick - e.lastBuildTick;
        boolean needsRebuild = e.texture == null
                || age < 0
                || age >= REBUILD_TICKS
                || (age >= MIN_MOVING_REBUILD_TICKS
                    && !e.matchesGeometry(origin, dir, axisU, safeTan, safeBaseR, safeW, safeH, shadowDist));
        if (needsRebuild) {
            rebuildDepthMap(level, fixture, e, origin, dir, axisU, axisV, shadowDist, safeTan, safeBaseR, safeW, safeH);
            e.lastBuildTick = tick;
        }

        if (e.lastEntityFrame != frameCounter) {
            e.cachedBoxes = collectEntities(level, origin, dir, shadowDist, safeTan, safeBaseR, safeW, safeH, partialTick);
            e.lastEntityFrame = frameCounter;
        }

        if (tick < lastSweepTick || tick - lastSweepTick > 100) {
            lastSweepTick = tick;
            sweep(tick);
        }
        return new Snapshot(e.texture.getId(), e.maxDist, RES, e.cachedBoxes);
    }

    private static void rebuildDepthMap(Level level, BlockPos fixture, Entry e,
                                        Vec3 origin, Vec3 dir, Vec3 axisU, Vec3 axisV,
                                        float shadowDist, float tanHalfAngle, float baseRadius,
                                        float widthScale, float heightScale) {
        e.originX = origin.x;
        e.originY = origin.y;
        e.originZ = origin.z;
        e.dirX = dir.x;
        e.dirY = dir.y;
        e.dirZ = dir.z;
        e.uX = axisU.x;
        e.uY = axisU.y;
        e.uZ = axisU.z;
        e.tanHalfAngle = tanHalfAngle;
        e.baseRadius = baseRadius;
        e.widthScale = widthScale;
        e.heightScale = heightScale;
        e.maxDist = shadowDist;

        if (e.image == null) {
            e.image = new NativeImage(NativeImage.Format.RGBA, RES, RES, false);
            e.texture = new DynamicTexture(e.image);
            e.texture.setFilter(false, false); // Strict GL_NEAREST for 16-bit RG depth encoding
        }
        NativeImage img = e.image;

        double ox = origin.x, oy = origin.y, oz = origin.z;
        double dx = dir.x, dy = dir.y, dz = dir.z;
        double ux = axisU.x, uy = axisU.y, uz = axisU.z;
        double vx = axisV.x, vy = axisV.y, vz = axisV.z;

        double baseUW = baseRadius * widthScale;
        double baseVH = baseRadius * heightScale;
        double spanUW = shadowDist * tanHalfAngle * widthScale;
        double spanVH = shadowDist * tanHalfAngle * heightScale;
        double sStart = Math.min(0.45 / shadowDist, 0.25);

        int fx = fixture.getX(), fy = fixture.getY(), fz = fixture.getZ();
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();

        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int cachedChunkX = Integer.MIN_VALUE;
        int cachedChunkZ = Integer.MIN_VALUE;
        ChunkAccess cachedChunk = null;

        for (int iy = 0; iy < RES; iy++) {
            double ny = ((iy + 0.5) / RES) * 2.0 - 1.0;
            double ny2 = ny * ny;
            for (int ix = 0; ix < RES; ix++) {
                double nx = ((ix + 0.5) / RES) * 2.0 - 1.0;
                // Slight margin outside unit circle so 2x2 PCF taps on the rim stay clean
                if (nx * nx + ny2 > 1.12) {
                    img.setPixelRGBA(ix, iy, 0xFF00FFFF); // R=255, G=255 -> 1.0 (unoccluded)
                    continue;
                }

                // Ray p(s) = p0 + s * R, s in [0, 1], with dot(p(s) - origin, dir) == s * shadowDist
                double p0x = ox + ux * (nx * baseUW) + vx * (ny * baseVH);
                double p0y = oy + uy * (nx * baseUW) + vy * (ny * baseVH);
                double p0z = oz + uz * (nx * baseUW) + vz * (ny * baseVH);

                double rx = dx * shadowDist + ux * (nx * spanUW) + vx * (ny * spanVH);
                double ry = dy * shadowDist + uy * (nx * spanUW) + vy * (ny * spanVH);
                double rz = dz * shadowDist + uz * (nx * spanUW) + vz * (ny * spanVH);

                double s = sStart;
                double px = p0x + rx * s;
                double py = p0y + ry * s;
                double pz = p0z + rz * s;

                int bx = Mth.floor(px);
                int by = Mth.floor(py);
                int bz = Mth.floor(pz);

                int stepX, stepY, stepZ;
                double tMaxX, tMaxY, tMaxZ;
                double tDeltaX, tDeltaY, tDeltaZ;

                if (rx > 1.0e-7) {
                    stepX = 1;
                    tDeltaX = 1.0 / rx;
                    tMaxX = s + ((bx + 1) - px) * tDeltaX;
                } else if (rx < -1.0e-7) {
                    stepX = -1;
                    tDeltaX = -1.0 / rx;
                    tMaxX = s + (px - bx) * tDeltaX;
                } else {
                    stepX = 0;
                    tDeltaX = Double.POSITIVE_INFINITY;
                    tMaxX = Double.POSITIVE_INFINITY;
                }

                if (ry > 1.0e-7) {
                    stepY = 1;
                    tDeltaY = 1.0 / ry;
                    tMaxY = s + ((by + 1) - py) * tDeltaY;
                } else if (ry < -1.0e-7) {
                    stepY = -1;
                    tDeltaY = -1.0 / ry;
                    tMaxY = s + (py - by) * tDeltaY;
                } else {
                    stepY = 0;
                    tDeltaY = Double.POSITIVE_INFINITY;
                    tMaxY = Double.POSITIVE_INFINITY;
                }

                if (rz > 1.0e-7) {
                    stepZ = 1;
                    tDeltaZ = 1.0 / rz;
                    tMaxZ = s + ((bz + 1) - pz) * tDeltaZ;
                } else if (rz < -1.0e-7) {
                    stepZ = -1;
                    tDeltaZ = -1.0 / rz;
                    tMaxZ = s + (pz - bz) * tDeltaZ;
                } else {
                    stepZ = 0;
                    tDeltaZ = Double.POSITIVE_INFINITY;
                    tMaxZ = Double.POSITIVE_INFINITY;
                }

                double hitS = 1.0;
                int maxSteps = 256;
                while (s < 1.0 && maxSteps-- > 0) {
                    if (by >= minY && by < maxY) {
                        int dxf = bx - fx;
                        int dyf = by - fy;
                        int dzf = bz - fz;
                        if (dxf * dxf + dyf * dyf + dzf * dzf > 1) {
                            int cx = bx >> 4;
                            int cz = bz >> 4;
                            if (cx != cachedChunkX || cz != cachedChunkZ) {
                                cachedChunkX = cx;
                                cachedChunkZ = cz;
                                cachedChunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                            }
                            if (cachedChunk != null) {
                                mp.set(bx, by, bz);
                                BlockState state = cachedChunk.getBlockState(mp);
                                if (!state.isAir() && (state.isSolidRender(level, mp)
                                        || (!state.getCollisionShape(level, mp).isEmpty() && state.getLightBlock(level, mp) > 0))) {
                                    hitS = s;
                                    break;
                                }
                            }
                        }
                    }

                    if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                        s = tMaxX;
                        tMaxX += tDeltaX;
                        bx += stepX;
                    } else if (tMaxY < tMaxZ) {
                        s = tMaxY;
                        tMaxY += tDeltaY;
                        by += stepY;
                    } else {
                        s = tMaxZ;
                        tMaxZ += tDeltaZ;
                        bz += stepZ;
                    }
                }

                int encoded = (int) Math.round(Mth.clamp(hitS, 0.0, 1.0) * 65535.0);
                int hi = (encoded >> 8) & 0xFF; // R
                int lo = encoded & 0xFF;        // G
                img.setPixelRGBA(ix, iy, 0xFF000000 | (lo << 8) | hi);
            }
        }
        e.texture.upload();
        e.texture.setFilter(false, false);
    }

    private static List<AABB> collectEntities(Level level, Vec3 origin, Vec3 dir, float length,
                                              float tanHalfAngle, float baseRadius,
                                              float widthScale, float heightScale, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();

        float maxScale = Math.max(widthScale, heightScale);
        float endRadius = Math.min(length * tanHalfAngle + baseRadius, MAX_SHADOW_DIST * 1.5f) * maxScale;
        double margin = endRadius + 1.5;
        Vec3 end = origin.add(dir.scale(length));
        AABB queryBox = new AABB(
                Math.min(origin.x, end.x) - margin, Math.min(origin.y, end.y) - margin, Math.min(origin.z, end.z) - margin,
                Math.max(origin.x, end.x) + margin, Math.max(origin.y, end.y) + margin, Math.max(origin.z, end.z) + margin
        );

        List<Entity> found = level.getEntities((Entity) null, queryBox,
                en -> en.isAlive() && !en.isSpectator() && !en.isInvisible() && !(firstPerson && en == camera));
        if (found.isEmpty()) {
            return List.of();
        }

        SCRATCH_BOXES.clear();
        int count = 0;
        for (Entity en : found) {
            if (count >= SCRATCH_DISTS.length) {
                break;
            }
            AABB box = en.getBoundingBox();
            // Partial-tick interpolate entity AABB so moving entities match their rendered mesh cleanly
            double ix = Mth.lerp(partialTick, en.xOld, en.getX()) - en.getX();
            double iy = Mth.lerp(partialTick, en.yOld, en.getY()) - en.getY();
            double iz = Mth.lerp(partialTick, en.zOld, en.getZ()) - en.getZ();
            if (Math.abs(ix) > 1.0e-5 || Math.abs(iy) > 1.0e-5 || Math.abs(iz) > 1.0e-5) {
                box = box.move(ix, iy, iz);
            }

            double cx = (box.minX + box.maxX) * 0.5;
            double cy = (box.minY + box.maxY) * 0.5;
            double cz = (box.minZ + box.maxZ) * 0.5;
            double dx = cx - origin.x, dy = cy - origin.y, dz = cz - origin.z;
            double z = dx * dir.x + dy * dir.y + dz * dir.z;
            if (z < 0.25 || z > length) continue;
            double px = dx - dir.x * z, py = dy - dir.y * z, pz = dz - dir.z * z;
            double radialSq = px * px + py * py + pz * pz;
            double reach = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize())) * 0.5;
            double allowed = (baseRadius + z * tanHalfAngle) * maxScale + reach;
            if (radialSq > allowed * allowed) continue;

            SCRATCH_BOXES.add(box);
            SCRATCH_DISTS[count] = z;
            SCRATCH_ORDER[count] = count;
            count++;
        }

        if (count == 0) {
            return List.of();
        }
        // Insertion sort nearest-to-light first
        for (int i = 1; i < count; i++) {
            int keyIdx = SCRATCH_ORDER[i];
            double keyDist = SCRATCH_DISTS[keyIdx];
            int j = i - 1;
            while (j >= 0 && SCRATCH_DISTS[SCRATCH_ORDER[j]] > keyDist) {
                SCRATCH_ORDER[j + 1] = SCRATCH_ORDER[j];
                j--;
            }
            SCRATCH_ORDER[j + 1] = keyIdx;
        }

        int take = Math.min(MAX_BOXES, count);
        List<AABB> result = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            result.add(SCRATCH_BOXES.get(SCRATCH_ORDER[i]));
        }
        return result;
    }

    private static void sweep(long tick) {
        Iterator<Map.Entry<CacheKey, Entry>> it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (tick - e.lastUseTick > EXPIRE_TICKS) {
                if (e.texture != null) e.texture.close();
                it.remove();
            }
        }
    }

    /** Frees all shadow textures (call on world unload / disconnect). */
    public static void clear() {
        for (Entry e : CACHE.values()) {
            if (e.texture != null) e.texture.close();
        }
        CACHE.clear();
        lastSweepTick = Long.MIN_VALUE;
        frameCounter = 0;
    }
}
