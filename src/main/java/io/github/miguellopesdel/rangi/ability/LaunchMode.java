package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

/** What the Launch ability takes out of the flow of time. */
public enum LaunchMode {
    /** Just the touched block. */
    BLOCK,
    /** The touched block and everything connected to it, as one rigid body. */
    STRUCTURE,
    /** On yourself: fly, out of the flow of time (needs at least one heart bearer). */
    SELF,
    /** Your blows are dealt from outside the flow of time: no invulnerability stops them. */
    ATTACK,
    /** Everything you touch around you (5 blocks) is torn out of time and hurled where you aim. */
    VOLLEY,
    /** The air between you and the creature you aim at is frozen out of time and driven into it. */
    FROZEN_AIR,
    /** Your body is held at one moment of time: health, hunger, saturation and effects stay as they were. */
    BODY_LOCK;

    public LaunchMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public Component displayName() {
        return Component.translatable("rangi.launch_mode." + name().toLowerCase());
    }

    public static LaunchMode byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : BLOCK;
    }
}
