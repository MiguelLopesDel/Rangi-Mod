package io.github.miguellopesdel.rangi.mistress;

import net.minecraft.nbt.CompoundTag;

/**
 * What she holds against one who wronged her owner (or her): when they first and last did (game time), how many
 * blows and how much, whether one of them came while her owner was low, whether her owner struck them first, and
 * whether it is a player (whom she remembers long after: see {@link #kept}).
 */
final class Grudge {
    /** How long a grudge is acted on (ticks), and how long an enemy player is still watched for after (seven days). */
    static final long ACTIVE = 6000, WATCHED = 7 * 24000;

    long first, last;
    int blows;
    float dealt;
    boolean whileLow, provoked, player;

    /**
     * Whether it is a deadly one. A creature that wronged her owner is an enemy. A player is only if they meant it:
     * struck three times or more, or hard (four hearts), or while her owner was low; and never if her owner began it.
     * One who struck her owner once in play, or only struck back, is taught a lesson, not killed.
     */
    boolean enemy(boolean player) {
        if (!player) return true;
        return !provoked && (blows >= 3 || dealt >= 8 || whileLow);
    }

    /** Whether she still acts on it. */
    boolean active(long now) {
        return now - last < ACTIVE;
    }

    /** Whether she still remembers it at all: an enemy player for days, anything else only while she acts on it. */
    boolean kept(long now) {
        return active(now) || player && enemy(true) && now - last < WATCHED;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("First", first);
        tag.putLong("Last", last);
        tag.putInt("Blows", blows);
        tag.putFloat("Dealt", dealt);
        tag.putBoolean("WhileLow", whileLow);
        tag.putBoolean("Provoked", provoked);
        tag.putBoolean("Player", player);
        return tag;
    }

    static Grudge load(CompoundTag tag) {
        Grudge g = new Grudge();
        g.first = tag.getLong("First");
        g.last = tag.getLong("Last");
        g.blows = tag.getInt("Blows");
        g.dealt = tag.getFloat("Dealt");
        g.whileLow = tag.getBoolean("WhileLow");
        g.provoked = tag.getBoolean("Provoked");
        g.player = tag.getBoolean("Player");
        return g;
    }
}
