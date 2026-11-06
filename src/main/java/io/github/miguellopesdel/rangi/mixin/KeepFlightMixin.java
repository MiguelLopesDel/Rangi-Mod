package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.launch.Launch;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Launch's flight is not taken away by others: some mods strip flight from every player
 * they do not consider able to fly, at the end of each tick. This runs after them (higher
 * priority, applied later) and puts back what was taken during the tick, on both sides, and
 * says so to the other side too, so a "stopped flying" sent by the stripper is overruled.
 */
@Mixin(value = Player.class, priority = 1500)
public abstract class KeepFlightMixin implements io.github.miguellopesdel.rangi.launch.FlightIntent {
    @Unique
    private boolean rangi$wasFlying;

    @Override
    public void rangi$acceptFlightIntent() {
        // A deliberate toggle or vanilla landing becomes the state to preserve this tick.
        rangi$wasFlying = ((Player) (Object) this).getAbilities().flying;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void rangi$before(CallbackInfo ci) {
        rangi$wasFlying = ((Player) (Object) this).getAbilities().flying;
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void rangi$after(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (!Launch.keepsFlight(self)) return;
        Abilities a = self.getAbilities();
        boolean changed = false;
        if (!a.mayfly) {
            a.mayfly = true;
            changed = true;
        }
        if (rangi$wasFlying && !a.flying) {
            a.flying = true;
            changed = true;
        }
        // Server: tells the client. Local player: tells the server, whose copy the stripper's own
        // update (sent from this client earlier in the tick) would otherwise have grounded.
        if (changed) self.onUpdateAbilities();
    }
}
