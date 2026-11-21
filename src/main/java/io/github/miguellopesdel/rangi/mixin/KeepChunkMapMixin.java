package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Players stop being told of what is kept only when the game itself says so (see keep.Keep#foreign). */
@Mixin(ChunkMap.class)
public abstract class KeepChunkMapMixin {
    @Inject(method = "removeEntity", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(Entity entity, CallbackInfo ci) {
        if (Keep.foreign(entity, ChunkMap.class)) ci.cancel();
    }
}
