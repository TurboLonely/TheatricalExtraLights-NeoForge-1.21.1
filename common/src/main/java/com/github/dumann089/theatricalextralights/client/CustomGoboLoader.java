package com.github.dumann089.theatricalextralights.client;

import com.github.dumann089.theatricalextralights.net.ModNetworking;
import com.github.dumann089.theatricalextralights.util.GoboFileManager;
import com.mojang.blaze3d.platform.NativeImage;
import dev.architectury.networking.NetworkManager;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class CustomGoboLoader {

    private static final int MAX_CHUNKS = 512;
    private static final int MAX_GOBO_BYTES = 8 * 1024 * 1024;

    private static final Map<String, ResourceLocation> LOADED_GOBOS = new HashMap<>();
    private static final Map<ResourceLocation, NativeImage> LOADED_IMAGES = new HashMap<>();
    private static final Map<ResourceLocation, DynamicTexture> LOADED_TEXTURES = new HashMap<>();
    private static final Set<String> REQUESTED_GOBOS = new HashSet<>();
    private static final Map<String, byte[][]> PENDING_CHUNKS = new HashMap<>();

    public static ResourceLocation getOrCreateCustomGobo(String fileName) {
        String safeName = GoboFileManager.sanitizeFileName(fileName);
        if (safeName == null) {
            return null;
        }

        if (LOADED_GOBOS.containsKey(safeName)) {
            return LOADED_GOBOS.get(safeName);
        }

        File localFile = GoboFileManager.resolveSafeFile(GoboFileManager.getLocalConfigDir(), safeName);
        if (localFile != null && localFile.isFile()) {
            try (InputStream stream = new FileInputStream(localFile)) {
                return registerImageToRAM(safeName, NativeImage.read(stream));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && !REQUESTED_GOBOS.contains(safeName)) {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(),
                    mc.level.registryAccess()
            );
            buf.writeUtf(safeName);
            NetworkManager.sendToServer(ModNetworking.REQUEST_GOBO, buf);
            REQUESTED_GOBOS.add(safeName);
        }

        return null;
    }

    /**
     * Stores an incoming chunk and returns the reassembled file once all chunks arrive, or null.
     */
    public static byte[] collectChunk(String fileName, int totalChunks, int chunkIndex, byte[] chunkData) {
        String safeName = GoboFileManager.sanitizeFileName(fileName);
        if (safeName == null || totalChunks <= 0 || totalChunks > MAX_CHUNKS || chunkIndex < 0 || chunkIndex >= totalChunks) {
            return null;
        }
        if (totalChunks == 1) {
            return chunkData.length <= MAX_GOBO_BYTES ? chunkData : null;
        }
        byte[][] parts = PENDING_CHUNKS.computeIfAbsent(safeName, k -> new byte[totalChunks][]);
        if (parts.length != totalChunks) {
            parts = new byte[totalChunks][];
            PENDING_CHUNKS.put(safeName, parts);
        }
        parts[chunkIndex] = chunkData;
        int size = 0;
        for (byte[] p : parts) {
            if (p == null) {
                return null;
            }
            size += p.length;
            if (size > MAX_GOBO_BYTES) {
                PENDING_CHUNKS.remove(safeName);
                return null;
            }
        }
        byte[] whole = new byte[size];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, whole, pos, p.length);
            pos += p.length;
        }
        PENDING_CHUNKS.remove(safeName);
        return whole;
    }

    public static void receiveBytesFromServer(String fileName, byte[] data) {
        String safeName = GoboFileManager.sanitizeFileName(fileName);
        if (safeName == null || data == null || data.length == 0) {
            return;
        }
        try (ByteArrayInputStream stream = new ByteArrayInputStream(data)) {
            registerImageToRAM(safeName, NativeImage.read(stream));
        } catch (Exception e) {
            e.printStackTrace();
            LOADED_GOBOS.put(safeName, null);
        }
    }

    private static ResourceLocation registerImageToRAM(String fileName, NativeImage img) {
        String cleanName = fileName
                .toLowerCase()
                .replace(".png", "")
                .replaceAll("[^a-z0-9_.-]", "_");

        ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(
                "theatricalextralights",
                "custom_gobo_" + cleanName
        );

        DynamicTexture previous = LOADED_TEXTURES.remove(rl);
        if (previous != null) {
            previous.close();
        }

        DynamicTexture tex = new DynamicTexture(img);
        Minecraft.getInstance().getTextureManager().register(rl, tex);

        LOADED_GOBOS.put(fileName, rl);
        LOADED_IMAGES.put(rl, img);
        LOADED_TEXTURES.put(rl, tex);
        return rl;
    }

    public static NativeImage getImage(ResourceLocation location) {
        return LOADED_IMAGES.get(location);
    }

    public static boolean isCustomGobo(ResourceLocation location) {
        return location != null && LOADED_IMAGES.containsKey(location);
    }

    public static void clearCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            for (Map.Entry<ResourceLocation, DynamicTexture> entry : LOADED_TEXTURES.entrySet()) {
                mc.getTextureManager().release(entry.getKey());
                entry.getValue().close();
            }
        }
        LOADED_TEXTURES.clear();
        LOADED_GOBOS.clear();
        LOADED_IMAGES.clear();
        REQUESTED_GOBOS.clear();
        PENDING_CHUNKS.clear();
    }
}
