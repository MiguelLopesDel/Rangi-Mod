package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

/** How damage is transferred to heart bearers (when none of them belongs to Rangi). */
public enum HeartMode {
    /** Split equally among all bearers: 1000 damage over 100 bearers = 10 each. */
    DIVIDE,
    /** All of it to a single bearer (the healthiest): it may die, but any excess is absorbed. */
    SINGLE;

    public HeartMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public Component displayName() {
        return Component.translatable("rangi.heart_mode." + name().toLowerCase());
    }

    public static HeartMode byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : DIVIDE;
    }
}
