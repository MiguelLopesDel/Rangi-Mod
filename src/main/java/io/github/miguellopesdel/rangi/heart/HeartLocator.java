package io.github.miguellopesdel.rangi.heart;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Brings unloaded bearers in so transferred damage lands right away instead of waiting
 * for someone to walk by: a short-lived chunk ticket loads the bearer, and the pending loop
 * in {@link HeartEvents} delivers the damage once the entity is in the world.
 */
public final class HeartLocator {
    /** Radius 2 makes the centre chunk entity-ticking, so a killed bearer also finishes dying. */
    private static final int RADIUS = 2;
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("rangi_heart", Comparator.comparingLong(ChunkPos::toLong), 100);
    /**
     * When each dimension's saved entities were last searched for bonds with no position (server ticks), and
     * which are being searched now. A bond can lose its position after a search (its bearer not where it was
     * kept): searched again, but not more than once in this long, the files being read whole.
     */
    private static final Map<ResourceKey<Level>, Integer> scanned = new HashMap<>();
    private static final Set<ResourceKey<Level>> scanning = new HashSet<>();
    private static final int RESCAN_TICKS = 20 * 60 * 5;
    private static MinecraftServer scannedServer;
    /** Summon calls per bearer since it was last found; reset by {@link #remember}. */
    private static final Map<UUID, Integer> attempts = new HashMap<>();
    private static final int MAX_TRIES = 15;

    private HeartLocator() {
    }

    /** Asks for the bearer's chunk to be loaded; false while its position is still unknown. */
    public static boolean summon(MinecraftServer server, HeartBond bond) {
        if (bond.player) {
            return false; // offline players are only reached when they log in again
        }
        ServerLevel level = server.getLevel(bond.dimension);
        if (level == null) {
            return false;
        }
        if (bond.chunk == HeartBond.UNKNOWN) {
            locate(server, bond.dimension);
            return false;
        }
        // Loading takes a few seconds; if the bearer still is not there after that, it moved or
        // its save lost it: forget the position and let the damage wait as before.
        int tries = attempts.merge(bond.bearer, 1, Integer::sum);
        if (tries > MAX_TRIES) {
            attempts.remove(bond.bearer);
            bond.chunk = HeartBond.UNKNOWN;
            HeartRegistry.get(server).setDirty();
            return false;
        }
        ChunkPos pos = new ChunkPos(bond.chunk);
        level.getChunkSource().addRegionTicket(TICKET, pos, RADIUS, pos);
        return true;
    }

    /** One background pass over a dimension's saved entities, for bonds made before positions were kept. */
    private static void locate(MinecraftServer server, ResourceKey<Level> dimension) {
        if (scannedServer != server) {
            scannedServer = server;
            scanned.clear();
            scanning.clear();
        }
        Integer last = scanned.get(dimension);
        if (scanning.contains(dimension) || last != null && server.getTickCount() - last < RESCAN_TICKS) {
            return;
        }
        scanned.put(dimension, server.getTickCount());
        HeartRegistry registry = HeartRegistry.get(server);
        Set<UUID> wanted = new HashSet<>();
        for (HeartBond bond : registry.all()) {
            if (!bond.player && bond.chunk == HeartBond.UNKNOWN && bond.dimension.equals(dimension)) {
                wanted.add(bond.bearer);
            }
        }
        if (wanted.isEmpty()) {
            return;
        }
        scanning.add(dimension);
        Path folder = DimensionType.getStorageFolder(dimension, server.getWorldPath(LevelResource.ROOT)).resolve("entities");
        // (a search that fails lets the next one through)
        CompletableFuture.supplyAsync(() -> scan(folder, wanted), Util.ioPool())
                .whenComplete((found, failed) -> { if (failed != null) server.execute(() -> scanning.remove(dimension)); })
                .thenAccept(found -> server.execute(() -> {
            if (scannedServer != server) {
                return;
            }
            scanning.remove(dimension);
            for (HeartBond bond : HeartRegistry.get(server).all()) {
                Long chunk = found.get(bond.bearer);
                if (chunk != null && bond.chunk == HeartBond.UNKNOWN && bond.dimension.equals(dimension)) {
                    bond.chunk = chunk;
                }
            }
            HeartRegistry.get(server).setDirty();
            Rangi.LOGGER.info("Heart: located {} of {} unloaded bearer(s) in {}", found.size(), wanted.size(), dimension.location());
        }));
    }

