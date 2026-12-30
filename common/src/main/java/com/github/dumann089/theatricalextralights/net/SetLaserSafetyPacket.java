package com.github.dumann089.theatricalextralights.net;

import com.github.dumann089.theatricalextralights.blockentities.LaserBlockEntity;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.function.Supplier;

/** Client → server: engage or release the emergency stop of a laser. */
public class SetLaserSafetyPacket {

    private final BlockPos pos;
    private final boolean emergencyStop;

    public SetLaserSafetyPacket(BlockPos pos, boolean emergencyStop) {
        this.pos = pos;
        this.emergencyStop = emergencyStop;
    }

    public static SetLaserSafetyPacket decode(FriendlyByteBuf buf) {
        return new SetLaserSafetyPacket(buf.readBlockPos(), buf.readBoolean());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(emergencyStop);
    }

    public void handle(Supplier<NetworkManager.PacketContext> contextSupplier) {
        NetworkManager.PacketContext ctx = contextSupplier.get();
        ctx.queue(() -> {
            BlockEntity be = PacketSecurity.getAuthorizedBlockEntity(ctx.getPlayer(), pos);
            if (be instanceof LaserBlockEntity laser) {
                laser.setEmergencyStop(emergencyStop);
            }
        });
    }
}
