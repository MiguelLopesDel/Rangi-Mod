package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.ServerOrders;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server's order to remove copies, as the client applies it (see keep.ServerOrders). */
@Mixin(ClientPacketListener.class)
public abstract class KeepServerOrdersMixin {
    @Inject(method = "handleRemoveEntities", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/ints/IntList;forEach(Lit/unimi/dsi/fastutil/ints/IntConsumer;)V"))
    private void rangi$ordered(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        ServerOrders.enter();
    }

    @Inject(method = "handleRemoveEntities", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/ints/IntList;forEach(Lit/unimi/dsi/fastutil/ints/IntConsumer;)V", shift = At.Shift.AFTER))
    private void rangi$done(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        ServerOrders.leave();
    }
}
