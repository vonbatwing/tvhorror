package com.tvhorror.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-world settings, saved with the world. Changed with /tvhorror commands. */
public class TvHorrorSettings extends SavedData {
    private static final String NAME = "tvhorror_settings";
    public static final int DEFAULT_DELAY_SECONDS = 120;

    private int delaySeconds = DEFAULT_DELAY_SECONDS;
    /** Random TV ambushes and mirror hauntings from this day on. */
    private boolean randomEvents = true;
    private int eventDay = 6;

    public static TvHorrorSettings get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(TvHorrorSettings::load, TvHorrorSettings::new, NAME);
    }

    private static TvHorrorSettings load(CompoundTag tag) {
        TvHorrorSettings s = new TvHorrorSettings();
        if (tag.contains("DelaySeconds")) s.delaySeconds = tag.getInt("DelaySeconds");
        if (tag.contains("RandomEvents")) s.randomEvents = tag.getBoolean("RandomEvents");
        if (tag.contains("EventDay")) s.eventDay = tag.getInt("EventDay");
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("DelaySeconds", delaySeconds);
        tag.putBoolean("RandomEvents", randomEvents);
        tag.putInt("EventDay", eventDay);
        return tag;
    }

    public int delaySeconds() { return delaySeconds; }
    public int delayTicks() { return delaySeconds * 20; }
    public void setDelaySeconds(int seconds) { delaySeconds = Math.max(0, seconds); setDirty(); }

    public boolean randomEvents() { return randomEvents; }
    public void setRandomEvents(boolean on) { randomEvents = on; setDirty(); }

    public int eventDay() { return eventDay; }
    public void setEventDay(int day) { eventDay = Math.max(1, day); setDirty(); }

    /** In-game day number, counting from day 1. */
    public static long currentDay(ServerLevel level) {
        return level.getServer().overworld().getDayTime() / 24000L + 1;
    }
}
