package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last way out of the world, which nothing can override: her body never takes it unless it is let go. */
@Mixin(Entity.class)
public abstract class MistressRemovalMixin {
    @Inject(method = "setRemoved", at = @At("HEAD"), cancellable = true)
    private void rangi$keepMistress(Entity.RemovalReason reason, CallbackInfo ci) {
        if (!((Object) this instanceof ArmsMistress her)) return;
        // (granted: she is let go, and the world may take her out of its collections; see keep.Keep. On a client,
        // her copy leaves only as the game itself takes it out, on the server's order: never another mod on its own)
        boolean granted = her.level().isClientSide
                ? io.github.miguellopesdel.rangi.keep.ServerOrders.given(her.getId())
                : Mistress.mayLeave(her, reason);
        if (granted) her.letGo();
        else ci.cancel();
    }
}
