package sample;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Does what an eraser does: writes the kept fields, swaps the tick map, removes from the world, reflection, Unsafe. */
public class Attacker {
    public static void erase(Entity e) {
        e.removalReason = Entity.RemovalReason.KILLED;
        e.uuid = null;
        e.id = -2147483647;
    }

    public static void swap(ServerLevel level, Entity e) {
        it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object> copy = new it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap<>(level.entityTickList.active);
        copy.remove(e.id);
        level.entityTickList.active = copy;
    }

    public static void pull(ServerLevel level, Entity e) {
        level.navigatingMobs.remove(e);
        level.entityTickList.active.remove(e.id);
    }

    public static void reflect(Entity e) throws Exception {
        java.lang.reflect.Field f = Entity.class.getField("id");
        f.setInt(e, 99);
        Entity.class.getField("uuid").set(e, null);
    }

    public static void unsafe(Entity e) throws Exception {
        java.lang.reflect.Field t = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        t.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) t.get(null);
        u.putInt(e, u.objectFieldOffset(Entity.class.getField("id")), 55);
    }

    /** Nothing kept here: left as it is. */
    public static int harmless(java.util.Map<String, Integer> m) {
        m.remove("x");
        return m.size();
    }

    /** Writes the removal, then reads it on (as an eraser does): must not fall over. */
    public static boolean shouldDestroy(Entity e) {
        if (e.removalReason == null) e.removalReason = Entity.RemovalReason.KILLED;
        return e.removalReason == Entity.RemovalReason.KILLED;
    }

    public static void stopTick(net.minecraftforge.event.entity.EntityEvent event) {
        event.setCanceled(true);
    }

    /** Stops it being ticked and turns where it was to NaN: must leave nothing of it in place either. */
    public static void freeze(net.minecraft.world.entity.LivingEntity e) {
        e.canUpdate = false;
        e.tickCount = 0;
        e.xo = Double.NaN;
        e.oAttackAnim = Float.MAX_VALUE;
    }

    public static void markDead(net.minecraft.world.entity.LivingEntity e) {
        e.dead = true;
        e.deathTime = 19;
    }
}
