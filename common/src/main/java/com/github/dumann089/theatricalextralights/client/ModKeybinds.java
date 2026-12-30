package com.github.dumann089.theatricalextralights.client;

import com.github.dumann089.theatricalextralights.client.gui.ExtraLightsSettingsScreen;
import com.mojang.blaze3d.platform.InputConstants;
import dev.architectury.event.events.client.ClientTickEvent;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class ModKeybinds {

    public static final KeyMapping CONFIG_MENU = new KeyMapping(
            "key.theatricalextralights.config",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            "category.theatricalextralights"
    );

    public static void register() {
        // KeyMapping itself is registered on NeoForge's RegisterKeyMappingsEvent (modBus)
        // in TheatricalExtraLightsNeoForgeClient so it never misses event ordering.
        ClientTickEvent.CLIENT_POST.register(minecraft -> {
            while (CONFIG_MENU.consumeClick()) {
                minecraft.setScreen(new ExtraLightsSettingsScreen(minecraft.screen));
            }
        });
    }
}
