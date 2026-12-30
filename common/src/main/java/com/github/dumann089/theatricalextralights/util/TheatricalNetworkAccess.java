package com.github.dumann089.theatricalextralights.util;

import dev.imabad.theatrical.util.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Runtime access to Theatrical's network data (cached reflection handles).
 */
public final class TheatricalNetworkAccess {

    private static final boolean AVAILABLE;
    private static final Method GET_INSTANCE;
    private static final Method GET_NETWORK;
    private static final Method GET_MEMBERS;
    private static final Method IS_MEMBER;
    private static final Method GET_NAME;
    private static final Method GET_MODE;

    static {
        Method getInstance = null;
        Method getNetwork = null;
        Method getMembers = null;
        Method isMember = null;
        Method getName = null;
        Method getMode = null;
        boolean ok = false;
        try {
            Class<?> dataClass = Class.forName("dev.imabad.theatrical.networks.TheatricalNetworkData");
            getInstance = dataClass.getMethod("getInstance", ServerLevel.class);
            getNetwork = dataClass.getMethod("getNetwork", UUID.class);
            Class<?> networkClass = getNetwork.getReturnType();
            getMembers = networkClass.getMethod("members");
            isMember = getMembers.getReturnType().getMethod("isMember", UUID.class);
            getName = networkClass.getMethod("name");
            try {
                getMode = networkClass.getMethod("mode");
            } catch (NoSuchMethodException ignored) {
            }
            ok = true;
        } catch (ReflectiveOperationException ignored) {
        }
        AVAILABLE = ok;
        GET_INSTANCE = getInstance;
        GET_NETWORK = getNetwork;
        GET_MEMBERS = getMembers;
        IS_MEMBER = isMember;
        GET_NAME = getName;
        GET_MODE = getMode;
    }

    private TheatricalNetworkAccess() {
    }

    public static boolean canPlayerConfigure(Player player, Level level, UUID networkId) {
        if (!AVAILABLE || networkId == null || networkId.equals(UUIDUtil.NULL) || !(level instanceof ServerLevel serverLevel)) {
            return true;
        }
        if (serverLevel.getServer() != null && player.hasPermissions(serverLevel.getServer().getOperatorUserPermissionLevel())) {
            return true;
        }
        try {
            ServerLevel overworld = serverLevel.getServer() != null ? serverLevel.getServer().overworld() : serverLevel;
            Object networkData = GET_INSTANCE.invoke(null, overworld);
            if (networkData == null) {
                return true;
            }
            Object network = GET_NETWORK.invoke(networkData, networkId);
            if (network == null) {
                return true;
            }
            if (GET_MODE != null) {
                Object mode = GET_MODE.invoke(network);
                if (mode != null && "PUBLIC".equals(mode.toString())) {
                    return true;
                }
            }
            Object members = GET_MEMBERS.invoke(network);
            return (boolean) IS_MEMBER.invoke(members, player.getUUID());
        } catch (ReflectiveOperationException ignored) {
            return true;
        }
    }

    public static String getNetworkName(Level level, UUID networkId) {
        if (networkId == null || networkId.equals(UUIDUtil.NULL)) {
            return "—";
        }
        if (!AVAILABLE || !(level instanceof ServerLevel serverLevel)) {
            return networkId.toString();
        }
        try {
            ServerLevel overworld = serverLevel.getServer() != null ? serverLevel.getServer().overworld() : serverLevel;
            Object networkData = GET_INSTANCE.invoke(null, overworld);
            if (networkData == null) {
                return "Unknown";
            }
            Object network = GET_NETWORK.invoke(networkData, networkId);
            if (network == null) {
                return "Unknown";
            }
            return (String) GET_NAME.invoke(network);
        } catch (ReflectiveOperationException ignored) {
            return networkId.toString();
        }
    }
}
