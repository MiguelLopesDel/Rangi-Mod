package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.launch.BodyLock;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A body held in time takes no effect and loses none, whatever other listeners answer to the
 * effect events: adding, curing and removing are refused before any event is asked.
 */
@Mixin(LivingEntity.class)
public abstract class BodyLockEffectsMixin {
    @Inject(method = "canBeAffected", at = @At("HEAD"), cancellable = true)
    private void rangi$frozenTakesNothing(MobEffectInstance effect, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (BodyLock.frozen(self) && !BodyLock.exempt(self, effect.getEffect())) cir.setReturnValue(false);
    }

    @Inject(method = "removeEffect", at = @At("HEAD"), cancellable = true)
    private void rangi$frozenLosesNothing(MobEffect effect, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (BodyLock.frozen(self) && !BodyLock.exempt(self, effect)) cir.setReturnValue(false);
    }

    @Inject(method = "removeAllEffects", at = @At("HEAD"), cancellable = true)
    private void rangi$frozenKeepsAll(CallbackInfoReturnable<Boolean> cir) {
        if (BodyLock.frozen((LivingEntity) (Object) this)) cir.setReturnValue(false);
    }

    @Inject(method = "curePotionEffects", at = @At("HEAD"), cancellable = true, remap = false)
    private void rangi$frozenIsNotCured(ItemStack curative, CallbackInfoReturnable<Boolean> cir) {
        if (BodyLock.frozen((LivingEntity) (Object) this)) cir.setReturnValue(false);
    }
}
