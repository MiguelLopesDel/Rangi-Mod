package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.heart.HeartGuard;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Health writes that skip the attack event still meet the heart (see HeartGuard). */
@Mixin(LivingEntity.class)
public abstract class LivingEntityHealthMixin {
    @Inject(method = "setHealth", at = @At("HEAD"), cancellable = true)
    private void rangi$heartGuard(float health, CallbackInfo ci) {
        if (HeartGuard.intercept((LivingEntity) (Object) this, health)) {
            ci.cancel();
        }
    }

    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void rangi$enterHurt(DamageSource source, float amount, CallbackInfo ci) {
        HeartGuard.enterHurt();
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void rangi$exitHurt(DamageSource source, float amount, CallbackInfo ci) {
        HeartGuard.exitHurt();
    }
}
