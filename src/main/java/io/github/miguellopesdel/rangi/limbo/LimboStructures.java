package io.github.miguellopesdel.rangi.limbo;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Ready-made structures composing the Limbo. Build the hub in game (by hand, or with a
 * building tool), save it with {@code /rangi limbo export}, and every newly generated
 * Limbo area gets it, around each Citadel origin (the original and every replica).
 *
 * <p>Files live outside the mod, in {@code config/rangi/limbo/}: one {@code .nbt} structure
 * per export and {@code layout.json} with where each goes (relative to a home origin).
 * They are third-party builds, so they stay out of the mod jar and out of git.
 */
public final class LimboStructures {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** One structure stamped at an offset from every home origin. */
    public record Placement(String name, StructureTemplate template, BlockPos offset, Rotation rotation) {
        BoundingBox box(long ox, long oz) {
            BlockPos at = new BlockPos((int) ox + offset.getX(), offset.getY(), (int) oz + offset.getZ());
            return template.getBoundingBox(new StructurePlaceSettings().setRotation(rotation), at);
        }
    }

    /** Immutable snapshot read by the chunk generator's worker threads. */
    private static volatile List<Placement> placements = List.of();
    private static volatile BlockPos spawn = new BlockPos(0, LimboArchitecture.PLATFORM_Y + 1, 60);
    private static volatile float spawnYaw = 180.0F;

