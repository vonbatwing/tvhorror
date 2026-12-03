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
    /** Screen smashed. Use /tvhorror repair to fix it. */
    BROKEN;

    public boolean screenLit() {
        return this == PLAYING || this == SUMMONING;
    }

    /** While the summon video plays and the creature comes through, the TV is indestructible. */
    public boolean indestructible() {
        return this == SUMMONING || this == EMERGING;
    }
}
