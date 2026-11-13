package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Whatever the arms hold stays where they put it. Most creatures do, held: their own steering is stopped.
 * Some will not (great flying things that work out where they are themselves each tick, whatever moved
 * them): held and found away from where the hands put them, they are told apart, and, for as long as they are
 * held, do nothing of themselves at all (not a move, not a blow) until let go.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Restless {
    /** How far from where it was put a held thing may be found before it is taken for one that moves itself. */
    private static final double DRIFT = 0.3;
    /** Things found moving themselves while held, and the last tick each was held. */
    private static final Map<Entity, Long> HELD = new WeakHashMap<>();
    /** Where each held thing was last put, and when. */
    private static final Map<Entity, Vec3> PUT = new WeakHashMap<>();
    private static final Map<Entity, Long> PUT_AT = new WeakHashMap<>();

    private Restless() {
    }

    /**
     * A held thing about to be put at a place: if it was put somewhere last tick and has gone from there of
     * itself since, it is one that moves itself, and is kept from it while held.
     */
    static void put(Entity e, Vec3 at) {
        // (a player held is never stopped from ticking: their own client moves them, and their life goes on)
        if (e instanceof net.minecraft.world.entity.player.Player) return;
        long now = e.level().getGameTime();
        Vec3 last = PUT.get(e);
        Long lastAt = PUT_AT.get(e);
        if (last != null && lastAt != null && now - lastAt <= 1 && e.position().distanceTo(last) > DRIFT) HELD.put(e, now);
        else if (HELD.containsKey(e)) HELD.put(e, now);
        PUT.put(e, at);
        PUT_AT.put(e, now);
    }

    /** Held now, and one of those that move themselves: its own tick does not run (while it lives). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void tick(LivingEvent.LivingTickEvent event) {
        if (HELD.isEmpty()) return;
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide) return;
        Long at = HELD.get(e);
        if (at == null) return;
        // (let go of a while ago: itself again)
        if (e.level().getGameTime() - at > 2) {
            HELD.remove(e);
            return;
        }
        if (e.isAlive() && e.getHealth() > 0) {
            e.setDeltaMovement(Vec3.ZERO);
            // (what its own tick would count down still does: it can be struck again, as anything held can)
            if (e.invulnerableTime > 0) e.invulnerableTime--;
            if (e.hurtTime > 0) e.hurtTime--;
            event.setCanceled(true);
        }
    }
}
