package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Whoever the bearing hands let go of comes to no harm from falling, however they were let go
 * (set down, taken off by a teleport, or anything else): until they stand on the ground again, or
 * for five seconds at most, no fall hurts them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class SoftLanding {
    private static final int GRACE = 100;
    private static final Map<UUID, Long> SPARED = new HashMap<>();
    private static boolean listening;

    private SoftLanding() {
    }

    /** A class added while the game runs is not on the event bus by itself (called from a tick that always runs); twice is ignored. */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(SoftLanding.class);
    }

    /** Off the hands, by whatever way. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void off(EntityMountEvent event) {
        if (event.isCanceled() || !event.isDismounting() || event.getLevel().isClientSide()) return;
        if (event.getEntityBeingMounted() instanceof BorneHands && event.getEntityMounting() instanceof ServerPlayer p) {
            p.fallDistance = 0;
            SPARED.put(p.getUUID(), p.level().getGameTime() + GRACE);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void falling(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Long until = SPARED.get(p.getUUID());
        if (until != null && p.level().getGameTime() <= until) {
            event.setDistance(0);
            event.setDamageMultiplier(0);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        Long until = SPARED.get(p.getUUID());
        if (until == null) return;
        long now = p.level().getGameTime();
        // on the ground (a moment after being let go, so the setting down itself is past), or the grace is over
        if (now > until || (p.onGround() && now > until - GRACE + 10)) SPARED.remove(p.getUUID());
        else p.fallDistance = 0;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        SPARED.remove(event.getEntity().getUUID());
    }
}
