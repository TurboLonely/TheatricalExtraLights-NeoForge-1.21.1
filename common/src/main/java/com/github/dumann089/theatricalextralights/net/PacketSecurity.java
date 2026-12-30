package com.github.dumann089.theatricalextralights.net;

import com.github.dumann089.theatricalextralights.util.TheatricalNetworkAccess;
import dev.imabad.theatrical.api.dmx.BelongsToNetwork;
import dev.imabad.theatrical.util.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Shared server-side authorization &amp; sanitization helper for Extra Lights C2S packets.
 */
public final class PacketSecurity {

    private static final double MAX_CONFIGURE_DIST_SQR = 64.0 * 64.0;

    private PacketSecurity() {
    }

    @Nullable
    public static BlockEntity getAuthorizedBlockEntity(@Nullable Player player, @Nullable BlockPos pos) {
        if (!(player instanceof ServerPlayer serverPlayer) || pos == null) {
            return null;
        }
        ServerLevel level = serverPlayer.serverLevel();
        if (serverPlayer.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_CONFIGURE_DIST_SQR) {
            return null;
        }
        if (!level.isLoaded(pos)) {
            return null;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            return null;
        }
        if (be instanceof BelongsToNetwork belongsToNetwork) {
            UUID networkId = belongsToNetwork.getNetworkId();
            if (networkId != null && !UUIDUtil.NULL.equals(networkId)
                    && !TheatricalNetworkAccess.canPlayerConfigure(serverPlayer, level, networkId)) {
                return null;
            }
        }
        return be;
    }

    public static boolean canAssignNetwork(@Nullable Player player, @Nullable UUID targetNetworkId) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        if (targetNetworkId == null || UUIDUtil.NULL.equals(targetNetworkId)) {
            return true;
        }
        return TheatricalNetworkAccess.canPlayerConfigure(serverPlayer, serverPlayer.serverLevel(), targetNetworkId);
    }

    public static float clampFinite(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Mth.clamp(value, min, max);
    }
}
