package com.tvhorror.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-world settings, saved with the world. Changed with /tvhorror delay <seconds>. */
public class TvHorrorSettings extends SavedData {
    private static final String NAME = "tvhorror_settings";
    public static final int DEFAULT_DELAY_SECONDS = 120;

    private int delaySeconds = DEFAULT_DELAY_SECONDS;

    public static TvHorrorSettings get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(TvHorrorSettings::load, TvHorrorSettings::new, NAME);
    }

    private static TvHorrorSettings load(CompoundTag tag) {
        TvHorrorSettings s = new TvHorrorSettings();
        if (tag.contains("DelaySeconds")) s.delaySeconds = tag.getInt("DelaySeconds");
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("DelaySeconds", delaySeconds);
        return tag;
    }

    /** Seconds a TV plays normally before the summon video starts. */
    public int delaySeconds() { return delaySeconds; }

    public int delayTicks() { return delaySeconds * 20; }

    public void setDelaySeconds(int seconds) {
        delaySeconds = Math.max(0, seconds);
        setDirty();
    }
}
