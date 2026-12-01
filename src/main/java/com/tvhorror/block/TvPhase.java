package com.tvhorror.block;

/** What the TV is doing. Driven by the server, synced to clients. */
public enum TvPhase {
    /** Screen dark. */
    OFF,
    /** Playing the chosen video (or static if none is set). The breakout timer is counting. */
    PLAYING,
    /** Playing the summon video: the creature presses against the glass and it cracks. Can't be switched off. */
    SUMMONING,
    /** The creature has been spawned and is punching through; the glass shatters a moment later. */
    BREAKING,
    /** Screen smashed. Use /tvhorror repair to fix it. */
    BROKEN;

    public boolean screenLit() {
        return this == PLAYING || this == SUMMONING || this == BREAKING;
    }
}
