package io.github.miguellopesdel.rangi.heart;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.allay.Allay;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.UUID;

/**
 * Who a creature belongs to. Covers vanilla ({@link OwnableEntity}: tamed wolves, cats,
 * parrots, horses...; allays and the player they like) and, by reflection, the usual owner
 * accessors mods use for pets and summons (getOwnerUUID, getOwnerId, getSummonerUUID,
 * getOwner, getSummoner...). Looked up once per class.
 */
public final class Ownership {
    private static final String[] UUID_METHODS = {
            "getOwnerUUID", "getOwnerUuid", "getOwnerId", "getOwnerID", "getOwnerUniqueId",
            "getSummonerUUID", "getSummonerUuid", "getSummonerId", "getSummonerID", "getMasterUUID", "getMasterId",
    };
    private static final String[] ENTITY_METHODS = {"getOwner", "getSummoner", "getMaster"};

    private static final ClassValue<Method> ACCESSOR = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            for (String name : UUID_METHODS) {
                Method m = find(type, name);
                if (m != null && (m.getReturnType() == UUID.class || m.getReturnType() == Optional.class)) {
                    return m;
                }
            }
            for (String name : ENTITY_METHODS) {
                Method m = find(type, name);
                if (m != null && Entity.class.isAssignableFrom(m.getReturnType())) {
                    return m;
                }
            }
            return null;
        }
    };

    private Ownership() {
    }

    public static boolean isOwnedBy(Entity entity, UUID player) {
        return player.equals(ownerOf(entity));
    }

    public static UUID ownerOf(Entity entity) {
        if (entity instanceof OwnableEntity ownable) {
            return ownable.getOwnerUUID();
        }
        if (entity instanceof Allay allay) {
            return allay.getBrain().getMemory(MemoryModuleType.LIKED_PLAYER).orElse(null);
        }
        Method m = ACCESSOR.get(entity.getClass());
        if (m == null) {
            return null;
        }
        try {
            Object value = m.invoke(entity);
            if (value instanceof Optional<?> optional) {
                value = optional.orElse(null);
            }
            if (value instanceof UUID uuid) {
                return uuid;
            }
            if (value instanceof Entity owner) {
                return owner.getUUID();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A mod's accessor misbehaved: treat as unowned
        }
        return null;
    }

    private static Method find(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name);
                if (Modifier.isStatic(m.getModifiers())) {
                    return null;
                }
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                // keep looking up the hierarchy
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }
}
