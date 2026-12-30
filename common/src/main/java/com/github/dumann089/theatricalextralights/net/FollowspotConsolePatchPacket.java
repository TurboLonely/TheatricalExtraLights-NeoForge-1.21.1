package com.github.dumann089.theatricalextralights.net;

import com.github.dumann089.theatricalextralights.blockentities.FollowspotConsoleBlockEntity;
import com.github.dumann089.theatricalextralights.util.FollowspotConsoleAccess;
import com.github.dumann089.theatricalextralights.util.FollowspotDmxHelper;
import dev.architectury.networking.NetworkManager;
import dev.imabad.theatrical.util.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.UUID;
import java.util.function.Supplier;

public class FollowspotConsolePatchPacket {

    private final BlockPos consolePos;
    private final UUID networkId;
    private final int universe;
    private final int dmxAddress;
    private final boolean panTiltOnly;

    public FollowspotConsolePatchPacket(BlockPos consolePos, UUID networkId, int universe, int dmxAddress,
                                        boolean panTiltOnly) {
        this.consolePos = consolePos;
        this.networkId = networkId;
        this.universe = universe;
        this.dmxAddress = dmxAddress;
        this.panTiltOnly = panTiltOnly;
    }

    public static FollowspotConsolePatchPacket decode(FriendlyByteBuf buf) {
        return new FollowspotConsolePatchPacket(
                buf.readBlockPos(),
                buf.readUUID(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean()
        );
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(consolePos);
        buf.writeUUID(networkId);
        buf.writeVarInt(universe);
        buf.writeVarInt(dmxAddress);
        buf.writeBoolean(panTiltOnly);
    }

    public void handle(Supplier<NetworkManager.PacketContext> contextSupplier) {
        contextSupplier.get().queue(() -> {
            if (!(contextSupplier.get().getPlayer() instanceof ServerPlayer player)) {
                return;
            }
            if (!FollowspotConsoleAccess.canPlayerUse(player, consolePos)) {
                return;
            }
            if (!FollowspotDmxHelper.isValidDmxAddress(dmxAddress)) {
                return;
            }
            UUID safeNetwork = networkId != null ? networkId : UUIDUtil.NULL;
            if (!PacketSecurity.canAssignNetwork(player, safeNetwork)) {
                return;
            }
            BlockEntity blockEntity = player.level().getBlockEntity(consolePos);
            if (!(blockEntity instanceof FollowspotConsoleBlockEntity console)) {
                return;
            }
            console.setNetworkId(safeNetwork);
            console.setUniverse(Mth.clamp(universe, 0, 32767));
            console.setDmxAddress(dmxAddress);
            console.setPanTiltOnly(panTiltOnly);
            console.syncFromLinkedFixture(player.level());
            console.applyToLinkedFixture(player.level());
            console.syncToClients();
        });
    }
}