    private LimboStructures() {
    }

    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve("rangi").resolve("limbo");
    }

    public static List<Placement> placements() {
        return placements;
    }

    public static int count() {
        return placements.size() + LimboTileLibrary.count();
    }

    public static BoundingBox bounds(int ox, int oz) {
        BoundingBox box = new BoundingBox(ox - 96, -256, oz - 96, ox + 96, 511, oz + 96);
        BoundingBox tiles = LimboTileLibrary.bounds();
        if (tiles != null) box.encapsulate(new BoundingBox(ox + tiles.minX() - 16, -256, oz + tiles.minZ() - 16, ox + tiles.maxX() + 16, 511, oz + tiles.maxZ() + 16));
        for (Placement p : placements) box.encapsulate(p.box(ox, oz));
        return box;
    }

    /**
     * Whether column (dx, dz), relative to a home origin, belongs to the home: the base clearing,
     * the tile estate or a layout placement. Islands never grow there.
     */
    public static boolean reserves(long dx, long dz) {
        if (Math.abs(dx) <= 96 && Math.abs(dz) <= 96) return true;
        if (LimboTileLibrary.covers(dx, dz)) return true;
        for (Placement p : placements) {
            BoundingBox b = p.box(0, 0);
            if (dx >= b.minX() && dx <= b.maxX() && dz >= b.minZ() && dz <= b.maxZ()) return true;
        }
        return false;
    }

    public static BlockPos spawn() {
        return spawn;
    }

    public static float spawnYaw() {
        return spawnYaw;
    }

    /** (Re)loads layout.json and its structures. Called when the server starts. */
    public static void load(MinecraftServer server) {
        List<Placement> loaded = new ArrayList<>();
        Path layout = folder().resolve("layout.json");
        if (Files.exists(layout)) {
            try (Reader reader = Files.newBufferedReader(layout)) {
                JsonObject root = GSON.fromJson(reader, JsonObject.class);
                LimboTileLibrary.configure(root, folder(), server);
                if (root.has("spawn")) {
                    JsonObject point = root.getAsJsonObject("spawn");
                    spawn = new BlockPos(point.get("x").getAsInt(), point.get("y").getAsInt(), point.get("z").getAsInt());
                    spawnYaw = point.has("yaw") ? point.get("yaw").getAsFloat() : 180.0F;
                } else {
                    spawn = new BlockPos(0, LimboArchitecture.PLATFORM_Y + 1, 60);
                    spawnYaw = 180.0F;
                }
                for (var element : root.getAsJsonArray("structures")) {
                    JsonObject o = element.getAsJsonObject();
                    String name = o.get("file").getAsString();
                    StructureTemplate template = new StructureTemplate();
                    CompoundTag tag = NbtIo.readCompressed(folder().resolve(name).toFile());
                    template.load(server.registryAccess().lookupOrThrow(Registries.BLOCK), tag);
                    BlockPos offset = new BlockPos(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt());
                    Rotation rotation = Rotation.values()[Math.floorMod(o.has("rotation") ? o.get("rotation").getAsInt() / 90 : 0, 4)];
                    loaded.add(new Placement(name, template, offset, rotation));
                }
            } catch (IOException | RuntimeException e) {
                Rangi.LOGGER.error("Could not load the Limbo layout {}", layout, e);
            }
        }
        placements = List.copyOf(loaded);
        Rangi.LOGGER.info("Limbo: {} ready-made structure(s) in the layout", count());
    }

    /**
     * Stamps the part of every placement that falls inside this chunk (called from the
     * generator's decoration step, so neighbouring chunks are writable and block entities work).
     */
    public static void stamp(WorldGenLevel level, ChunkAccess chunk, List<long[]> origins) {
        LimboTileLibrary.stamp(level, chunk, origins);
        List<Placement> list = placements;
        if (list.isEmpty()) {
            return;
        }
        var cp = chunk.getPos();
        BoundingBox chunkBox = new BoundingBox(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
                cp.getMaxBlockX(), level.getMaxBuildHeight() - 1, cp.getMaxBlockZ());
        for (long[] origin : origins) {
            for (Placement p : list) {
                BoundingBox box = p.box(origin[0], origin[1]);
                if (!box.intersects(chunkBox)) {
                    continue;
                }
                BlockPos at = new BlockPos((int) origin[0] + p.offset().getX(), p.offset().getY(), (int) origin[1] + p.offset().getZ());
                StructurePlaceSettings settings = new StructurePlaceSettings()
                        .setRotation(p.rotation())
                        .setBoundingBox(chunkBox)
                        .setIgnoreEntities(false)
                        .setKnownShape(true);
                p.template().placeInWorld(level, at, at, settings, RandomSource.create(0), 2);
            }
        }
    }

    /**
     * Saves [from, to] of a level as a structure and adds it to the layout, at its position
     * relative to the current home origin (so replicas get it in the same place).
     */
    public static String export(MinecraftServer server, ServerLevel level, String name, BlockPos from, BlockPos to) throws IOException {
        BlockPos min = new BlockPos(Math.min(from.getX(), to.getX()), Math.min(from.getY(), to.getY()), Math.min(from.getZ(), to.getZ()));
        BlockPos max = new BlockPos(Math.max(from.getX(), to.getX()), Math.max(from.getY(), to.getY()), Math.max(from.getZ(), to.getZ()));
        Vec3i size = max.subtract(min).offset(1, 1, 1);
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, min, size, true, Blocks.STRUCTURE_VOID);
        Files.createDirectories(folder());
        String file = name.endsWith(".nbt") ? name : name + ".nbt";
        NbtIo.writeCompressed(template.save(new CompoundTag()), folder().resolve(file).toFile());

        long[] home = LimboData.get(server).home();
        Path layout = folder().resolve("layout.json");
        JsonObject root = Files.exists(layout) ? GSON.fromJson(Files.readString(layout), JsonObject.class) : new JsonObject();
        JsonArray list = root.has("structures") ? root.getAsJsonArray("structures") : new JsonArray();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).getAsJsonObject().get("file").getAsString().equals(file)) {
                list.remove(i); // re-export replaces the old entry
            }
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("file", file);
        entry.addProperty("x", min.getX() - home[0]);
        entry.addProperty("y", min.getY());
        entry.addProperty("z", min.getZ() - home[1]);
        entry.addProperty("rotation", 0);
        list.add(entry);
        root.add("structures", list);
        try (Writer writer = Files.newBufferedWriter(layout)) {
            GSON.toJson(root, writer);
        }
        load(server);
        return file + " (" + size.getX() + "x" + size.getY() + "x" + size.getZ() + ")";
    }
}
