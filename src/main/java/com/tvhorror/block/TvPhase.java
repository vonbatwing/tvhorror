package com.tvhorror.block;

/** What the TV is doing. Driven by the server, synced to clients. */
public enum TvPhase {
    /** Screen dark. */
    OFF,
    /** Playing the chosen video (or static if none is set). The breakout timer is counting. */
    PLAYING,
    /** Playing the summon video. Can't be switched off, can't be broken. */
    SUMMONING,
    /** The creature is crawling out through the screen. Still can't be broken. */
    EMERGING,
    /** Screen smashed. */
    BROKEN,
    /** A TV that appeared behind a player: static on screen, an arm is about to come through. */
    AMBUSH,
    /** The creature is crawling back in. The TV repairs itself when it's gone. */
    RECLAIM;

    public boolean screenLit() {
        return this == PLAYING || this == SUMMONING || this == AMBUSH;
    }

    /** While the creature is coming or going, the TV is indestructible. */
    public boolean indestructible() {
        return this == SUMMONING || this == EMERGING || this == AMBUSH || this == RECLAIM;
    }
}
