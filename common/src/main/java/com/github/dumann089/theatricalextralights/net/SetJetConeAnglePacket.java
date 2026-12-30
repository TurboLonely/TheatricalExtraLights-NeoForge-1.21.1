package com.github.dumann089.theatricalextralights.net;

import com.github.dumann089.theatricalextralights.blockentities.interfaces.HasJetConeAngle;
import com.github.dumann089.theatricalextralights.blockentities.interfaces.HasJetThickness;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.function.Supplier;

public class SetJetConeAnglePacket {

    private final BlockPos pos;
    private final float coneangle;

    public SetJetConeAnglePacket(BlockPos pos, float coneangle) {
        this.pos = pos;
        this.coneangle = coneangle;
    }

    public static SetJetConeAnglePacket decode(FriendlyByteBuf buf) {
        return new SetJetConeAnglePacket(buf.readBlockPos(), buf.readFloat());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeFloat(coneangle);
    }

    public void handle(Supplier<NetworkManager.PacketContext> ctx) {
        NetworkManager.PacketContext context = ctx.get();
        context.queue(() -> {
            var be = PacketSecurity.getAuthorizedBlockEntity(context.getPlayer(), pos);
            if (be instanceof HasJetConeAngle jet && Float.isFinite(coneangle)) {
                jet.setJetConeAngle(PacketSecurity.clampFinite(coneangle, 0.0f, 180.0f, 15.0f));
            }
        });
    }
}