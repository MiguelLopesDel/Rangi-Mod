package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Access to LivingEntity internals: finishing a creature's own death logic (erase effect),
 * vanilla's hurt-invulnerability state (heart transfers) and its totem check (Launch hits).
 */
@Mixin(LivingEntity.class)
public interface LivingEntityInvoker {
    @Invoker("tickDeath")
    void rangi$tickDeath();

    /** Amount of the last hit, used by vanilla's hurt invulnerability. */
    @Accessor("lastHurt")
    float rangi$getLastHurt();

    @Accessor("lastHurt")
    void rangi$setLastHurt(float value);

    /** Vanilla's last chance: a totem of undying in hand saves it (and is used up). */
    @Invoker("checkTotemDeathProtection")
    boolean rangi$checkTotemDeathProtection(net.minecraft.world.damagesource.DamageSource source);
}
