package com.github.dumann089.theatricalextralights.util;

import net.minecraft.core.BlockPos;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Optional hook into Theatrical's batched {@code DmxFrameSync} (soft dependency — compiles without it).
 */
public final class TheatricalDmxFrameBridge {

    private static final String SYNC_CLASS = "dev.imabad.theatrical.networks.dmxframe.DmxFrameSync";
    private static final String CONFIG_CLASS = "dev.imabad.theatrical.config.TheatricalConfig";

    private static final boolean AVAILABLE;
    private static final Object CONFIG_COMMON;
    private static final Field BATCH_ENABLED_FIELD;
    private static final Method MARK_DIRTY_METHOD;

    static {
        Object common = null;
        Field batchField = null;
        Method markDirty = null;
        boolean ok = false;
        try {
            Class<?> configClass = Class.forName(CONFIG_CLASS);
            Object instance = configClass.getField("INSTANCE").get(null);
            common = instance.getClass().getField("COMMON").get(instance);
            batchField = common.getClass().getField("batchDmxFrameSync");
            Class<?> syncClass = Class.forName(SYNC_CLASS);
            markDirty = syncClass.getMethod("markDirty", BlockPos.class);
            ok = true;
        } catch (ReflectiveOperationException ignored) {
            // Optional API absent in this Theatrical build; stay permanently disabled without per-frame retries.
        }
        AVAILABLE = ok;
        CONFIG_COMMON = common;
        BATCH_ENABLED_FIELD = batchField;
        MARK_DIRTY_METHOD = markDirty;
    }

    private TheatricalDmxFrameBridge() {
    }

    /** Returns true if the fixture was queued for batched sync instead of vanilla block entity packets. */
    public static boolean markDirtyIfBatchEnabled(BlockPos pos) {
        if (!AVAILABLE || pos == null) {
            return false;
        }
        try {
            if (!BATCH_ENABLED_FIELD.getBoolean(CONFIG_COMMON)) {
                return false;
            }
            MARK_DIRTY_METHOD.invoke(null, pos.immutable());
            return true;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
