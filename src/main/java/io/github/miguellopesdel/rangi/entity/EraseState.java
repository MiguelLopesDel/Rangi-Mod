package io.github.miguellopesdel.rangi.entity;

import io.github.miguellopesdel.rangi.mixin.LivingEntityInvoker;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Creatures killed by the Cosmic Eye are "erased": their body turns black, green cracks
 * spread, it evaporates in green flames under a purple cross. It does not fall over: it
 * freezes in place for {@link #DURATION} ticks instead of vanilla's 20-tick death.
 */
public final class EraseState {
    public static final String TAG = "rangi:erased";
    public static final int DURATION = 60;
    /** Safety cap when fast-forwarding a creature's own death logic. */
    private static final int MAX_DEATH_TICKS = 600;
    /** Client side: ids of entities currently being erased (filled by ErasePacket). */
    public static final Set<Integer> CLIENT_IDS = ConcurrentHashMap.newKeySet();

    private EraseState() {
    }

    public static void mark(LivingEntity entity) {
        entity.getPersistentData().putBoolean(TAG, true);
    }

    /**
     * Replaces the normal tick of an erased creature: it stays exactly where and how it was.
     * The server counts the erase time in deathTime (not synced) and removes it at the end,
     * without the vanilla death poof. The client keeps deathTime at 0 so no renderer tilts it.
     */
    public static void tickFrozen(LivingEntity entity) {
        entity.setDeltaMovement(Vec3.ZERO);
        entity.setOldPosAndRot();
        entity.yBodyRotO = entity.yBodyRot;
        entity.yHeadRotO = entity.yHeadRot;
        if (entity.level().isClientSide()) {
            entity.deathTime = 0;
            return;
        }
        entity.deathTime++;
        if (entity.deathTime >= DURATION && !entity.isRemoved()) {
            finishDeath(entity);
        }
    }

    /**
     * Runs the creature's own death logic to completion in one go. Many modded bosses only
     * drop their loot at the end of their death animation, inside
     * tickDeath, which never ran while the body was frozen.
     */
    private static void finishDeath(LivingEntity entity) {
        entity.deathTime = 0;
        for (int i = 0; i < MAX_DEATH_TICKS && !entity.isRemoved(); i++) {
            ((LivingEntityInvoker) entity).rangi$tickDeath();
        }
        if (!entity.isRemoved()) {
            entity.remove(Entity.RemovalReason.KILLED);
        }
    }

    public static boolean isErasing(LivingEntity entity) {
        return entity.level().isClientSide()
                ? CLIENT_IDS.contains(entity.getId())
                : entity.getPersistentData().getBoolean(TAG);
    }
}
