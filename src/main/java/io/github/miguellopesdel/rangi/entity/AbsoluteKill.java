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
     * Ends a creature that will not let its life go down (its own health writes refuse, or it heals itself whole
     * every tick): its life written as nothing where the game keeps it, or where it keeps a life of its own; its
     * death (heard as any death is: a death another mod cancels stays cancelled); and its body taken out at once,
     * before it heals again, or else by its own dying, which is let reach its last tick. Whether it is ended.
     */
    public static boolean end(LivingEntity victim, net.minecraft.world.damagesource.DamageSource source) {
        if (!victim.isAlive() || victim.level().isClientSide()) return !victim.isAlive();
        io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> {
            lifeGone(victim);
            if (victim.getHealth() > 0) return;
            victim.die(source);
            if (!victim.isDeadOrDying()) return;
            // (at the last tick of its dying before the game lets it go: some let go of it only then, or only after)
            victim.deathTime = Math.max(victim.deathTime, 19);
            if (!victim.isRemoved()) victim.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
            if (!victim.isRemoved()) HELD.put(victim, victim.level().getGameTime() + HOLD);
        });
        return victim.isDeadOrDying() || victim.isRemoved();
    }

    /** How long a death is held, at most (ticks): long enough for any dying to run its course, set back once or twice. */
    static final long HOLD = 200;

    /** Creatures ended and dying still, and until when their death is held. Server thread only. */
    private static final java.util.Map<LivingEntity, Long> HELD = new java.util.WeakHashMap<>();

    /**
     * A death is held: some creatures, dying, keep doing what they do, and among it heal themselves whole or set
     * their life back to the full (a phase of fury, a last stand). At the end of every tick, whatever was ended and
     * has life again has it taken again, so its dying runs on, one tick a time, until the game lets it go its own
     * way (its dying done); a creature of a common kind is gone at once and is never held.
     */
    @SubscribeEvent
    public static void hold(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || HELD.isEmpty()) return;
        HELD.entrySet().removeIf(held -> {
            LivingEntity victim = held.getKey();
            if (victim.isRemoved() || victim.level().getGameTime() > held.getValue()) return true;
            if (victim.getHealth() > 0) io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> lifeGone(victim));
            return false;
        });
    }

    /** Its life as nothing: where the game keeps it, and where it keeps one of its own. */
    private static void lifeGone(LivingEntity victim) {
        victim.getEntityData().set(io.github.miguellopesdel.rangi.mixin.LivingEntityInvoker.rangi$healthData(), 0.0F);
        if (victim.getHealth() > 0) ownLifeGone(victim);
    }

    /**
     * A life a creature keeps in a counter of its own (its health read from a number in its own classes, never the
     * game's): the number that is its health now is set to nothing. Each is tried in turn and put back unless it
     * was the one, so a maximum that happens to equal it is left alone.
     */
    private static void ownLifeGone(LivingEntity victim) {
        float life = victim.getHealth();
        for (Class<?> c = victim.getClass(); c != null && !c.getName().startsWith("net.minecraft."); c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || t != double.class && t != float.class) continue;
                try {
                    f.setAccessible(true);
                    double was = f.getDouble(victim);
                    if (Math.abs(was - life) > Math.max(1e-3, Math.abs(life) * 1e-6)) continue;
                    if (t == double.class) f.setDouble(victim, 0); else f.setFloat(victim, 0);
                    if (victim.getHealth() <= 0) return;
                    if (t == double.class) f.setDouble(victim, was); else f.setFloat(victim, (float) was);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // (a number that cannot be reached is not the one)
                }
            }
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
