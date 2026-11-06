package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

/** What the Petrifying power does (picked on the variant wheel). */
public enum PetrifyMode {
    /** Turns the touched region to stone; it keeps spreading on its own. */
    PETRIFY,
    /** Gives the stone back to flesh, also progressively. */
    RESTORE,
    /** Held: a gaze, not a ray: everything in the cone of your sight slowly turns to stone. */
    GAZE,
    /** Your blows turn to stone where they land. */
    TOUCH,
    /** Your own skin turns to stone: hard to hurt and not to be shoved, but slow. */
    SKIN,
    /** One look and the creature you aim at is a statue at once, for good. */
    STATUE;

    /** Whether V is held for it (a ray, a gaze) rather than pressed once. */
    public boolean held() {
        return this == PETRIFY || this == RESTORE || this == GAZE;
    }

    public PetrifyMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public Component displayName() {
        return Component.translatable("rangi.petrify_mode." + name().toLowerCase());
    }

    public static PetrifyMode byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : PETRIFY;
    }
}
