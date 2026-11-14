package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/** World-owned territory, immutable blueprints and the persistent named-entity atlas. */
public final class LimboRealmData extends SavedData {
    private static volatile LimboRealmData active;
    private static MinecraftServer activeServer;
    public UUID owner;
    public String ownerName = "";
    public final List<Region> regions = new ArrayList<>();
    public final List<Blueprint> blueprints = new ArrayList<>();
    public final Map<UUID, Named> atlas = new LinkedHashMap<>();
    public final Map<Long, Integer> islandChunks = new HashMap<>();
    public BlockPos cornerA, cornerB;
    public String original = "";

    public record Region(String id, String name, BlockPos min, BlockPos max, boolean visitors, boolean entities) {
        public boolean contains(BlockPos p) {
            return p.getX() >= min.getX() && p.getX() <= max.getX() && p.getY() >= min.getY() && p.getY() <= max.getY()
                    && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
        }
        public boolean intersects(BlockPos a, BlockPos b) {
            return min.getX() <= b.getX() && max.getX() >= a.getX() && min.getY() <= b.getY() && max.getY() >= a.getY()
                    && min.getZ() <= b.getZ() && max.getZ() >= a.getZ();
        }
        CompoundTag tag() {
            CompoundTag t = bounds(min, max); t.putString("id", id); t.putString("name", name);
            t.putBoolean("visitors", visitors); t.putBoolean("entities", entities); return t;
        }
    }
    public record Blueprint(String id, String name, BlockPos min, BlockPos max, boolean snapshot, long created, int tiles) {
        public CompoundTag tag() {
            CompoundTag t = bounds(min, max); t.putString("id", id); t.putString("name", name);
            t.putBoolean("snapshot", snapshot); t.putLong("created", created); t.putInt("tiles", tiles); return t;
        }
    }
    public record Named(UUID id, String name, double x, double y, double z, boolean player) {
        public CompoundTag tag() {
            CompoundTag t = new CompoundTag(); t.putUUID("id", id); t.putString("name", name);
            t.putDouble("x", x); t.putDouble("y", y); t.putDouble("z", z); t.putBoolean("player", player); return t;
        }
    }
    public static LimboRealmData get(MinecraftServer server) {
        if (active == null || activeServer != server) {
            active = server.overworld().getDataStorage().computeIfAbsent(LimboRealmData::load, LimboRealmData::new, "rangi_limbo_realm");
            activeServer = server;
        }
        return active;
    }
    public static LimboRealmData current() { return active; }
    public static void clear() { active = null; activeServer = null; }
    /**
     * The limbo is the Rangi's: when the power passes to someone else, the territory (and what is built and
     * kept in it) passes with it, instead of staying with one who no longer holds it.
     */
    public static void passTo(ServerPlayer player) {
        LimboRealmData d = get(player.server);
        if (d.owner == null || d.owner.equals(player.getUUID())) return;
        d.owner = player.getUUID(); d.ownerName = player.getGameProfile().getName(); d.setDirty();
    }
    public boolean isOwner(UUID id) { return owner != null && owner.equals(id); }
    public boolean claim(ServerPlayer player) {
        if (owner == null && RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LIMBO) && Limbo.isLimbo(player.level())) {
            owner = player.getUUID(); ownerName = player.getGameProfile().getName();
            long[] home = LimboData.get(player.server).home();
            BoundingBox b = LimboStructures.bounds((int) home[0], (int) home[1]);
            regions.add(new Region("main", "Base principal", new BlockPos(b.minX(), -256, b.minZ()),
                    new BlockPos(b.maxX(), 511, b.maxZ()), false, false)); setDirty();
        }
        return isOwner(player.getUUID());
    }
    public Region main() { return regions.stream().filter(r -> r.id.equals("main")).findFirst().orElse(null); }
    public void permissions(String id, boolean visitors, boolean entities) {
        for (int i = 0; i < regions.size(); i++) {
            Region r = regions.get(i);
            if (r.id.equals(id)) { regions.set(i, new Region(r.id, r.name, r.min, r.max, visitors, entities)); setDirty(); return; }
        }
    }
    public Blueprint blueprint(String id) { return blueprints.stream().filter(b -> b.id.equals(id)).findFirst().orElse(null); }
    public static CompoundTag bounds(BlockPos min, BlockPos max) {
        CompoundTag t = new CompoundTag(); t.putLong("min", min.asLong()); t.putLong("max", max.asLong()); return t;
    }
    @Override public CompoundTag save(CompoundTag t) {
        if (owner != null) t.putUUID("owner", owner);
        t.putString("ownerName", ownerName); t.putString("original", original);
        if (cornerA != null) t.putLong("a", cornerA.asLong()); if (cornerB != null) t.putLong("b", cornerB.asLong());
        ListTag rs = new ListTag(); regions.forEach(r -> rs.add(r.tag())); t.put("regions", rs);
        ListTag bs = new ListTag(); blueprints.forEach(b -> bs.add(b.tag())); t.put("blueprints", bs);
        ListTag chunks = new ListTag(); islandChunks.forEach((key, progress) -> { CompoundTag c = new CompoundTag(); c.putLong("pos", key); c.putInt("progress", progress); chunks.add(c); }); t.put("islandChunks", chunks);
        ListTag ns = new ListTag(); atlas.values().forEach(n -> ns.add(n.tag())); t.put("atlas", ns); return t;
    }
    private static LimboRealmData load(CompoundTag t) {
        LimboRealmData d = new LimboRealmData(); if (t.hasUUID("owner")) d.owner = t.getUUID("owner");
        d.ownerName = t.getString("ownerName"); d.original = t.getString("original");
        if (t.contains("a")) d.cornerA = BlockPos.of(t.getLong("a")); if (t.contains("b")) d.cornerB = BlockPos.of(t.getLong("b"));
        for (Tag v : t.getList("regions", Tag.TAG_COMPOUND)) {
            CompoundTag r = (CompoundTag) v; d.regions.add(new Region(r.getString("id"), r.getString("name"),
                    BlockPos.of(r.getLong("min")), BlockPos.of(r.getLong("max")), r.getBoolean("visitors"), r.getBoolean("entities")));
        }
        for (Tag v : t.getList("blueprints", Tag.TAG_COMPOUND)) {
            CompoundTag b = (CompoundTag) v; d.blueprints.add(new Blueprint(b.getString("id"), b.getString("name"),
                    BlockPos.of(b.getLong("min")), BlockPos.of(b.getLong("max")), b.getBoolean("snapshot"), b.getLong("created"), b.getInt("tiles")));
        }
        for (Tag v : t.getList("islandChunks", Tag.TAG_COMPOUND)) { CompoundTag c = (CompoundTag) v; d.islandChunks.put(c.getLong("pos"), c.getInt("progress")); }
        for (Tag v : t.getList("atlas", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) v;
            if (n.hasUUID("id")) { Named a = new Named(n.getUUID("id"), n.getString("name"), n.getDouble("x"), n.getDouble("y"), n.getDouble("z"), n.getBoolean("player")); d.atlas.put(a.id, a); }
        }
        return d;
    }
}
