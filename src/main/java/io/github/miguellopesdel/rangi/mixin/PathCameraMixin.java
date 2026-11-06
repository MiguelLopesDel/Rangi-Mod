package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.authority.ImpossiblePath;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A walker on a wall or a ceiling sees from its turned eyes, not from a point above its feet. */
@Mixin(Camera.class)
public abstract class PathCameraMixin {
    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void move(double forward, double up, double left);

    @Inject(method = "setup", at = @At("TAIL"))
    private void rangi$turnedEyes(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        if (entity instanceof Player p && ImpossiblePath.turned(p)) {
            setPosition(ImpossiblePath.eyes(p, p.getPosition(partial), ImpossiblePath.feet(p)));
            if (detached) {
                move(-4.0, 0.0, 0.0);
            }
        }
    }
}
