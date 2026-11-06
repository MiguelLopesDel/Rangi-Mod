package io.github.miguellopesdel.rangi.heart;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Every heart bond in the world, across all dimensions, saved with the overworld data.
 * Bearers are tracked by UUID so they are found wherever they are (or get pending damage).
 */
public final class HeartRegistry extends SavedData {
    private static final String NAME = "rangi_hearts";
    private final Map<UUID, HeartBond> byBearer = new HashMap<>();

    public static HeartRegistry get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(HeartRegistry::load, HeartRegistry::new, NAME);
    }

    public HeartBond bond(UUID bearer) {
        return byBearer.get(bearer);
    }

    public void add(HeartBond bond) {
        byBearer.put(bond.bearer, bond);
        setDirty();
    }

    public HeartBond remove(UUID bearer) {
        HeartBond removed = byBearer.remove(bearer);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    public List<HeartBond> bondsOf(UUID owner) {
        List<HeartBond> out = new ArrayList<>();
        for (HeartBond bond : byBearer.values()) {
            if (bond.owner.equals(owner)) {
                out.add(bond);
            }
        }
        return out;
    }

    public Collection<HeartBond> all() {
        return byBearer.values();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (HeartBond bond : byBearer.values()) {
            list.add(bond.save());
        }
        tag.put("bonds", list);
        return tag;
    }

    private static HeartRegistry load(CompoundTag tag) {
        HeartRegistry registry = new HeartRegistry();
        for (Tag t : tag.getList("bonds", Tag.TAG_COMPOUND)) {
            HeartBond bond = HeartBond.load((CompoundTag) t);
            registry.byBearer.put(bond.bearer, bond);
        }
        return registry;
    }
}
