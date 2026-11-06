package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.authority.Supremacy;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Superior strength has to act before the target's own hurt() runs: some bosses cut every blow
 * there, before any Forge event. So the player's melee strike itself is dealt as Supremacy damage.
 */
@Mixin(Player.class)
public abstract class PlayerStrikeMixin {
    @Redirect(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean rangi$superiorStrike(Entity target, DamageSource source, float amount) {
        Player self = (Player) (Object) this;
        DamageSource dealt = Supremacy.strike(self, target, source);
        if (dealt == source) {
            dealt = io.github.miguellopesdel.rangi.launch.Launch.strike(self, source);
        }
        if (dealt.is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.LAUNCH_STRIKE)) {
            // the released particles: their kinetic energy, not the weapon, is the damage
            float physical = io.github.miguellopesdel.rangi.launch.Launch.releaseStrike(self, target);
            // out of time: no creature resists it (see OutOfTime), crystals and shields included
            boolean landed = io.github.miguellopesdel.rangi.launch.OutOfTime.strike(target, dealt, physical);
            io.github.miguellopesdel.rangi.launch.Launch.strikeEffect(self, target, physical - 2.0);
            return landed;
        }
        return target.hurt(dealt, amount);
    }
}
