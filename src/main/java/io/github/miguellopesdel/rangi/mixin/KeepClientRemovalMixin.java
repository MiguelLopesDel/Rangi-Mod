package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keepable;
import io.github.miguellopesdel.rangi.keep.ServerOrders;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The client's world taking a copy out: which one it is (see keep.ServerOrders), and the one way besides the
 * server's order, making room for a newer copy with the same number. A copy the server ordered out leaves even if
 * a mod turns its removal away on the client (some keep a creature whose life the client never learns): left
 * there, it would stand on in the client's world alone, doing there whatever it does, until the world is left.
 */
@Mixin(ClientLevel.class)
public abstract class KeepClientRemovalMixin {
    @Inject(method = "removeEntity", at = @At("HEAD"))
    private void rangi$removing(int id, Entity.RemovalReason reason, CallbackInfo ci) {
        ServerOrders.removing(id);
    }

    @Inject(method = "removeEntity", at = @At("RETURN"))
    private void rangi$removed(int id, Entity.RemovalReason reason, CallbackInfo ci) {
        Entity left = ServerOrders.given(id) ? ((ClientLevel) (Object) this).getEntity(id) : null;
        ServerOrders.removed();
        if (left == null || left.isRemoved() || left instanceof Keepable) return;
        // (what the game's own setRemoved does, which was turned away)
        EntityRemovalAccessor e = (EntityRemovalAccessor) left;
        if (e.rangi$removalReason() == null) e.rangi$setRemovalReason(reason);
        if (reason.shouldDestroy()) left.stopRiding();
        left.getPassengers().forEach(Entity::stopRiding);
        e.rangi$levelCallback().onRemove(reason);
    }

    @Inject(method = "addEntity(ILnet/minecraft/world/entity/Entity;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;removeEntity(ILnet/minecraft/world/entity/Entity$RemovalReason;)V"))
    private void rangi$replacing(int id, Entity entity, CallbackInfo ci) {
        ServerOrders.enter();
    }

    @Inject(method = "addEntity(ILnet/minecraft/world/entity/Entity;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;removeEntity(ILnet/minecraft/world/entity/Entity$RemovalReason;)V",
            shift = At.Shift.AFTER))
    private void rangi$replaced(int id, Entity entity, CallbackInfo ci) {
        ServerOrders.leave();
    }
}
