package com.github.dumann089.theatricalextralights.util;

import com.github.dumann089.theatricalextralights.TheatricalExtraLights;
import dev.architectury.platform.Platform;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;

public class GoboFileManager {

    private static final int MAX_FILENAME_LENGTH = 128;

    /**
     * Validates a gobo filename against path traversal and illegal path characters.
     * Returns the safe single-segment filename, or {@code null} if invalid.
     */
    public static String sanitizeFileName(String fileName) {
        if (fileName == null || fileName.isEmpty() || fileName.length() > MAX_FILENAME_LENGTH) {
            return null;
        }
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..") || fileName.indexOf('\0') >= 0) {
            return null;
        }
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".png")) {
            return null;
        }
        for (int i = 0; i < fileName.length(); i++) {
            char c = fileName.charAt(i);
            if (c < 0x20 || c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                return null;
            }
        }
        return fileName;
    }

    /**
     * Resolves {@code fileName} strictly inside {@code dir}, returning {@code null} on any traversal attempt.
     */
    public static File resolveSafeFile(File dir, String fileName) {
        if (dir == null) {
            return null;
        }
        String safe = sanitizeFileName(fileName);
        if (safe == null) {
            return null;
        }
        try {
            Path base = dir.toPath().toAbsolutePath().normalize();
            Path target = base.resolve(safe).normalize();
            if (!target.startsWith(base) || target.equals(base)) {
                return null;
            }
            return target.toFile();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    // --- CARPETA LOCAL (config/gobos) ---
    public static File getLocalConfigDir() {
        Path configPath = Platform.getConfigFolder();
        File dir = configPath.resolve("gobos").toFile();
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static byte[] readLocalGobo(String fileName) {
        File file = resolveSafeFile(getLocalConfigDir(), fileName);
        if (file != null && file.isFile()) {
            try {
                return Files.readAllBytes(file.toPath());
            } catch (IOException e) {
                TheatricalExtraLights.LOGGER.warn("Failed reading local gobo '{}': {}", fileName, e.getMessage());
            }
        }
        return new byte[0];
    }

    // --- CARPETA DEL MUNDO (Aislada por servidor) ---
    public static File getServerWorldDir(MinecraftServer server) {
        if (server == null) return null;
        Path worldPath = server.getWorldPath(LevelResource.ROOT);
        File dir = worldPath.resolve("theatrical_gobos").toFile();
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static void saveToServerWorld(MinecraftServer server, String fileName, byte[] data) {
        File dir = getServerWorldDir(server);
        if (dir == null || data == null || data.length == 0) return;
        File file = resolveSafeFile(dir, fileName);
        if (file == null) {
            TheatricalExtraLights.LOGGER.warn("Rejected unsafe gobo filename '{}'", fileName);
            return;
        }
        try {
            Files.write(file.toPath(), data);
        } catch (IOException e) {
            TheatricalExtraLights.LOGGER.warn("Failed saving server gobo '{}': {}", fileName, e.getMessage());
        }
    }

    public static byte[] readFromServerWorld(MinecraftServer server, String fileName) {
        File dir = getServerWorldDir(server);
        File file = resolveSafeFile(dir, fileName);
        if (file != null && file.isFile()) {
            try {
                return Files.readAllBytes(file.toPath());
            } catch (IOException e) {
                TheatricalExtraLights.LOGGER.warn("Failed reading server gobo '{}': {}", fileName, e.getMessage());
            }
        }
        return new byte[0];
    }
}
