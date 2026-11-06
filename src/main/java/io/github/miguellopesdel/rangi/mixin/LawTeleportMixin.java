package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.law.LawEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * No-teleport domains also stop mods that move entities directly (without Forge's teleport
 * event). Short hops are left alone: dismounting a vehicle goes through teleportTo too.
 */
@Mixin(Entity.class)
public abstract class LawTeleportMixin {
    private static final double HOP = 4.0;

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void rangi$noTeleport(double x, double y, double z, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        Vec3 target = new Vec3(x, y, z);
        if (target.distanceToSqr(self.position()) > HOP * HOP && LawEvents.teleportForbidden(self, target)) {
            ci.cancel();
        } else if (!((net.minecraft.world.entity.Entity) (Object) this).level().isClientSide()) {
            io.github.miguellopesdel.rangi.launch.LaunchEvents.freeCarried((net.minecraft.world.entity.Entity) (Object) this);
        }
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z", at = @At("HEAD"), cancellable = true)
    private void rangi$noTeleportFar(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relative,
                                     float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        Vec3 target = new Vec3(x, y, z);
        boolean far = level != self.level() || target.distanceToSqr(self.position()) > HOP * HOP;
        if (far && LawEvents.teleportForbidden(self, level == self.level() ? target : null)) {
            cir.setReturnValue(false);
        } else if (!((net.minecraft.world.entity.Entity) (Object) this).level().isClientSide()) {
            io.github.miguellopesdel.rangi.launch.LaunchEvents.freeCarried((net.minecraft.world.entity.Entity) (Object) this);
        }
    }
}
