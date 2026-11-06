package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.launch.TimeFlight;
import net.minecraft.world.entity.player.Player;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Time-flight has no collision at all, on both sides: the server then skips its "moved
 * wrongly" check, and nothing (blocks, cobwebs, liquids) can slow the flight down.
 * Player.tick resets noPhysics to isSpectator() every tick; this runs right after that.
 */
@Mixin(Player.class)
public abstract class PlayerPhaseMixin {
    @Inject(method = "tick", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/player/Player;noPhysics:Z",
            opcode = Opcodes.PUTFIELD, ordinal = 0, shift = At.Shift.AFTER))
    private void rangi$phase(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        // (server only) a walker on a wall or a ceiling moves by its own client's collision, which
        // knows its turned frame exactly; checking it again here would only drag it back
        boolean walker = !self.level().isClientSide() && io.github.miguellopesdel.rangi.authority.ImpossiblePath.turned(self);
        if (TimeFlight.phasing(self) || io.github.miguellopesdel.rangi.authority.Exclusion.excluded(self) || walker) {
            self.noPhysics = true;
        }
    }
}
