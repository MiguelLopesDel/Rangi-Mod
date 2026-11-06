package io.github.miguellopesdel.rangi.entity;

import net.minecraft.world.entity.LivingEntity;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The Cosmic Eye's damage cannot be cancelled. Protection from other mods (immunity
 * armor, totems, boss shields...) usually cancel the attack, hurt or death events;
 * these listeners run last and undo that for the eye's damage type only.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AbsoluteKill {
    private AbsoluteKill() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onAttack(LivingAttackEvent event) {
        force(event, event.getSource());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onHurt(LivingHurtEvent event) {
        if (force(event, event.getSource())) {
            event.setAmount(Float.MAX_VALUE);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDamage(LivingDamageEvent event) {
        if (force(event, event.getSource())) {
            event.setAmount(Float.MAX_VALUE);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDeath(LivingDeathEvent event) {
        // Rangi's Limbo is the one place even the eye cannot kill in
        if (io.github.miguellopesdel.rangi.limbo.Limbo.isLimbo(event.getEntity().level())
                && event.getEntity() instanceof net.minecraft.world.entity.player.Player) {
            return;
        }
        if (force(event, event.getSource())) {
            // Some protections also heal the victim back up while cancelling the death
            io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> event.getEntity().setHealth(0.0F));
        }
    }

    /**
     * Kills a creature with absolute damage, whatever its health, armour or protections: the
     * hit itself, then (for bosses with immunity phases) the death directly.
     */
    public static void kill(LivingEntity victim, net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> type,
                            net.minecraft.world.entity.Entity cause, net.minecraft.world.entity.Entity attacker) {
        var source = new net.minecraft.world.damagesource.DamageSource(victim.level().registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolderOrThrow(type), cause, attacker);
        if (attacker instanceof net.minecraft.world.entity.player.Player player) {
            victim.setLastHurtByPlayer(player);
        }
        victim.invulnerableTime = 0;
        victim.hurt(source, Float.MAX_VALUE);
        if (victim.isAlive()) {
            io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> {
                victim.setHealth(0.0F);
                victim.die(source);
            });
        }
    }

    /** Un-cancels the event if it is the eye's damage. Returns true when the source is the eye's. */
    private static boolean force(Event event, DamageSource source) {
        if (source == null || !source.is(ModDamageTypes.ABSOLUTE)) {
            return false;
        }
        // An excluded entity is out of every interaction of the world, absolute damage included.
        if (event instanceof net.minecraftforge.event.entity.living.LivingEvent le
                && io.github.miguellopesdel.rangi.authority.Exclusion.excluded(le.getEntity())) {
            return false;
        }
        if (event.isCanceled()) {
            event.setCanceled(false);
        }
        return true;
    }
}
