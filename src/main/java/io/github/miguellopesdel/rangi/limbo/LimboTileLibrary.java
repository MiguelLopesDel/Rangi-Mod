package io.github.miguellopesdel.rangi.limbo;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Loads giant local builds by horizontal tile, keeping only a bounded working set in memory. */
public final class LimboTileLibrary {
    private static final int CACHE_SIZE = 48;
    private static volatile Library current;

    private record Tile(Path file, BlockPos offset, int width, int height, int depth) {
        BoundingBox box(int ox, int oz) {
            BlockPos at = offset.offset(ox, 0, oz);
            return BoundingBox.fromCorners(at, at.offset(width - 1, height - 1, depth - 1));
        }
    }

    private static final class Library {
        final Map<Long, List<Tile>> cells = new HashMap<>();
        final Map<Path, StructureTemplate> cache = new LinkedHashMap<>(16, 0.75f, true);
        final HolderGetter<Block> blocks;
        final BoundingBox bounds;
        final int count;

        Library(JsonObject root, Path folder, MinecraftServer server) throws IOException {
            blocks = server.registryAccess().lookupOrThrow(Registries.BLOCK);
            count = root.has("structureCount") ? root.get("structureCount").getAsInt() : 1;
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            Path base = folder.toAbsolutePath().normalize();
            for (var element : root.getAsJsonArray("entries")) {
                JsonObject item = element.getAsJsonObject();
                Path file = base.resolve(item.get("file").getAsString()).normalize();
                if (!file.startsWith(base) || !Files.isRegularFile(file)) {
                    throw new IOException("Missing or invalid structure tile: " + file);
                }
                var size = item.getAsJsonArray("size");
                int width = size.get(0).getAsInt(), height = size.get(1).getAsInt(), depth = size.get(2).getAsInt();
                if (width < 1 || width > 32 || depth < 1 || depth > 32 || height < 1 || height > 768) {
                    throw new IOException("Invalid structure tile dimensions: " + file);
                }
                BlockPos at = new BlockPos(item.get("x").getAsInt(), item.get("y").getAsInt(), item.get("z").getAsInt());
                Tile tile = new Tile(file, at, width, height, depth);
                minX = Math.min(minX, at.getX()); minZ = Math.min(minZ, at.getZ());
                maxX = Math.max(maxX, at.getX() + width - 1); maxZ = Math.max(maxZ, at.getZ() + depth - 1);
                for (int x = Math.floorDiv(at.getX(), 16); x <= Math.floorDiv(at.getX() + width - 1, 16); x++) {
                    for (int z = Math.floorDiv(at.getZ(), 16); z <= Math.floorDiv(at.getZ() + depth - 1, 16); z++) {
                        cells.computeIfAbsent(key(x, z), unused -> new ArrayList<>()).add(tile);
                    }
                }
            }
            if (cells.isEmpty()) throw new IOException("The giant build contains no tiles");
            bounds = new BoundingBox(minX, -256, minZ, maxX, 511, maxZ);
        }

        synchronized StructureTemplate template(Tile tile) throws IOException {
            StructureTemplate template = cache.get(tile.file());
            if (template == null) {
                template = new StructureTemplate();
                template.load(blocks, NbtIo.readCompressed(tile.file().toFile()));
                cache.put(tile.file(), template);
                while (cache.size() > CACHE_SIZE) cache.remove(cache.keySet().iterator().next());
            }
            return template;
        }
    }

    private LimboTileLibrary() { }

    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    public static void configure(JsonObject root, Path folder, MinecraftServer server) throws IOException {
        current = root.has("tiles") ? new Library(root.getAsJsonObject("tiles"), folder, server) : null;
    }

    public static int count() { Library library = current; return library == null ? 0 : library.count; }

    public static BoundingBox bounds() { Library library = current; return library == null ? null : library.bounds; }

    public static boolean covers(long x, long z) {
        Library library = current;
        return library != null && x >= library.bounds.minX() - 16L && x <= library.bounds.maxX() + 16L
                && z >= library.bounds.minZ() - 16L && z <= library.bounds.maxZ() + 16L;
    }

    public static void stamp(WorldGenLevel level, ChunkAccess chunk, List<long[]> origins) {
        Library library = current;
        if (library == null) return;
        var cp = chunk.getPos();
        BoundingBox clip = new BoundingBox(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
                cp.getMaxBlockX(), level.getMaxBuildHeight() - 1, cp.getMaxBlockZ());
        for (long[] origin : origins) {
            long minX = (long) cp.getMinBlockX() - origin[0], minZ = (long) cp.getMinBlockZ() - origin[1];
            if (minX > library.bounds.maxX() || minX + 15 < library.bounds.minX()
                    || minZ > library.bounds.maxZ() || minZ + 15 < library.bounds.minZ()) continue;
            var candidates = new LinkedHashSet<Tile>();
            for (int x = Math.floorDiv((int) minX, 16); x <= Math.floorDiv((int) minX + 15, 16); x++) {
                for (int z = Math.floorDiv((int) minZ, 16); z <= Math.floorDiv((int) minZ + 15, 16); z++) {
                    candidates.addAll(library.cells.getOrDefault(key(x, z), List.of()));
                }
            }
            for (Tile tile : candidates) {
                if (!tile.box((int) origin[0], (int) origin[1]).intersects(clip)) continue;
                BlockPos at = tile.offset().offset((int) origin[0], 0, (int) origin[1]);
                try {
                    library.template(tile).placeInWorld(level, at, at, new StructurePlaceSettings()
                            .setBoundingBox(clip).setKnownShape(true).setIgnoreEntities(true), RandomSource.create(0), 2);
                } catch (IOException e) {
                    throw new IllegalStateException("Could not read structure tile " + tile.file(), e);
                }
            }
        }
    }
}
