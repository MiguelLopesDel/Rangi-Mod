package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.authority.ImpossiblePath;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Impossible Path walkers on a wall or a ceiling: their hitbox and eyes turn with the surface
 * (both sides), so collision, hits, aiming and the camera all agree with the body.
 */
@Mixin(Entity.class)
public abstract class PathBodyMixin {
    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void rangi$turnedBody(CallbackInfoReturnable<AABB> cir) {
        Entity self = (Entity) (Object) this;
        if (ImpossiblePath.turned(self)) {
            Player p = (Player) self;
            cir.setReturnValue(ImpossiblePath.body(p, p.position(), ImpossiblePath.feet(p)));
        }
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void rangi$turnedEyes(CallbackInfoReturnable<Vec3> cir) {
        Entity self = (Entity) (Object) this;
        if (ImpossiblePath.turned(self)) {
            Player p = (Player) self;
            cir.setReturnValue(ImpossiblePath.eyes(p, p.position(), ImpossiblePath.feet(p)));
        }
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void rangi$turnedEyesLerp(float partial, CallbackInfoReturnable<Vec3> cir) {
        Entity self = (Entity) (Object) this;
        if (ImpossiblePath.turned(self)) {
            Player p = (Player) self;
            cir.setReturnValue(ImpossiblePath.eyes(p, p.getPosition(partial), ImpossiblePath.feet(p)));
        }
    }

    @Inject(method = "getEyeY", at = @At("HEAD"), cancellable = true)
    private void rangi$turnedEyeY(CallbackInfoReturnable<Double> cir) {
        Entity self = (Entity) (Object) this;
        if (ImpossiblePath.turned(self)) {
            Player p = (Player) self;
            cir.setReturnValue(ImpossiblePath.eyes(p, p.position(), ImpossiblePath.feet(p)).y);
        }
    }
}
