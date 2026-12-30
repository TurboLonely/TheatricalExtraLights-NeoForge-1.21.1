package com.github.dumann089.theatricalextralights.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/**
 * Isolates {@link Minecraft} references away from common classes that also load on dedicated servers.
 */
public final class ClientOnlyHelpers {

    private ClientOnlyHelpers() {
    }

    public static void spawnInvisibleLightMarker(Level level, BlockPos pos, RandomSource random, Item heldMarkerItem) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getMainHandItem().getItem() == heldMarkerItem) {
            for (int i = 0; i < 5; i++) {
                double offsetX = (random.nextDouble() - 0.5) * 0.4;
                double offsetY = (random.nextDouble() - 0.5) * 0.4 + 0.7;
                double offsetZ = (random.nextDouble() - 0.5) * 0.4;
                level.addParticle(ParticleTypes.END_ROD,
                        pos.getX() + 0.5 + offsetX,
                        pos.getY() + offsetY,
                        pos.getZ() + 0.5 + offsetZ,
                        0, 0, 0);
            }
        }
    }

    public static double getClientRenderDistanceBlocks(double altitudeMargin, double fallback) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            return mc.options.getEffectiveRenderDistance() * 16.0 + altitudeMargin;
        }
        return fallback;
    }

    public static boolean isWithinClientDistanceSq(double x, double y, double z, double maxDistSq) {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.player != null && mc.player.distanceToSqr(x, y, z) <= maxDistSq;
    }

    public static float getClientFlameParticleScale(double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return 1.0f;
        }
        double dist = Math.sqrt(mc.player.distanceToSqr(x, y, z));
        return (float) Math.min(2.75, Math.max(1.0, 1.0 + dist * 0.012));
    }
}
