package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

public enum EyeMode {
    /** Kills only the creature closest to the caster's crosshair. */
    SINGLE,
    /** Kills everything inside the eye's field of view. */
    RANGE,
    /** Keeps watch over the place where it was set: whatever comes there to do harm is erased. */
    VIGIL,
    /** You see through the eye: it holds still in the sky and you look around from it. */
    SIGHT,
    /** Only the cosmic night: the eye opens and darkens the sky, and erases nothing. */
    ECLIPSE;

    public EyeMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public Component displayName() {
        return Component.translatable("rangi.eye_mode." + name().toLowerCase());
    }

    public static EyeMode byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : SINGLE;
    }
}
