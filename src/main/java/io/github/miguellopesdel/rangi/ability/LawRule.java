package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

/** The one fundamental rule a Domain of Laws rewrites inside its sphere. */
public enum LawRule {
    /** Every projectile turns back to whoever fired it. */
    REFLECT(0xFF8A3D),
    /** Nobody flies: flight is lost, elytras fold, flying mobs fall. */
    NO_FLIGHT(0x6FA8FF),
    /** Every hit the domain's owner takes heals instead. */
    DAMAGE_HEALS(0x5CFF8A),
    /** No creature can teleport, in or out. */
    NO_TELEPORT(0xC86BFF),
    /** No creature takes fall damage. */
    NO_FALL(0xFFE45C),
    /** Water bears weight like stone. */
    SOLID_WATER(0x3FD8FF),
    /** Nothing explodes, and explosions from outside do not reach in. */
    NO_EXPLOSIONS(0xFF4F5E);

    public final int color;

    LawRule(int color) {
        this.color = color;
    }

    public LawRule next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public Component displayName() {
        return Component.translatable("rangi.law." + name().toLowerCase());
    }

    public static LawRule byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : REFLECT;
    }
}
