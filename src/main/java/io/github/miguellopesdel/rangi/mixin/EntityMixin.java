package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.entity.ScanState;
import io.github.miguellopesdel.rangi.limbo.Limbo;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.RelativeMovement;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Entity hooks: scan outline colour (client), the Limbo's closed border (server) and a never-null uuid. */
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

    /**
     * Some mods erase a creature by writing null into its uuid and then keep calling into it (kill, hurt, events),
     * and everything downstream (concurrent maps, equals, toString) falls over on a null id. The game never holds a
     * null uuid, so reading one yields the nil uuid instead: no allocation, nothing else changes.
     */
    @Redirect(method = "getUUID", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;uuid:Ljava/util/UUID;", opcode = Opcodes.GETFIELD))
    private UUID rangi$neverNullId(Entity self) {
        return uuid != null ? uuid : NIL_UUID;
    }

    @Shadow
    protected UUID uuid;

    @Unique
    private static final UUID NIL_UUID = new UUID(0L, 0L);
}
