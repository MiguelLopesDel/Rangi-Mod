package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Space is not walled in by a sky. Some mods put an invisible ceiling over the world, above the
 * build limit, that pushes every creature back down each tick. Whoever Space is acting on right
 * now (walking the Impossible Path, or space folding them toward a point) crosses it: whatever
 * pushed them down during their tick event is undone before the tick moves them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class OpenSky {
    /** Client side: the local player's tick count until which space folds around it (Approach). */
    public static volatile int foldUntil = -1;

    /** Where each entity stood when its tick event began (a stack: ticks may nest, per thread). */
    private static final ThreadLocal<Deque<Seen>> SEEN = ThreadLocal.withInitial(ArrayDeque::new);

    private record Seen(LivingEntity entity, double x, double y, double z, Vec3 motion) {
    }

    private OpenSky() {
    }

    /** Whether a Space technique is acting on this entity (both sides). */
    public static boolean free(Entity e) {
        if (e instanceof Player p && ImpossiblePath.active(p)) {
            return true;
        }
        if (e.level().isClientSide()) {
            return e instanceof Player p && p.isLocalPlayer() && p.tickCount <= foldUntil;
        }
        return Approach.folding(e);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        SEEN.get().push(new Seen(e, e.getX(), e.getY(), e.getZ(), e.getDeltaMovement()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void after(LivingEvent.LivingTickEvent event) {
        Deque<Seen> seen = SEEN.get();
        // a tick that never reached here (thrown out of) leaves its entry behind: drop it
        while (!seen.isEmpty() && seen.peek().entity() != event.getEntity()) {
            seen.pop();
        }
        Seen s = seen.poll();
        if (s == null) {
            return;
        }
        LivingEntity e = s.entity();
        // Only a push down from above the world's build limit, straight down: a sky's ceiling.
        if (e.getY() >= s.y() || e.getX() != s.x() || e.getZ() != s.z()
                || s.y() + e.getBbHeight() <= e.level().getMaxBuildHeight() || !free(e)) {
            return;
        }
        e.setPos(s.x(), s.y(), s.z());
        e.setDeltaMovement(s.motion());
    }
}
