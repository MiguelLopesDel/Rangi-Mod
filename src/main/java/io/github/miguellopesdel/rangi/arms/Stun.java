package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Dazed: a creature shaken senseless (in a hand of the arms) for a while strikes no one and throws nothing,
 * sets itself on no one, stumbles about slowly, stars round its head.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Stun {
    private static final Map<Entity, Long> DAZED = new WeakHashMap<>();

    private Stun() {
    }

    /** Dazed for so many ticks (from now). */
    public static void daze(LivingEntity e, int ticks) {
        DAZED.put(e, e.level().getGameTime() + ticks);
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 2, false, false, false));
        e.addEffect(new MobEffectInstance(MobEffects.CONFUSION, ticks, 0, false, false, false));
        if (e instanceof Mob mob) mob.setTarget(null);
    }

    public static boolean dazed(Entity e) {
        if (e == null || DAZED.isEmpty()) return false;
        Long until = DAZED.get(e);
        if (until == null) return false;
        if (e.level().getGameTime() >= until || !e.isAlive()) {
            DAZED.remove(e);
            return false;
        }
        return true;
    }

    @SubscribeEvent
    public static void tick(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || DAZED.isEmpty() || !dazed(e)) return;
        if (e instanceof Mob mob) {
            mob.setTarget(null);
            mob.setAggressive(false);
            mob.stopUsingItem();
        }
        if (e.tickCount % 6 == 0 && e.level() instanceof ServerLevel level) {
            // stars round its head
            double a = e.tickCount * 0.35;
            level.sendParticles(ParticleTypes.WAX_OFF, e.getX() + Math.cos(a) * 0.5, e.getY() + e.getBbHeight() + 0.25, e.getZ() + Math.sin(a) * 0.5, 1, 0, 0, 0, 0);
        }
    }

    /** It strikes no one. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void attack(LivingAttackEvent event) {
        Entity by = event.getSource().getEntity();
        if (!event.getEntity().level().isClientSide && by != null && dazed(by)) event.setCanceled(true);
    }

    /** It throws nothing. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void thrown(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || DAZED.isEmpty() || !(event.getEntity() instanceof Projectile p)) return;
        if (dazed(p.getOwner())) event.setCanceled(true);
    }
}
