package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.arms.LastBlow;
import net.minecraft.world.damagesource.CombatTracker;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whatever records a blow on someone (even one that then lowers their health itself) tells who struck it. */
@Mixin(CombatTracker.class)
public abstract class CombatTrackerMixin {
    @Shadow
    @Final
    private LivingEntity mob;

    @Inject(method = "recordDamage", at = @At("HEAD"))
    private void rangi$noteBlow(DamageSource source, float amount, CallbackInfo ci) {
        LastBlow.note(mob, source);
    }
}
