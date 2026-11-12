package io.github.miguellopesdel.rangi.arms;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;

import java.util.ArrayList;

/** Periodic spatial batching; pickup, repair and experience events remain on the normal orb path. */
public final class ExperienceClusters {
    static final int INTERVAL = 10;
    static final int MAX_VALUE = Short.MAX_VALUE;

    private record Bundle(ExperienceOrb orb, CompoundTag data, long amount) { }

    private ExperienceClusters() { }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % INTERVAL != 0) return;
        for (ServerLevel level : server.getAllLevels()) compact(level);
    }

    private static void compact(ServerLevel level) {
        // Finish iteration before discarding entities; no entity query or pairwise search per orb.
        ArrayList<ExperienceOrb> orbs = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.getClass() == ExperienceOrb.class && !entity.isRemoved()
                    && !entity.hasCustomName() && !entity.isInvulnerable()
                    && !entity.isNoGravity() && entity.getPersistentData().isEmpty()) {
                orbs.add((ExperienceOrb) entity);
            }
        }
        if (orbs.size() < 2) return;
        Long2ObjectOpenHashMap<Bundle> cells = new Long2ObjectOpenHashMap<>();
        for (ExperienceOrb orb : orbs) {
            // Custom capabilities may own state that cannot safely be combined with another entity.
            CompoundTag data = orb.serializeNBT();
            if (!data.getCompound("ForgeCaps").isEmpty()) continue;
            long amount = amount(orb.getValue(), data.getInt("Count"));
            if (amount <= 0 || amount > MAX_VALUE) continue;
            long cell = cell(orb.getX(), orb.getY(), orb.getZ());
            Bundle into = cells.get(cell);
            int combined = into == null ? -1 : combined(into.amount, amount);
            if (combined < 0 || into.orb.isRemoved()) {
                cells.put(cell, new Bundle(orb, data, amount));
                continue;
            }
            // Value is serialized as a signed short. Never wrap it or truncate a counted vanilla stack.
            combine(into.data, combined, data.getShort("Age"));
            into.orb.readAdditionalSaveData(into.data);
            orb.discard();
            cells.put(cell, new Bundle(into.orb, into.data, combined));
        }
    }

    static long cell(double x, double y, double z) {
        return BlockPos.asLong(Mth.floor(x) >> 2, Mth.floor(y) >> 2, Mth.floor(z) >> 2);
    }

    static long amount(int value, int count) {
        return (long) value * Math.max(1, count);
    }

    static int combined(long into, long from) {
        if (into <= 0 || from <= 0 || into > MAX_VALUE || from > MAX_VALUE - into) return -1;
        return (int) (into + from);
    }

    static void combine(CompoundTag data, int value, int offeredAge) {
        data.putShort("Value", (short) value);
        data.putInt("Count", 1);
        data.putShort("Age", (short) Math.min(data.getShort("Age"), offeredAge));
    }
}
