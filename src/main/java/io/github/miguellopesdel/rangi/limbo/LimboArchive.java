package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Archive and Manifest: a whole region taken out of the world (blocks, what the containers
 * hold, the creatures and things standing in it) and kept in the Limbo; brought back later,
 * wherever its keeper aims, the last one kept first.
 *
 * <p>Kept as a structure file per region in the world's folder ({@code rangi/archive/<keeper>/}).
 * Blocks nothing can break (bedrock, portal frames) are left where they are and never copied.
 * The region leaves the world through direct section writes ({@link TerrainBatch}), so even a
 * large one goes in a tick.
 */
public final class LimboArchive {
    /** The largest region, per side and in all. */
    public static final int MAX_SIDE = 64, MAX_BLOCKS = 200_000;
    private static final Map<UUID, BlockPos> FIRST_CORNER = new HashMap<>();

    private LimboArchive() {
    }

    // ------------------------------------------------------------------ picking the region

    /** V in archive mode: the first corner, then the second (which takes the region). */
    public static void mark(ServerPlayer player) {
        BlockHitResult hit = Targeting.block(player, 64.0);
        if (hit == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockPos pos = hit.getBlockPos();
        BlockPos first = FIRST_CORNER.remove(player.getUUID());
        mark(player.serverLevel(), pos);
        if (first == null) {
            FIRST_CORNER.put(player.getUUID(), pos);
            player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_corner", pos.getX(), pos.getY(), pos.getZ())
                    .withStyle(ChatFormatting.DARK_PURPLE), true);
            return;
        }
        archive(player, first, pos);
    }

