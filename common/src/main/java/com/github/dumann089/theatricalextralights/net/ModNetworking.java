package com.github.dumann089.theatricalextralights.net;

import com.github.dumann089.theatricalextralights.util.GlobalGoboManager;
import com.github.dumann089.theatricalextralights.util.GoboFileManager;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.architectury.event.events.common.LifecycleEvent;
import dev.architectury.event.events.common.PlayerEvent;
import dev.architectury.networking.NetworkManager;
import dev.architectury.utils.Env;
import dev.architectury.utils.EnvExecutor;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ModNetworking {
    public static final ResourceLocation UPLOAD_GOBO = ResourceLocation.fromNamespaceAndPath("theatricalextralights", "upload_gobo");
    public static final ResourceLocation REQUEST_GOBO = ResourceLocation.fromNamespaceAndPath("theatricalextralights", "request_gobo");
    public static final ResourceLocation SEND_GOBO = ResourceLocation.fromNamespaceAndPath("theatricalextralights", "send_gobo");
    public static final ResourceLocation SYNC_MAPPINGS = ResourceLocation.fromNamespaceAndPath("theatricalextralights", "sync_mappings");

    private static final int MAX_CHUNKS = 512;
    private static final int MAX_GOBO_BYTES = 8 * 1024 * 1024;
    private static final int MAX_PENDING_FILES_PER_PLAYER = 16;
    private static final int MAX_SLOT_INDEX = 256;
    private static final int MAX_GOBO_REQUESTS_PER_WINDOW = 20;
    private static final long GOBO_REQUEST_WINDOW_MS = 2_000L;

    private static final Gson GSON = new Gson();
    private static final Type MAPPINGS_TYPE = new TypeToken<Map<String, Map<String, String>>>() {}.getType();

    private static final Map<UUID, Map<String, byte[][]>> uploadBuffers = new HashMap<>();
    private static final Map<UUID, long[]> requestRateLimits = new HashMap<>();

    private static boolean registered = false;

    public static void register() {
        // register() is called from both the common and the client initializer; guard against
        // registering the same payload ids twice, which NeoForge rejects.
        if (registered) return;
        registered = true;

        LifecycleEvent.SERVER_STARTED.register(server -> {
            uploadBuffers.clear();
            requestRateLimits.clear();
            GlobalGoboManager.load(server);
        });
        LifecycleEvent.SERVER_STOPPED.register(server -> {
            uploadBuffers.clear();
            requestRateLimits.clear();
        });
        PlayerEvent.PLAYER_JOIN.register(player -> {
            if (player instanceof ServerPlayer serverPlayer) {
                sendMappingsToPlayer(serverPlayer);
            }
        });
        PlayerEvent.PLAYER_QUIT.register(player -> {
            if (player != null) {
                uploadBuffers.remove(player.getUUID());
                requestRateLimits.remove(player.getUUID());
            }
        });

        EnvExecutor.runInEnv(Env.CLIENT, () -> () -> {
            com.github.dumann089.theatricalextralights.client.ClientEventsHandler.register();
        });

        // C2S: safe to register in common, runs on server
        NetworkManager.registerReceiver(NetworkManager.Side.C2S, UPLOAD_GOBO, (buf, context) -> {
            String libraryName = buf.readUtf(128);
            int slot = buf.readInt();
            String fileName = buf.readUtf(128);
            int totalChunks = buf.readInt();
            int chunkIndex = buf.readInt();
            byte[] chunkData = buf.readByteArray(65536);

            context.queue(() -> {
                if (context.getPlayer() == null) return;
                MinecraftServer server = context.getPlayer().getServer();
                if (server == null) return;
                if (libraryName.isEmpty() || !libraryName.matches("[A-Za-z0-9_\\-]{1,64}") || slot < 0 || slot > MAX_SLOT_INDEX) return;

                UUID playerId = context.getPlayer().getUUID();

                if (fileName.isEmpty()) {
                    Map<String, String> libMap = GlobalGoboManager.getAllMappings().get(libraryName);
                    if (libMap != null) libMap.remove(String.valueOf(slot));
                    GlobalGoboManager.save(server);
                    syncMappingsToAll(server);
                    return;
                }

                String safeFileName = GoboFileManager.sanitizeFileName(fileName);
                if (safeFileName == null) return;
                if (totalChunks <= 0 || totalChunks > MAX_CHUNKS || chunkIndex < 0 || chunkIndex >= totalChunks) return;

                Map<String, byte[][]> playerBuffer = uploadBuffers.computeIfAbsent(playerId, k -> new HashMap<>());
                if (!playerBuffer.containsKey(safeFileName) && playerBuffer.size() >= MAX_PENDING_FILES_PER_PLAYER) {
                    return;
                }
                byte[][] chunks = playerBuffer.get(safeFileName);
                if (chunks == null || chunks.length != totalChunks) {
                    chunks = new byte[totalChunks][];
                    playerBuffer.put(safeFileName, chunks);
                }
                chunks[chunkIndex] = chunkData;

                // Always sum ALL non-null chunks (even if chunk 0 is missing) to prevent sparse-chunk memory DoS.
                boolean complete = true;
                int totalSize = 0;
                for (byte[] c : chunks) {
                    if (c == null) {
                        complete = false;
                        continue;
                    }
                    totalSize += c.length;
                    if (totalSize > MAX_GOBO_BYTES) {
                        playerBuffer.remove(safeFileName);
                        return;
                    }
                }

                if (complete && totalSize > 0) {
                    byte[] fullData = new byte[totalSize];
                    int offset = 0;
                    for (byte[] c : chunks) {
                        System.arraycopy(c, 0, fullData, offset, c.length);
                        offset += c.length;
                    }

                    GoboFileManager.saveToServerWorld(server, safeFileName, fullData);
                    GlobalGoboManager.setMapping(libraryName, slot, safeFileName);
                    GlobalGoboManager.save(server);
                    syncMappingsToAll(server);
                    playerBuffer.remove(safeFileName);
                }
            });
        });

        NetworkManager.registerReceiver(NetworkManager.Side.C2S, REQUEST_GOBO, (buf, context) -> {
            String fileName = buf.readUtf(128);
            context.queue(() -> {
                if (!(context.getPlayer() instanceof ServerPlayer serverPlayer)) return;
                MinecraftServer server = serverPlayer.getServer();
                if (server == null) return;
                long now = System.currentTimeMillis();
                long[] window = requestRateLimits.computeIfAbsent(serverPlayer.getUUID(), k -> new long[]{now, 0L});
                if (now - window[0] > GOBO_REQUEST_WINDOW_MS) {
                    window[0] = now;
                    window[1] = 0L;
                }
                if (++window[1] > MAX_GOBO_REQUESTS_PER_WINDOW) {
                    return;
                }
                String safeFileName = GoboFileManager.sanitizeFileName(fileName);
                if (safeFileName == null) return;

                byte[] data = GoboFileManager.readFromServerWorld(server, safeFileName);
                if (data.length > 0 && data.length <= MAX_GOBO_BYTES) {
                    int chunkSize = 20000;
                    int totalChunks = (int) Math.ceil((double) data.length / chunkSize);
                    for (int i = 0; i < totalChunks; i++) {
                        int start = i * chunkSize;
                        int length = Math.min(chunkSize, data.length - start);
                        byte[] chunk = new byte[length];
                        System.arraycopy(data, start, chunk, 0, length);
                        RegistryFriendlyByteBuf outBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
                        outBuf.writeUtf(safeFileName);
                        outBuf.writeInt(totalChunks);
                        outBuf.writeInt(i);
                        outBuf.writeByteArray(chunk);
                        NetworkManager.sendToPlayer(serverPlayer, SEND_GOBO, outBuf);
                    }
                }
            });
        });

        // S2C: register receivers on client, and register S2C payload types on dedicated server
        // so NeoForge recognizes the channel when the server sends SYNC_MAPPINGS / SEND_GOBO.
        EnvExecutor.runInEnv(Env.CLIENT, () -> () -> registerClientReceivers());
        EnvExecutor.runInEnv(Env.SERVER, () -> () -> {
            NetworkManager.registerS2CPayloadType(SYNC_MAPPINGS);
            NetworkManager.registerS2CPayloadType(SEND_GOBO);
        });
    }

    private static void registerClientReceivers() {
        NetworkManager.registerReceiver(NetworkManager.Side.S2C, SYNC_MAPPINGS, (buf, context) -> {
            String jsonStr = buf.readUtf();
            context.queue(() -> {
                Map<String, Map<String, String>> data = GSON.fromJson(jsonStr, MAPPINGS_TYPE);
                GlobalGoboManager.getAllMappings().clear();
                if (data != null) GlobalGoboManager.getAllMappings().putAll(data);
            });
        });

        NetworkManager.registerReceiver(NetworkManager.Side.S2C, SEND_GOBO, (buf, context) -> {
            String fileName = buf.readUtf(128);
            int totalChunks = buf.readInt();
            int chunkIndex = buf.readInt();
            byte[] chunkData = buf.readByteArray(65536);
            context.queue(() -> {
                // Reassemble every chunk before decoding: a PNG above one chunk arrives in pieces.
                byte[] whole = com.github.dumann089.theatricalextralights.client.CustomGoboLoader
                        .collectChunk(fileName, totalChunks, chunkIndex, chunkData);
                if (whole != null) {
                    com.github.dumann089.theatricalextralights.client.CustomGoboLoader.receiveBytesFromServer(fileName, whole);
                }
            });
        });
    }

    private static void syncMappingsToAll(MinecraftServer server) {
        if (server == null) return;
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        buf.writeUtf(GSON.toJson(GlobalGoboManager.getAllMappings()));
        NetworkManager.sendToPlayers(server.getPlayerList().getPlayers(), SYNC_MAPPINGS, buf);
    }

    private static void sendMappingsToPlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        buf.writeUtf(GSON.toJson(GlobalGoboManager.getAllMappings()));
        NetworkManager.sendToPlayer(player, SYNC_MAPPINGS, buf);
    }
}
