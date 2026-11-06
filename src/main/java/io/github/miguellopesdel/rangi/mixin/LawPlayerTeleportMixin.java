package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.law.LawEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/** ServerPlayer overrides the teleports; the same no-teleport check applies to players. */
@Mixin(ServerPlayer.class)
public abstract class LawPlayerTeleportMixin {
    private static final double HOP = 4.0;

    private boolean rangi$forbidden(ServerLevel level, double x, double y, double z) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        Vec3 target = new Vec3(x, y, z);
        boolean far = level != self.level() || target.distanceToSqr(self.position()) > HOP * HOP;
        return far && LawEvents.teleportForbidden(self, level == self.level() ? target : null);
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void rangi$noTeleport(double x, double y, double z, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (rangi$forbidden(self.serverLevel(), x, y, z)) {
            ci.cancel();
        } else if (!((net.minecraft.world.entity.Entity) (Object) this).level().isClientSide()) {
            io.github.miguellopesdel.rangi.launch.LaunchEvents.freeCarried((net.minecraft.world.entity.Entity) (Object) this);
        }
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z", at = @At("HEAD"), cancellable = true)
    private void rangi$noTeleportSet(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relative,
                                     float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        if (rangi$forbidden(level, x, y, z)) {
            cir.setReturnValue(false);
        } else if (!((net.minecraft.world.entity.Entity) (Object) this).level().isClientSide()) {
            io.github.miguellopesdel.rangi.launch.LaunchEvents.freeCarried((net.minecraft.world.entity.Entity) (Object) this);
        }
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void rangi$noTeleportLevel(ServerLevel level, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        if (rangi$forbidden(level, x, y, z)) {
            ci.cancel();
        } else if (!((net.minecraft.world.entity.Entity) (Object) this).level().isClientSide()) {
            io.github.miguellopesdel.rangi.launch.LaunchEvents.freeCarried((net.minecraft.world.entity.Entity) (Object) this);
        }
    }
}
