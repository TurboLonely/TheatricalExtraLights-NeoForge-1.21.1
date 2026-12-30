package com.github.dumann089.theatricalextralights.blockentities;

import com.github.dumann089.theatricalextralights.entities.FireworkRocketEntity;
import com.github.dumann089.theatricalextralights.fixtures.Fixtures;
import com.github.dumann089.theatricalextralights.firework.FireworkPreset;
import dev.imabad.theatrical.api.Fixture;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import com.github.dumann089.theatricalextralights.util.BlockEntitySync;

import java.util.Arrays;

public class RgbFireworkLauncherBlockEntity extends FireworkLauncherBlockEntity {
    private int effectDmx = 0;
    private FireworkPreset selectedPreset = FireworkPreset.RED_COMET;

    public RgbFireworkLauncherBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntities.RGB_FIREWORK_LAUNCHER.get(), pos, state);
        setChannelCount(7);
    }

    @Override
    public FireworkPreset getPreset() {
        return selectedPreset;
    }

    @Override
    protected FireworkRocketEntity createRocket(ServerLevel serverLevel) {
        FireworkRocketEntity rocket = new FireworkRocketEntity(serverLevel, getPreset(), worldPosition);
        rocket.setCustomColors(red, green, blue);
        return rocket;
    }

    @Override
    public Fixture getFixture() {
        return Fixtures.FIREWORK_RGB_LAUNCHER.get();
    }

    @Override
    public ResourceLocation getFixtureId() {
        return Fixtures.FIREWORK_RGB_LAUNCHER.getId();
    }

    @Override
    public String getModelName() {
        return "RGB Firework (" + selectedPreset.getDisplayName() + ")";
    }

    @Override
    protected boolean hasExtraDmxChannelsBeyondBatch() {
        return true;
    }

    @Override
    public void consume(byte[] dmxValues) {
        if (dmxValues == null) {
            return;
        }
        int start = getChannelStart() > 0 ? getChannelStart() - 1 : 0;
        if (start < 0 || start + 2 > dmxValues.length) {
            return;
        }

        boolean prevAdvanced = beginDmxUpdate();
        int oldIntensity = intensity;
        int oldTilt = tilt;
        int oldFocus = focus;
        int oldRed = red;
        int oldGreen = green;
        int oldBlue = blue;
        int oldEffect = effectDmx;

        int newIntensity = safetyArmed ? Byte.toUnsignedInt(dmxValues[start]) : 0;
        boolean shotTriggered = false;
        if (lastTriggerDmx == 0 && newIntensity > 0) {
            pendingOneShot = true;
            shotTriggered = true;
        }
        lastTriggerDmx = newIntensity;

        intensity = newIntensity;
        tilt = Byte.toUnsignedInt(dmxValues[start + 1]);
        focus = start + 2 < dmxValues.length ? Byte.toUnsignedInt(dmxValues[start + 2]) : 0;
        red = start + 3 < dmxValues.length ? Byte.toUnsignedInt(dmxValues[start + 3]) : 255;
        green = start + 4 < dmxValues.length ? Byte.toUnsignedInt(dmxValues[start + 4]) : 255;
        blue = start + 5 < dmxValues.length ? Byte.toUnsignedInt(dmxValues[start + 5]) : 255;
        effectDmx = start + 6 < dmxValues.length ? Byte.toUnsignedInt(dmxValues[start + 6]) : 0;
        selectedPreset = FireworkPreset.byDmxIndex(effectDmx);
        pan = 0;

        boolean changed = shotTriggered
                || intensity != oldIntensity || tilt != oldTilt || focus != oldFocus
                || red != oldRed || green != oldGreen || blue != oldBlue
                || effectDmx != oldEffect;
        finishDmxUpdate(changed, prevAdvanced);
    }

    @Override
    public void write(CompoundTag tag) {
        super.write(tag);
        tag.putInt("EffectDmx", effectDmx);
    }

    @Override
    public void read(CompoundTag tag) {
        super.read(tag);
        setChannelCount(7);
        if (tag.contains("EffectDmx")) {
            effectDmx = tag.getInt("EffectDmx");
            selectedPreset = FireworkPreset.byDmxIndex(effectDmx);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("EffectDmx", effectDmx);
        return tag;
    }

    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("EffectDmx", effectDmx);
    }

    @Override
    public void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        setChannelCount(7);
        effectDmx = tag.getInt("EffectDmx");
        selectedPreset = FireworkPreset.byDmxIndex(effectDmx);
    }
}
