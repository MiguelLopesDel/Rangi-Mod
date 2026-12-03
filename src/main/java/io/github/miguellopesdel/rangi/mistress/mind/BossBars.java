package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether a kind of creature carries a boss bar of its own (a ServerBossEvent field anywhere in its class): the
 * plainest sign of a boss, whatever the mod that made it says of its category or tags.
 */
final class BossBars {
    private static final Map<Class<?>, Boolean> KNOWN = new ConcurrentHashMap<>();

    private BossBars() {
    }

    static boolean has(Entity e) {
        Class<?> c = e.getClass();
        Boolean known = KNOWN.get(c);
        if (known == null) {
            known = scan(c);
            KNOWN.put(c, known);
        }
        return known;
    }

    private static boolean scan(Class<?> c) {
        for (Class<?> k = c; k != null && k != Entity.class && k != Object.class; k = k.getSuperclass()) {
            try {
                for (var f : k.getDeclaredFields()) if (ServerBossEvent.class.isAssignableFrom(f.getType())) return true;
            } catch (Throwable ignored) {
                // a class that cannot be read is no boss we can see
            }
        }
        return false;
    }
}
