package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Holds an effect's remaining time where it is (a body held at one moment of time). */
@Mixin(MobEffectInstance.class)
public interface MobEffectInstanceAccessor {
    @Accessor("duration")
    void rangi$setDuration(int duration);
}
