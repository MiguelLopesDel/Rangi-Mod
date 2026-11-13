package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Whatever the arms hold stays where they put it, and still lives: it ticks as ever (it may strike, shoot,
 * cry out, be dazed), but goes nowhere. Its own steering is stopped before its tick; and whatever moved it all
 * the same during its tick (great flying things that work out where they are themselves) is undone right after
 * that tick, before anyone is told where it is (see the level's entity tick, hooked for this).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Restless {
    /** Where each held thing was last put, and when. */
    private static final Map<Entity, Vec3> PUT = new WeakHashMap<>();
    private static final Map<Entity, Long> PUT_AT = new WeakHashMap<>();

    private Restless() {
    }

    /** A held thing put at a place this tick (it is kept there through its next tick). */
    static void put(Entity e, Vec3 at) {
        // (a player held is never kept so: their own client moves them)
        if (e instanceof net.minecraft.world.entity.player.Player) return;
        PUT.put(e, at);
        PUT_AT.put(e, e.level().getGameTime());
    }

    /** Where a thing is held now, if it is (put this tick or the last). */
    private static Vec3 held(Entity e) {
        if (PUT.isEmpty()) return null;
        Long at = PUT_AT.get(e);
        if (at == null) return null;
        long ago = e.level().getGameTime() - at;
        if (ago > 1 || ago < 0) {
            PUT.remove(e);
            PUT_AT.remove(e);
            return null;
        }
        return PUT.get(e);
    }

    /** Held, it steers nowhere of itself: whatever way it would go is stopped before its tick. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void tick(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || held(e) == null) return;
        e.setDeltaMovement(Vec3.ZERO);
        if (e instanceof Mob mob) mob.getNavigation().stop();
    }

    /** Right after a thing's own tick (whatever it did): held, it is back where it was put. */
    public static void after(Entity e) {
        if (e.level().isClientSide) return;
        Vec3 at = held(e);
        if (at == null || e.position().distanceToSqr(at) < 1.0E-6) return;
        e.setPos(at.x, at.y, at.z);
        e.setDeltaMovement(Vec3.ZERO);
        e.fallDistance = 0;
    }
}