    /** R in archive mode: forget the first corner. */
    public static void cancel(ServerPlayer player) {
        if (FIRST_CORNER.remove(player.getUUID()) != null) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_cancel").withStyle(ChatFormatting.GRAY), true);
        }
    }

    private static void mark(ServerLevel level, BlockPos pos) {
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 30, 0.3, 0.5, 0.3, 0.05);
    }

    // ------------------------------------------------------------------ into the Limbo

    /** Takes the region between two corners out of the world and keeps it. Returns whether it did. */
    public static boolean archive(ServerPlayer player, BlockPos a, BlockPos b) {
        ServerLevel level = player.serverLevel();
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        Vec3i size = new Vec3i(max.getX() - min.getX() + 1, max.getY() - min.getY() + 1, max.getZ() - min.getZ() + 1);
        if (size.getX() > MAX_SIDE || size.getY() > MAX_SIDE || size.getZ() > MAX_SIDE
                || (long) size.getX() * size.getY() * size.getZ() > MAX_BLOCKS) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_too_big", MAX_SIDE).withStyle(ChatFormatting.RED), true);
            return false;
        }
        // what it may not touch, and what nothing can break (left behind, never copied)
        Set<Block> unbreakable = new LinkedHashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState s = level.getBlockState(p);
            if (s.isAir()) {
                continue;
            }
            if (s.getDestroySpeed(level, p) < 0) {
                unbreakable.add(s.getBlock());
            } else if (!LimboProtection.allowed(level, p, player) || !level.mayInteract(player, p)) {
                player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_protected").withStyle(ChatFormatting.RED), true);
                return false;
            }
        }
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, min, size, true, Blocks.STRUCTURE_VOID);
        CompoundTag kept = new CompoundTag();
        kept.put("template", template.save(new CompoundTag()));
        ListTag ignore = new ListTag();
        unbreakable.forEach(block -> ignore.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(block).toString())));
        kept.put("ignore", ignore);
        kept.putString("from", level.dimension().location() + " " + min.toShortString());
        try {
            Path folder = folder(player);
            Files.createDirectories(folder);
            NbtIo.writeCompressed(kept, folder.resolve(System.currentTimeMillis() + ".nbt").toFile());
        } catch (IOException e) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_failed").withStyle(ChatFormatting.RED), true);
            return false;
        }
        // the region leaves the world: its creatures and things with it, its blocks in one go
        for (Entity e : level.getEntities((Entity) null, new AABB(min, max.offset(1, 1, 1)), e -> !(e instanceof Player))) {
            e.discard();
        }
        int taken = 0;
        LimboProtection.push(player);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int y = max.getY(); y >= min.getY(); y--) {
                for (BlockPos p : BlockPos.betweenClosed(min.getX(), y, min.getZ(), max.getX(), y, max.getZ())) {
                    BlockState s = level.getBlockState(p);
                    if (s.isAir() || s.getDestroySpeed(level, p) < 0) {
                        continue;
                    }
                    BlockEntity be = level.getBlockEntity(p);
                    if (be != null) {
                        Clearable.tryClear(be); // its contents went with the copy: nothing spills
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
                        taken++;
                    } else if (batch.remove(p.immutable(), s)) {
                        taken++;
                    }
                }
            }
        } finally {
            LimboProtection.pop();
        }
        level.playSound(null, min.getX(), min.getY(), min.getZ(), SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), SoundSource.PLAYERS, 1.5F, 0.4F);
        player.displayClientMessage(Component.translatable("rangi.message.limbo_archived", taken, count(player)).withStyle(ChatFormatting.DARK_PURPLE), true);
        return true;
    }

    // ------------------------------------------------------------------ back into the world

    /** V in manifest mode: the last region kept comes back, its corner where you aim. */
    public static void manifest(ServerPlayer player) {
        BlockHitResult hit = Targeting.block(player, 64.0);
        if (hit == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockPos at = hit.getBlockPos().relative(hit.getDirection());
        if (!manifest(player, at)) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_archive_empty").withStyle(ChatFormatting.GRAY), true);
        }
    }

    /** Brings the last region kept back with its lowest corner at {@code at}. Returns whether there was one. */
    public static boolean manifest(ServerPlayer player, BlockPos at) {
        Path file = latest(player);
        if (file == null) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        CompoundTag kept;
        try {
            kept = NbtIo.readCompressed(file.toFile());
        } catch (IOException e) {
            return false;
        }
        StructureTemplate template = new StructureTemplate();
        template.load(level.holderLookup(Registries.BLOCK), kept.getCompound("template"));
        List<Block> ignore = new ArrayList<>(List.of(Blocks.AIR, Blocks.STRUCTURE_VOID)); // pasted onto the place, not carving it
        for (Tag t : kept.getList("ignore", Tag.TAG_STRING)) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse(t.getAsString()));
            if (block != Blocks.AIR) {
                ignore.add(block);
            }
        }
        StructurePlaceSettings settings = new StructurePlaceSettings().addProcessor(new BlockIgnoreProcessor(ignore));
        LimboProtection.push(player);
        try {
            template.placeInWorld(level, at, at, settings, level.random, 2);
        } finally {
            LimboProtection.pop();
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // it was brought back; a stale copy only means it can be brought back again
        }
        level.playSound(null, at.getX(), at.getY(), at.getZ(), SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.8F, 0.8F);
        mark(level, at);
        player.displayClientMessage(Component.translatable("rangi.message.limbo_manifested", count(player)).withStyle(ChatFormatting.DARK_PURPLE), true);
        return true;
    }

    // ------------------------------------------------------------------ the keeper's shelf

    static Path folder(ServerPlayer player) {
        return player.server.getWorldPath(LevelResource.ROOT).resolve("rangi").resolve("archive").resolve(player.getUUID().toString());
    }

    /** How many regions this player keeps in the Limbo. */
    public static int count(ServerPlayer player) {
        Path folder = folder(player);
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return (int) files.filter(p -> p.toString().endsWith(".nbt")).count();
        } catch (IOException e) {
            return 0;
        }
    }

    private static Path latest(ServerPlayer player) {
        Path folder = folder(player);
        if (!Files.isDirectory(folder)) {
            return null;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(p -> p.toString().endsWith(".nbt")).max(Path::compareTo).orElse(null);
        } catch (IOException e) {
            return null;
        }
    }
}
