package com.github.dumann089.theatricalextralights.client.blockentities;

import com.github.dumann089.theatricalextralights.TheatricalExtraLights;
import com.github.dumann089.theatricalextralights.blockentities.LedFacadeBlockEntity;
import com.github.dumann089.theatricalextralights.client.IrisCompat;
import com.github.dumann089.theatricalextralights.client.render.LedFacadeRenderTypes;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Rendu de la façade LED (calqué sur les panneaux du mod) :
 * <ul>
 *   <li><b>Éteints</b> : {@link RenderType#entityCutout} + lumière du monde → surface de bloc
 *       normale (invisible dans le noir).</li>
 *   <li><b>Allumés</b> : plein-bright sans ombrage (couleurs vives) + émission Shimmer.</li>
 * </ul>
 * Le <b>lissage</b> n'est pas un filtre de texture mais un traitement morphologique : le motif
 * est suréchantillonné (résolution virtuelle {@code res*scale}) puis les pixels sont arrondis /
 * reliés (flou box du masque + seuil, couleur moyennée sur les LED voisines). Le niveau contrôle
 * la résolution virtuelle, le rayon de connexion et le seuil.
 */
public class LedFacadeRenderer extends ExtraLightsRenderer<LedFacadeBlockEntity> {

    private static final int STALE_FRAMES = 600;
    private static final float OUT = 0.02f;
    private static final float LIT_OUT = 0.026f;
    private static final int OFF_GREY = 0xFF2A2A2A; // gris LED éteint (natif ABGR, symétrique)
    private static final int MAX_VRES = 256;        // borne la texture virtuelle
    private static final ResourceLocation GEAR_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(TheatricalExtraLights.MOD_ID, "textures/gui/led_facade_gear.png");

    private static final Map<BlockPos, Panel> panels = new HashMap<>();
    private static long frame;

    // Reusable scratch buffers to avoid ~30 MB/s GC churn on animated LED facades.
    private static int scratchVRes = 0;
    private static float[] sBufMask, sBufR, sBufG, sBufB;
    private static float[] sSumMask, sSumR, sSumG, sSumB;
    private static float[] sBoxH, sBoxPre;
    private static int[] sOutPixels;

    public LedFacadeRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    public static void clearAll() {
        if (panels.isEmpty()) {
            LedFacadeRenderTypes.clear();
            return;
        }
        for (Panel panel : panels.values()) {
            release(panel);
        }
        panels.clear();
        LedFacadeRenderTypes.clear();
    }

    private static void ensureScratch(int vRes) {
        if (scratchVRes == vRes) {
            return;
        }
        int n = vRes * vRes;
        scratchVRes = vRes;
        sBufMask = new float[n];
        sBufR = new float[n];
        sBufG = new float[n];
        sBufB = new float[n];
        sSumMask = new float[n];
        sSumR = new float[n];
        sSumG = new float[n];
        sSumB = new float[n];
        sBoxH = new float[n];
        sBoxPre = new float[vRes + 1];
        sOutPixels = new int[n];
    }

    @Override
    public void render(LedFacadeBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource multiBufferSource, int packedLight, int packedOverlay) {
        if (be.getLevel() == null) {
            return;
        }
        Direction front = be.getBlockState().getValue(HorizontalDirectionalBlock.FACING).getOpposite();
        Matrix4f matrix = poseStack.last().pose();
        int worldLight = LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos());

        if (be.hasActivePixels()) {
            Panel panel = acquirePanel(be);
            VertexConsumer off = multiBufferSource.getBuffer(RenderType.entityCutout(panel.offLocation));
            emitFace(off, matrix, worldLight, true, front, OUT, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f);
            if (!IrisCompat.isRenderingShadowPass()) {
                VertexConsumer lit = multiBufferSource.getBuffer(LedFacadeRenderTypes.surface(panel.litLocation));
                emitFace(lit, matrix, LightTexture.FULL_BRIGHT, false, front, LIT_OUT, 0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f);
            }
        } else {
            VertexConsumer vc = multiBufferSource.getBuffer(RenderType.entityCutout(GEAR_TEXTURE));
            emitFace(vc, matrix, worldLight, true, front, OUT, 0.34f, 0.34f, 0.66f, 0.66f, 0f, 0f, 1f, 1f);
        }

        sweep();
    }

    private void emitFace(VertexConsumer vc, Matrix4f m, int light, boolean entityFormat, Direction facing, float depth,
                          float pu0, float pv0, float pu1, float pv1,
                          float tu0, float tv0, float tu1, float tv1) {
        float ox, oy, oz, rx, rz, nx, nz;
        switch (facing) {
            case SOUTH -> { ox = 0;          oy = 1; oz = 1 - depth; rx = 1;  rz = 0;  nx = 0;  nz = 1; }
            case WEST  -> { ox = depth;      oy = 1; oz = 0;         rx = 0;  rz = 1;  nx = -1; nz = 0; }
            case EAST  -> { ox = 1 - depth;  oy = 1; oz = 1;         rx = 0;  rz = -1; nx = 1;  nz = 0; }
            default    -> { ox = 1;          oy = 1; oz = depth;     rx = -1; rz = 0;  nx = 0;  nz = -1; } // NORTH
        }
        vertex(vc, m, light, entityFormat, nx, nz, ox + rx * pu0, oy - pv0, oz + rz * pu0, tu0, tv0);
        vertex(vc, m, light, entityFormat, nx, nz, ox + rx * pu1, oy - pv0, oz + rz * pu1, tu1, tv0);
        vertex(vc, m, light, entityFormat, nx, nz, ox + rx * pu1, oy - pv1, oz + rz * pu1, tu1, tv1);
        vertex(vc, m, light, entityFormat, nx, nz, ox + rx * pu0, oy - pv1, oz + rz * pu0, tu0, tv1);
    }

    private void vertex(VertexConsumer vc, Matrix4f m, int light, boolean entityFormat, float nx, float nz,
                        float x, float y, float z, float u, float v) {
        var vb = vc.addVertex(m, x, y, z).setColor(255, 255, 255, 255).setUv(u, v);
        if (entityFormat) {
            vb.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0f, nz);
        } else {
            vb.setLight(light);
        }
    }

    @Override
    public void renderModel(LedFacadeBlockEntity be, PoseStack poseStack, VertexConsumer vertexConsumer,
                            Direction facing, float partialTicks, boolean isFlipped, BlockState blockState,
                            boolean isHanging, int packedLight, int packedOverlay) {
    }

    @Override
    public void preparePoseStack(LedFacadeBlockEntity be, PoseStack poseStack, Direction facing,
                                 float partialTicks, boolean isFlipped, BlockState blockState, boolean isHanging) {
    }

    // ─── Paramètres de lissage par niveau ──────────────────────────────────────

    private static int scaleFor(int smoothing) {
        return switch (smoothing) {
            case 1 -> 4;   // doux  (res*4, ex. 32 → 128)
            case 2 -> 8;   // très doux (res*8, ex. 32 → 256)
            default -> 1;  // net
        };
    }

    private static int radiusFor(int smoothing) {
        return switch (smoothing) {
            case 1 -> 3;
            case 2 -> 6;
            default -> 0;
        };
    }

    private static float thresholdFor(int smoothing) {
        return switch (smoothing) {
            case 1 -> 0.45f;
            case 2 -> 0.42f;
            default -> 0.5f;
        };
    }

    // ─── Textures dynamiques par façade (éteinte + allumée) ────────────────────

    private Panel acquirePanel(LedFacadeBlockEntity be) {
        BlockPos pos = be.getBlockPos();
        int res = Math.max(1, be.getResolution());
        int sm = be.getSmoothing();
        int scale = scaleFor(sm);
        int vRes = Math.min(res * scale, MAX_VRES);

        Panel panel = panels.get(pos);
        if (panel == null || panel.vRes != vRes) {
            if (panel != null) {
                release(panel);
            }
            panel = new Panel();
            panel.resolution = res;
            panel.vRes = vRes;
            String key = "led_facade/" + Long.toHexString(pos.asLong());
            panel.offLocation = ResourceLocation.fromNamespaceAndPath(TheatricalExtraLights.MOD_ID, key + "_off");
            panel.litLocation = ResourceLocation.fromNamespaceAndPath(TheatricalExtraLights.MOD_ID, key + "_lit");
            panel.offTexture = new DynamicTexture(vRes, vRes, false);
            panel.litTexture = new DynamicTexture(vRes, vRes, false);
            Minecraft.getInstance().getTextureManager().register(panel.offLocation, panel.offTexture);
            Minecraft.getInstance().getTextureManager().register(panel.litLocation, panel.litTexture);
            panel.offSig = Integer.MIN_VALUE;
            panel.litSig = Integer.MIN_VALUE;
            panels.put(pos, panel);
        }

        int radius = radiusFor(sm);
        float threshold = thresholdFor(sm);
        boolean linear = sm >= 1;

        int offSig = (res * 31 + be.getActivePixels().hashCode()) * 31 + sm;
        if (offSig != panel.offSig) {
            writeInts(panel.offTexture, buildSmoothed(be, res, scale, vRes, radius, threshold, false), vRes);
            panel.offTexture.upload();
            panel.offTexture.setFilter(linear, false);
            panel.offSig = offSig;
        }
        int litSig = offSig * 31 + be.getColorVersion();
        if (litSig != panel.litSig) {
            writeInts(panel.litTexture, buildSmoothed(be, res, scale, vRes, radius, threshold, true), vRes);
            panel.litTexture.upload();
            panel.litTexture.setFilter(linear, false);
            panel.litSig = litSig;
        }
        panel.lastAccess = frame;
        return panel;
    }

    private int[] buildSmoothed(LedFacadeBlockEntity be, int res, int scale, int vRes,
                                int radius, float threshold, boolean lit) {
        ensureScratch(vRes);
        Arrays.fill(sBufMask, 0f);
        Arrays.fill(sOutPixels, 0);
        if (lit) {
            Arrays.fill(sBufR, 0f);
            Arrays.fill(sBufG, 0f);
            Arrays.fill(sBufB, 0f);
        }

        for (int vy = 0; vy < vRes; vy++) {
            int sy = (vy * res) / vRes;
            int rowBase = vy * vRes;
            int srcRow = sy * res;
            for (int vx = 0; vx < vRes; vx++) {
                int idx = srcRow + (vx * res) / vRes;
                if (lit) {
                    int argb = be.getPixelArgb(idx);
                    if (be.isPixelActive(idx) && (argb & 0xFFFFFF) != 0) {
                        int p = rowBase + vx;
                        sBufMask[p] = 1f;
                        sBufR[p] = (argb >> 16) & 0xFF;
                        sBufG[p] = (argb >> 8) & 0xFF;
                        sBufB[p] = argb & 0xFF;
                    }
                } else if (be.isPixelActive(idx)) {
                    sBufMask[rowBase + vx] = 1f;
                }
            }
        }

        if (scale == 1 || radius <= 0) {
            int len = vRes * vRes;
            for (int p = 0; p < len; p++) {
                if (sBufMask[p] > 0f) {
                    sOutPixels[p] = lit ? nativeAbgr((int) sBufR[p], (int) sBufG[p], (int) sBufB[p]) : OFF_GREY;
                }
            }
            return sOutPixels;
        }

        boxSum(sBufMask, sSumMask, vRes, radius);
        if (lit) {
            boxSum(sBufR, sSumR, vRes, radius);
            boxSum(sBufG, sSumG, vRes, radius);
            boxSum(sBufB, sSumB, vRes, radius);
        }

        for (int vy = 0; vy < vRes; vy++) {
            int loy = Math.max(0, vy - radius), hiy = Math.min(vRes - 1, vy + radius);
            int yCount = hiy - loy + 1;
            int row = vy * vRes;
            for (int vx = 0; vx < vRes; vx++) {
                int o = row + vx;
                int lox = Math.max(0, vx - radius), hix = Math.min(vRes - 1, vx + radius);
                int count = (hix - lox + 1) * yCount;
                float coverage = sSumMask[o] / count;
                if (coverage >= threshold) {
                    if (lit) {
                        float wsum = sSumMask[o];
                        sOutPixels[o] = wsum > 0f
                                ? nativeAbgr((int) (sSumR[o] / wsum), (int) (sSumG[o] / wsum), (int) (sSumB[o] / wsum))
                                : nativeAbgr(255, 255, 255);
                    } else {
                        sOutPixels[o] = OFF_GREY;
                    }
                }
            }
        }
        return sOutPixels;
    }

    /** Somme box (2r+1)² séparable via préfixes — O(V²), indépendant du rayon, zéro allocation. */
    private static void boxSum(float[] src, float[] out, int vRes, int r) {
        float[] h = sBoxH;
        float[] pre = sBoxPre;
        for (int y = 0; y < vRes; y++) {
            int row = y * vRes;
            pre[0] = 0f;
            for (int x = 0; x < vRes; x++) {
                pre[x + 1] = pre[x] + src[row + x];
            }
            for (int x = 0; x < vRes; x++) {
                int lo = Math.max(0, x - r), hi = Math.min(vRes - 1, x + r);
                h[row + x] = pre[hi + 1] - pre[lo];
            }
        }
        for (int x = 0; x < vRes; x++) {
            pre[0] = 0f;
            for (int y = 0; y < vRes; y++) {
                pre[y + 1] = pre[y] + h[y * vRes + x];
            }
            for (int y = 0; y < vRes; y++) {
                int lo = Math.max(0, y - r), hi = Math.min(vRes - 1, y + r);
                out[y * vRes + x] = pre[hi + 1] - pre[lo];
            }
        }
    }

    private static int nativeAbgr(int r, int g, int b) {
        return 0xFF000000 | (b << 16) | (g << 8) | r;
    }

    private static void writeInts(DynamicTexture texture, int[] px, int vRes) {
        NativeImage image = texture.getPixels();
        if (image == null) {
            return;
        }
        for (int y = 0; y < vRes; y++) {
            int row = y * vRes;
            for (int x = 0; x < vRes; x++) {
                image.setPixelRGBA(x, y, px[row + x]);
            }
        }
    }

    private static void sweep() {
        frame++;
        if (frame % 200 != 0 || panels.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<BlockPos, Panel>> it = panels.entrySet().iterator();
        while (it.hasNext()) {
            Panel panel = it.next().getValue();
            if (frame - panel.lastAccess > STALE_FRAMES) {
                release(panel);
                it.remove();
            }
        }
    }

    private static void release(Panel panel) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            if (panel.offLocation != null) mc.getTextureManager().release(panel.offLocation);
            if (panel.litLocation != null) mc.getTextureManager().release(panel.litLocation);
        }
        if (panel.litLocation != null) LedFacadeRenderTypes.remove(panel.litLocation);
        if (panel.offTexture != null) panel.offTexture.close();
        if (panel.litTexture != null) panel.litTexture.close();
    }

    private static final class Panel {
        DynamicTexture offTexture, litTexture;
        ResourceLocation offLocation, litLocation;
        int resolution;
        int vRes;
        int offSig, litSig;
        long lastAccess;
    }
}
