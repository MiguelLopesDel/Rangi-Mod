package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.arms.Restless;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Right after each entity's whole tick (its own kind's too), before anyone is told where it is: what is held is put back. */
@Mixin(ServerLevel.class)
public abstract class HeldStillMixin {
    @Inject(method = "tickNonPassenger", at = @At("TAIL"))
    private void rangi$keepHeld(Entity entity, CallbackInfo ci) {
        Restless.after(entity);
    }
}
