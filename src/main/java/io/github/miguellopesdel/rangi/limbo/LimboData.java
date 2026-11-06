package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the Citadels are: the original at (0, 0) plus the replicas the player asked for, and
 * which one is home. Mirrored in a static list for the chunk generator (worker threads).
 */
public final class LimboData extends SavedData {
    private static final String NAME = "rangi_limbo";
    /** Swapped atomically (never mutated), so generator threads never see a half-updated list. */
    private static volatile List<long[]> ORIGINS = List.of(new long[]{0, 0});

    private final List<long[]> origins = new ArrayList<>();
    private int home;

    public static LimboData get(MinecraftServer server) {
        LimboData data = server.overworld().getDataStorage().computeIfAbsent(LimboData::load, LimboData::new, NAME);
        data.publish();
        return data;
    }

    /** Thread-safe snapshot used by the generator. */
    public static List<long[]> origins() {
        return ORIGINS;
    }

    private LimboData() {
        origins.add(new long[]{0, 0});
    }

    private void publish() {
        List<long[]> copy = new ArrayList<>();
        for (long[] o : origins) {
            copy.add(o.clone());
        }
        ORIGINS = List.copyOf(copy);
    }

    public long[] home() {
        return origins.get(Math.min(home, origins.size() - 1));
    }

    /** Adds a replica far out in still ungenerated void and makes it home. */
    public long[] addReplica() {
        int n = origins.size();
        double angle = n * 2.399963; // golden angle: replicas spread out evenly
        long distance = 6000L + 3000L * n;
        long[] origin = {Math.round(Math.cos(angle) * distance), Math.round(Math.sin(angle) * distance)};
        origins.add(origin);
        home = origins.size() - 1;
        setDirty();
        publish();
        return origin;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (long[] o : origins) {
            list.add(new LongArrayTag(o));
        }
        tag.put("origins", list);
        tag.putInt("home", home);
        return tag;
    }

    private static LimboData load(CompoundTag tag) {
        LimboData data = new LimboData();
        data.origins.clear();
        for (Tag t : tag.getList("origins", Tag.TAG_LONG_ARRAY)) {
            data.origins.add(((LongArrayTag) t).getAsLongArray());
        }
        if (data.origins.isEmpty()) {
            data.origins.add(new long[]{0, 0});
        }
        data.home = tag.getInt("home");
        return data;
    }
}
