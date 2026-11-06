package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;

/**
 * Rangi's abilities, in ability-wheel order. The wheel, the HUD and the keybinds are all
 * driven by this list, so a new ability only needs an entry here plus its server logic.
 */
public enum RangiAbility {
    COSMIC_EYE(0x46FF28),
    HEART(0xAA28FF),
    LAUNCH(0x28C8FF),
    LIMBO(0x9AA0FF),
    PETRIFY(0xC23CFF),
    POCKET(0x5A6CFF),
    LAW(0xFFD24A),
    PRISON(0x7FE7FF),
    WEIGHT(0xB08A5A),
    PATH(0x9CFF6B),
    PASSAGE(0xFF9F2E),
    SUPREMACY(0xE6C25C),
    SENTENCE(0xC8102E),
    EXCLUSION(0x8C8C9C),
    BLACK_HOLE(0x6A2CFF),
    DIVISION(0x4FD6C8),
    HIERARCHY(0xE0B040),
    APPROACH(0xB070FF),
    GERMINATION(0x4CC24C),
    PERSISTENCE(0x6080A0),
    REVELATION(0xFF7AD9),
    FIRMAMENT(0x8FC8FF),
    ARMS(0xB678FF);

    /** Accent colour used by the wheel and the HUD. */
    public final int color;

    RangiAbility(int color) {
        this.color = color;
    }

    public String id() {
        return name().toLowerCase();
    }

    public Component displayName() {
        return Component.translatable("rangi.ability." + id());
    }

    /** A short label for the ability wheel (falls back to the full name). */
    public Component shortName() {
        String key = "rangi.ability." + id() + ".short";
        return net.minecraft.locale.Language.getInstance().has(key) ? Component.translatable(key) : displayName();
    }

    public Component description() {
        return Component.translatable("rangi.ability." + id() + ".desc");
    }

    public static RangiAbility byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : COSMIC_EYE;
    }
}
