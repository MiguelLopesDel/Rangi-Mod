package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.heart.HeartGuard;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player overrides actuallyHurt without calling super: mark it as the legitimate path too. */
@Mixin(Player.class)
public abstract class PlayerHurtMixin {
    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void rangi$enterHurt(DamageSource source, float amount, CallbackInfo ci) {
        HeartGuard.enterHurt();
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void rangi$exitHurt(DamageSource source, float amount, CallbackInfo ci) {
        HeartGuard.exitHurt();
    }
}
