package io.github.miguellopesdel.rangi.law;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.LawRule;
import io.github.miguellopesdel.rangi.heart.HeartGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The rules themselves (solid water and blocked direct teleports live in mixins). */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LawEvents {
    /** Players whose flight a no-flight domain took: whether they could fly before. */
    private static final Map<UUID, Boolean> GROUNDED = new HashMap<>();

    private LawEvents() {
    }

    // ------------------------------------------------------------------ ticking rules

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        Set<UUID> groundedNow = new HashSet<>();
        for (Laws.Domain d : Laws.domains(level)) {
            AABB box = new AABB(d.centre(), d.centre()).inflate(d.radius());
            if (d.rule() == LawRule.REFLECT) {
                for (Projectile p : level.getEntitiesOfClass(Projectile.class, box, p -> d.contains(p.position()))) {
                    reflect(p, d);
                }
            } else if (d.rule() == LawRule.NO_FLIGHT) {
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                        e -> d.contains(e.position()) && !d.owner().equals(e.getUUID()))) {
                    if (e instanceof ServerPlayer p) {
                        ground(p);
                        groundedNow.add(p.getUUID());
                    } else {
                        sink(e);
                    }
                }
            }
        }
        // Players who left every no-flight domain get their flight back.
        for (UUID id : Set.copyOf(GROUNDED.keySet())) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p == null || p.level() == level && !groundedNow.contains(id)) {
                Boolean could = GROUNDED.remove(id);
                if (p != null && Boolean.TRUE.equals(could) && !p.getAbilities().mayfly) {
                    p.getAbilities().mayfly = true;
                    p.onUpdateAbilities();
                }
            }
        }
    }

    /** Turn a projectile back toward whoever fired it (the domain's own owner's shots are left alone). */
    private static void reflect(Projectile p, Laws.Domain d) {
        Entity owner = p.getOwner();
        Vec3 motion = p.getDeltaMovement();
        if (owner == null || owner.getUUID().equals(d.owner()) || !owner.isAlive() || owner.level() != p.level()
                || motion.lengthSqr() < 1.0E-4) {
            return; // ownerless, ours, or stuck in the ground
        }
        Vec3 to = owner.getEyePosition().subtract(p.position());
        if (to.lengthSqr() < 1.0E-4) {
            return;
        }
        Vec3 dir = to.normalize();
        double speed = Math.max(motion.length(), 0.8);
        p.setDeltaMovement(dir.scale(speed));
        if (p instanceof AbstractHurtingProjectile fireball) {
            fireball.xPower = dir.x * 0.1;
            fireball.yPower = dir.y * 0.1;
            fireball.zPower = dir.z * 0.1;
        }
        p.hasImpulse = true;
        p.hurtMarked = true;
    }

    private static void ground(ServerPlayer p) {
        if (p.isCreative() || p.isSpectator()) {
            return;
        }
        var abilities = p.getAbilities();
        if (abilities.mayfly || abilities.flying) {
            GROUNDED.putIfAbsent(p.getUUID(), abilities.mayfly);
            abilities.mayfly = false;
            abilities.flying = false;
            p.onUpdateAbilities();
        }
        if (p.isFallFlying()) {
            p.stopFallFlying();
        }
    }

    /** Flying creatures cannot hold themselves up: they sink, whatever their own flight is. */
    private static void sink(LivingEntity e) {
        boolean flier = e.isNoGravity() || !e.onGround() && e.getDeltaMovement().y > -0.5 && !e.isInWater();
        if (!flier) {
            return;
        }
        e.setNoGravity(false);
        Vec3 m = e.getDeltaMovement();
        e.setDeltaMovement(m.x * 0.9, Math.min(m.y, 0.0) - 0.12, m.z * 0.9);
        e.hurtMarked = true;
    }

    /** The no-flight domain also stops Rangi's own time-flight from being granted back. */
    public static boolean grounded(Player player) {
        return Laws.binds(player, LawRule.NO_FLIGHT);
    }

    // ------------------------------------------------------------------ damage, death, falling

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide()) {
            return;
        }
        if (event.getSource().is(DamageTypeTags.IS_FALL) && Laws.at(e.level(), e.position(), LawRule.NO_FALL) != null) {
            event.setCanceled(true);
            return;
        }
        if (!HeartGuard.inAbsolute() && Laws.ownerInside(e, LawRule.DAMAGE_HEALS)
                && !event.getSource().is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.ABSOLUTE)
                && !event.getSource().is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.OUT_OF_TIME)) {
            event.setCanceled(true);
            e.heal(event.getAmount());
        }
    }

    /** Health written directly (mods that skip the attack event) heals the owner too. */
    public static boolean healsInstead(LivingEntity e, float amount) {
        if (!HeartGuard.inAbsolute() && Laws.ownerInside(e, LawRule.DAMAGE_HEALS)) {
            HeartGuard.absolute(() -> e.setHealth(Math.min(e.getMaxHealth(), e.getHealth() + amount)));
            return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (!e.level().isClientSide() && !HeartGuard.inAbsolute() && Laws.ownerInside(e, LawRule.DAMAGE_HEALS)
                && !event.getSource().is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.ABSOLUTE)) {
            event.setCanceled(true);
            HeartGuard.absolute(() -> e.setHealth(e.getMaxHealth()));
        }
    }

    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        LivingEntity e = event.getEntity();
        if (!e.level().isClientSide() && Laws.at(e.level(), e.position(), LawRule.NO_FALL) != null) {
            event.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ teleporting

    /** Whether moving an entity from where it is to a point would break a no-teleport domain. */
    public static boolean teleportForbidden(Entity e, Vec3 target) {
        if (e.level().isClientSide()) {
            return false;
        }
        if (io.github.miguellopesdel.rangi.authority.Prisons.holds(e, target)) {
            return true; // a prisoner cannot teleport out of its prison either
        }
        for (Laws.Domain d : Laws.domains(e.level())) {
            if (d.rule() == LawRule.NO_TELEPORT && !d.owner().equals(e.getUUID())
                    && (d.contains(e.position()) || target != null && d.contains(target))) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        if (teleportForbidden(event.getEntity(), new Vec3(event.getTargetX(), event.getTargetY(), event.getTargetZ()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTravel(EntityTravelToDimensionEvent event) {
        if (teleportForbidden(event.getEntity(), null)) {
            event.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ explosions

    @SubscribeEvent
    public static void onExplosionStart(ExplosionEvent.Start event) {
        if (Laws.at(event.getLevel(), event.getExplosion().getPosition(), LawRule.NO_EXPLOSIONS) != null) {
            event.setCanceled(true);
        }
    }

    /** An explosion from outside does not reach anything inside. */
    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        var level = event.getLevel();
        event.getAffectedBlocks().removeIf(pos -> Laws.at(level, Vec3.atCenterOf(pos), LawRule.NO_EXPLOSIONS) != null);
        event.getAffectedEntities().removeIf(e -> Laws.at(level, e.position(), LawRule.NO_EXPLOSIONS) != null);
    }

    // ------------------------------------------------------------------ sync

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Laws.send(p);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Laws.send(p);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Laws.send(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            // the flight it had is given back before it is saved (the logout comes first): else it is saved without
            // it, and flight from anywhere else never returns; back inside the domain, it is grounded again
            Boolean could = GROUNDED.remove(p.getUUID()); // the domain itself stays: it is saved with the world
            if (Boolean.TRUE.equals(could) && !p.getAbilities().mayfly) {
                p.getAbilities().mayfly = true;
                p.onUpdateAbilities();
            }
        }
    }

    @SubscribeEvent
    public static void onStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        Laws.load(event.getServer());
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        Laws.clear();
        GROUNDED.clear();
    }
}
