package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.CosmicSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Cosmic Eye lights up the night sky around it, and the dust of great strikes dulls it; and the indices of what
 * the hands touch hear of changed blocks.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void rangi$litSky(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(io.github.miguellopesdel.rangi.client.ClientClimate.tintSky(
                io.github.miguellopesdel.rangi.client.ClientFirmament.tintSky(CosmicSky.tintSky(cir.getReturnValue(), partialTick), partialTick), partialTick));
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void rangi$blockChanged(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState old,
                                    net.minecraft.world.level.block.state.BlockState now, int flags, CallbackInfo ci) {
        io.github.miguellopesdel.rangi.arms.SpatialContact.Changes.block(pos);
    }

    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void rangi$chunkLoaded(net.minecraft.world.level.ChunkPos chunk, CallbackInfo ci) {
        ClientLevel level = (ClientLevel) (Object) this;
        io.github.miguellopesdel.rangi.arms.SpatialContact.Changes.column(chunk.x, chunk.z, level.getMinSection(), level.getMaxSection());
    }
}
