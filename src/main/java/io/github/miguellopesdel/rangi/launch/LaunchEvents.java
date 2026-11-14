package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Keeps carried creatures from slipping out of time, and keeps time-flight in check. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LaunchEvents {
    private LaunchEvents() {
    }

    /** A carried creature (or player pressing shift) cannot get off by itself. */
    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && event.getEntityBeingMounted() instanceof LaunchedObjectEntity body
                && !body.isReleasing() && body.isAlive() && !event.getLevel().isClientSide()) {
            event.setCanceled(true);
            // A carried player trying to get off can pass the effect on to whatever it looks at.
            if (event.getEntityMounting() instanceof ServerPlayer rider) {
                net.minecraft.world.phys.Vec3 from = rider.getEyePosition(), to = from.add(rider.getLookAngle().scale(8));
                var hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(rider.level(), rider, from, to,
                        new net.minecraft.world.phys.AABB(from, to).inflate(1), e -> e != body && e.isAlive() && !e.isSpectator());
                net.minecraft.world.entity.Entity other = hit == null ? null
                        : hit.getEntity() instanceof net.minecraftforge.entity.PartEntity<?> part ? part.getParent() : hit.getEntity();
                if (other != null && body.redirect(rider, other)) {
                    rider.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.message.launch_redirected",
                            other.getDisplayName()).withStyle(net.minecraft.ChatFormatting.AQUA), true);
                }
            }
        }
    }

    /** A carried player that teleports (any way) or changes dimension slips out of the Launch. */
    public static void freeCarried(net.minecraft.world.entity.Entity e) {
        if (e instanceof ServerPlayer rider && rider.getVehicle() instanceof LaunchedObjectEntity body) {
            body.free(rider);
            rider.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.message.launch_freed")
                    .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onTeleport(net.minecraftforge.event.entity.EntityTeleportEvent event) {
        if (!event.isCanceled()) {
            freeCarried(event.getEntity());
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onTravel(net.minecraftforge.event.entity.EntityTravelToDimensionEvent event) {
        if (!event.isCanceled()) {
            freeCarried(event.getEntity());
        }
    }

    /**
     * Every Launch hit (fired bodies, volleys, attack-mode blows, frozen air) is made of matter
     * taken out of the flow of time: nothing can alter it, so it passes every defence (armour, enchantments, resistance, shields, invulnerability,
     * immunity phases, other mods cancelling the hit). An excluded entity alone stays out of
     * reach, being out of the world entirely; superior defence (Supremacy) is absolute too.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void onStrike(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (io.github.miguellopesdel.rangi.heart.HeartEvents.absorbed(event)) return;
        if (event.isCanceled() && event.getSource().is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.OUT_OF_TIME)
                && !io.github.miguellopesdel.rangi.authority.Exclusion.excluded(event.getEntity())) {
            event.setCanceled(false);
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void onStrikeHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.isCanceled() && event.getSource().is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.OUT_OF_TIME)
                && !io.github.miguellopesdel.rangi.authority.Exclusion.excluded(event.getEntity())) {
            event.setCanceled(false);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player) {
            Launch.tickFlight(player);
            Launch.tickCharge(player);
            AirCuts.tickGatherer(player);
            TimeFlight.tick(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            AirCuts.tick(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onStartTracking(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof net.minecraft.world.entity.player.Player target) {
            TimeFlight.startTracking(viewer, target);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TimeFlight.forget(player);
            Launch.restoreFlight(player);
        }
    }

    @SubscribeEvent
    public static void onRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TimeFlight.forget(player);
            Launch.restoreFlight(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TimeFlight.forget(player);
            AirCuts.forget(player);
        }
    }

    /** The world closing: the cuts in flight do not carry into the next opened. */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        AirCuts.reset();
    }

    /** A creature loaded back in that was out of time but is carried no more (its body did not come back): it moves again. */
    @SubscribeEvent
    public static void thawOnJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof net.minecraft.world.entity.Mob mob
                && mob.getPersistentData().getBoolean(LaunchedObjectEntity.FROZE) && !(mob.getVehicle() instanceof LaunchedObjectEntity))
            LaunchedObjectEntity.thaw(mob);
    }
}
