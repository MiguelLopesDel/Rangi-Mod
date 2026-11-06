package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The Limbo's rules: closed to outsiders, deathless, and endless in both directions. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LimboEvents {
    private LimboEvents() {
    }

    /**
     * Portals, /tp, other mods' teleporters: nobody gets in unless Rangi brings them, and nobody
     * gets out unless Rangi lets them. Short of that, dying is the only way out.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTravel(EntityTravelToDimensionEvent event) {
        Entity e = event.getEntity();
        if (Limbo.permitted(e) || holder(e)) {
            return;
        }
        if (event.getDimension() == ModWorldgen.LIMBO || Limbo.isLimbo(e.level())) {
            event.setCanceled(true);
        }
    }

    /** Whoever holds the Limbo comes and goes as they please. */
    static boolean holder(Entity e) {
        return e instanceof Player p && io.github.miguellopesdel.rangi.ability.RangiPowers.can(p, io.github.miguellopesdel.rangi.ability.RangiAbility.LIMBO);
    }

    /** In the Limbo its holder cannot die: the fatal blow leaves them at half a heart. Anyone else can. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && Limbo.isLimbo(player.level()) && holder(player) && !io.github.miguellopesdel.rangi.heart.Rebirth.dying(player)) {
            event.setCanceled(true);
            player.setHealth(1.0F);
        }
    }

    /**
     * Dying in the Limbo, anyone but its holder loses what they carry, whatever keepInventory
     * says: it all stays behind, in the void, with the experience.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeathLoseAll(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || !Limbo.isLimbo(player.level()) || holder(player)
                || io.github.miguellopesdel.rangi.heart.Rebirth.dying(player)) {
            return;
        }
        if (player.level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)) {
            player.getInventory().dropAll();
            net.minecraft.world.entity.ExperienceOrb.award(player.serverLevel(), player.position(), Math.min(100, player.totalExperience));
            player.setExperienceLevels(0);
            player.setExperiencePoints(0);
            player.totalExperience = 0;
        }
    }

    /** No one but its holder sets a spawn point in the Limbo: dying always leads out. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSetSpawn(net.minecraftforge.event.entity.player.PlayerSetSpawnEvent event) {
        if (event.getSpawnLevel() == ModWorldgen.LIMBO && event.getNewSpawn() != null && !holder(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Falling out of the bottom brings you back from the top (and the other way round). */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !Limbo.isLimbo(player.level())) {
            return;
        }
        LimboRealmData.get(player.server).claim(player);
        int min = player.level().getMinBuildHeight();
        int max = player.level().getMaxBuildHeight();
        if (player.getY() < min + 2) {
            player.fallDistance = 0.0F;
            player.teleportTo(player.getX(), max - 4, player.getZ());
        } else if (player.getY() > max + 48) {
            player.fallDistance = 0.0F;
            player.teleportTo(player.getX(), min + 4, player.getZ());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        io.github.miguellopesdel.rangi.network.RangiNetwork.registerManagement();
        LimboRealmData.get(server);
        LimboAtlas.tick(server);
        LimboBlueprints.tick(server);
        LimboIslands.tick(server);
    }

    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) { LimboManagement.reset(); }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        LimboData.get(event.getServer()); // publish the home origins before any Limbo chunk generates
        LimboStructures.load(event.getServer());
    }
}
