package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.entity.ScanState;
import io.github.miguellopesdel.rangi.limbo.Limbo;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.RelativeMovement;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Entity hooks: scan outline colour (client) and the Limbo's closed border (server). */
@Mixin(Entity.class)
public abstract class EntityMixin {
    /** /tp of non-player entities skips Forge's travel event: keep them out of the Limbo too. */
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z", at = @At("HEAD"), cancellable = true)
    private void rangi$guardLimbo(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relative,
                                  float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (level != self.level() && level.dimension() == ModWorldgen.LIMBO && !Limbo.permitted(self)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void rangi$scanColor(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (self.level().isClientSide() && ScanState.isScanned(self.getId(), self.level().getGameTime())) {
            cir.setReturnValue(self.getId() == ScanState.focusId ? ScanState.FOCUS_COLOR : ScanState.SCAN_COLOR);
        }
    }
}
