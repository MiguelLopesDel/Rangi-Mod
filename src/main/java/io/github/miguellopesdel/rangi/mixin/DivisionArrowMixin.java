package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
public abstract class DivisionArrowMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void rangi$expireFragment(CallbackInfo ci) {
        AbstractArrow self = (AbstractArrow) (Object) this;
        if (self.level().isClientSide) return;
        long expiry = self.getPersistentData().getLong("rangi:division_fragment_until");
        if (expiry > 0 && self.level().getGameTime() >= expiry) {
            self.discard();
            ci.cancel();
        }
    }
}