    private static Map<UUID, Long> scan(Path folder, Set<UUID> wanted) {
        Map<UUID, Long> found = new HashMap<>();
        if (!Files.isDirectory(folder)) {
            return found;
        }
        try (var paths = Files.list(folder)) {
            for (Path path : paths.filter(p -> p.getFileName().toString().endsWith(".mca")).toList()) {
                // Read-only: RegionFile's constructor would open the live save for writing.
                try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
                    if (file.length() < 8192) {
                        continue;
                    }
                    byte[] header = new byte[4096];
                    file.readFully(header);
                    for (int i = 0; i < 1024 && found.size() < wanted.size(); i++) {
                        int off = ((header[i * 4] & 255) << 16) | ((header[i * 4 + 1] & 255) << 8) | (header[i * 4 + 2] & 255);
                        if (off < 2) {
                            continue;
                        }
                        long position = off * 4096L;
                        if (position + 5 > file.length()) {
                            continue;
                        }
                        file.seek(position);
                        int length = file.readInt();
                        int compression = file.readUnsignedByte();
                        if (length < 1 || length > 16 * 1024 * 1024 || position + 4 + length > file.length()) {
                            continue;
                        }
                        byte[] raw = new byte[length - 1];
                        file.readFully(raw);
                        InputStream input = new ByteArrayInputStream(raw);
                        if (compression == 2) {
                            input = new InflaterInputStream(input);
                        } else if (compression == 1) {
                            input = new GZIPInputStream(input);
                        } else if (compression != 3) {
                            continue;
                        }
                        try (DataInputStream in = new DataInputStream(input)) {
                            CompoundTag chunk = NbtIo.read(in);
                            if (chunk != null) {
                                for (Tag entity : chunk.getList("Entities", Tag.TAG_COMPOUND)) {
                                    read((CompoundTag) entity, wanted, found);
                                }
                            }
                        } catch (IOException | RuntimeException ignored) {
                            // A live save can rewrite this chunk mid-read; the bearer is found when it loads.
                        }
                    }
                }
            }
        } catch (IOException e) {
            Rangi.LOGGER.warn("Heart: could not finish scanning {}", folder, e);
        }
        return found;
    }

    private static void read(CompoundTag entity, Set<UUID> wanted, Map<UUID, Long> found) {
        if (entity.hasUUID("UUID") && wanted.contains(entity.getUUID("UUID"))) {
            ListTag pos = entity.getList("Pos", Tag.TAG_DOUBLE);
            if (pos.size() == 3) {
                found.put(entity.getUUID("UUID"), ChunkPos.asLong((int) Math.floor(pos.getDouble(0)) >> 4, (int) Math.floor(pos.getDouble(2)) >> 4));
            }
        }
        for (Tag passenger : entity.getList("Passengers", Tag.TAG_COMPOUND)) {
            read((CompoundTag) passenger, wanted, found);
        }
    }

    /** Remembers where a bearer is, so it can be summoned after its chunk unloads. */
    public static void remember(HeartRegistry registry, HeartBond bond, net.minecraft.world.entity.Entity entity) {
        attempts.remove(bond.bearer);
        long chunk = entity.chunkPosition().toLong();
        if (bond.chunk != chunk || !bond.dimension.equals(entity.level().dimension())) {
            bond.chunk = chunk;
            bond.dimension = entity.level().dimension();
            registry.setDirty();
        }
    }
}
