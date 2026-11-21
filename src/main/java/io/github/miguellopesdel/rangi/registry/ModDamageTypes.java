package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;

/** Damage types are data driven: see data/rangi/damage_type/. */
public final class ModDamageTypes {
    public static final ResourceKey<DamageType> ANCESTRAL_INSIGHT =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("ancestral_insight"));
    public static final ResourceKey<DamageType> COSMIC_EYE =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("cosmic_eye"));

    public static final ResourceKey<DamageType> SENTENCE =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("sentence"));
    public static final ResourceKey<DamageType> BLACK_HOLE =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("black_hole"));
    /** Superior strength: armour, enchantments, resistance, shields and mitigation do not count. */
    public static final ResourceKey<DamageType> SUPREMACY =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("supremacy"));
    /** Launch in attack mode: a blow no invulnerability (frames, flags, immunity phases) stops. */
    /** Metreas's perilous blow: no shield stops it. */
    public static final ResourceKey<DamageType> METREAS_PERILOUS =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("metreas_perilous"));
    public static final ResourceKey<DamageType> MISTRESS =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("mistress"));
    public static final ResourceKey<DamageType> ECLIPSE =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("eclipse"));
    public static final ResourceKey<DamageType> LAUNCH_STRIKE =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("launch_strike"));
    /**
     * Everything the Launch hits with (a fired body, a volley, an out-of-time blow, frozen air):
     * taken out of the flow of time, nothing alters it, so no defence or invulnerability stops it.
     */
    public static final net.minecraft.tags.TagKey<DamageType> OUT_OF_TIME =
            net.minecraft.tags.TagKey.create(Registries.DAMAGE_TYPE, Rangi.id("out_of_time"));
    /** Damage no protection may stop: the Cosmic Eye, an Irreversible Sentence, a Black Hole. */
    public static final net.minecraft.tags.TagKey<DamageType> ABSOLUTE =
            net.minecraft.tags.TagKey.create(Registries.DAMAGE_TYPE, Rangi.id("absolute"));

    private ModDamageTypes() {
    }
}
