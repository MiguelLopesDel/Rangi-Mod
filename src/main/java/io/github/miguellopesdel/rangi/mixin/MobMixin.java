package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Under the Cosmic Eye's night, the sun no longer burns undead mobs. */
@Mixin(Mob.class)
public abstract class MobMixin {
    @Inject(method = "doHurtTarget", at = @At("HEAD"))
    private void rangi$attemptedAttack(net.minecraft.world.entity.Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof net.minecraft.server.level.ServerPlayer player)
            io.github.miguellopesdel.rangi.authority.BodyDivision.recordAttempt(player, (Mob) (Object) this);
    }

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void rangi$dividedMind(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (io.github.miguellopesdel.rangi.authority.Division.divided((Mob) (Object) this)) ci.cancel();
    }

    @Inject(method = "isSunBurnTick", at = @At("HEAD"), cancellable = true)
    private void rangi$cosmicNight(CallbackInfoReturnable<Boolean> cir) {
        Mob self = (Mob) (Object) this;
        if (CosmicEyeEntity.nightStrengthAt(self.level(), self.position(), 0.0F) > 0.5F) {
            cir.setReturnValue(false);
        }
    }
}
