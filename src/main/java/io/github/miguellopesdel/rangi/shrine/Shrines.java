package io.github.miguellopesdel.rangi.shrine;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModShrine;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Optional;

/**
 * Where the shrines are, which hearts were already taken, and what taking one grants.
 *
 * <p>Shrines use a random-spread placement and every overworld biome, so the shrine of each
 * spread cell sits exactly in the chunk the placement picks for it: its place follows from the
 * seed alone, with no chunk generated or loaded to find it.
 */
public final class Shrines {
    /** The abilities a Black Heart holds: one package. */
    public static final RangiAbility[] PACKAGE = {RangiAbility.LAUNCH, RangiAbility.HEART};
    private static final int SEARCH_CELLS = 6;

    private Shrines() {
    }

    public static boolean holdsPackage(ServerPlayer player) {
        for (RangiAbility a : PACKAGE) {
            if (!RangiPowers.can(player, a)) {
                return false;
            }
        }
        return true;
    }

    /** The nearest shrine whose heart is still there (horizontal position, y = 0), if any near. */
    public static Optional<BlockPos> nearest(ServerLevel level, BlockPos from) {
        if (level.dimension() != Level.OVERWORLD) {
            return Optional.empty();
        }
        var set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(ModShrine.SHRINE_SET);
        if (set == null || !(set.placement() instanceof RandomSpreadStructurePlacement spread)) {
            return Optional.empty();
        }
        long seed = level.getChunkSource().getGeneratorState().getLevelSeed();
        int spacing = spread.spacing();
        ChunkPos at = new ChunkPos(from);
        int cellX = Math.floorDiv(at.x, spacing), cellZ = Math.floorDiv(at.z, spacing);
        Taken taken = Taken.get(level);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int ring = 0; ring <= SEARCH_CELLS; ring++) {
            for (int i = -ring; i <= ring; i++) {
                for (int j = -ring; j <= ring; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != ring) {
                        continue;
                    }
                    ChunkPos chunk = spread.getPotentialStructureChunk(seed, (cellX + i) * spacing, (cellZ + j) * spacing);
                    if (taken.has(chunk) || !standsThere(level, set, chunk)) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(chunk.getMiddleBlockX(), 0, chunk.getMiddleBlockZ());
                    double d = pos.distSqr(new BlockPos(from.getX(), 0, from.getZ()));
                    if (d < bestDist) {
                        bestDist = d;
                        best = pos;
                    }
                }
            }
            // anything in a farther ring is at least (ring) cells away
            if (best != null && Math.sqrt(bestDist) <= ring * spacing * 16.0) {
                break;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Whether the shrine of a cell is really there: the placement picks a chunk in every cell, but the shrine is
     * only built if the land at its middle is one it may stand in (a biome another mod adds and leaves out of
     * the overworld's own list, say). Asked of the generator, without making the chunk.
     */
    private static boolean standsThere(ServerLevel level, net.minecraft.world.level.levelgen.structure.StructureSet set, ChunkPos chunk) {
        var generator = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        int x = chunk.getMiddleBlockX(), z = chunk.getMiddleBlockZ();
        int y = generator.getFirstOccupiedHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, random);
        var biome = generator.getBiomeSource().getNoiseBiome(net.minecraft.core.QuartPos.fromBlock(x), net.minecraft.core.QuartPos.fromBlock(y),
                net.minecraft.core.QuartPos.fromBlock(z), random.sampler());
        for (var entry : set.structures())
            if (entry.structure().value().biomes().contains(biome)) return true;
        return false;
    }

    /** The heart was taken: whoever reaches it receives Launch and Heart. */
    public static void take(ServerLevel level, BlockPos heart, ServerPlayer player) {
        if (holdsPackage(player)) {
            player.displayClientMessage(Component.translatable("rangi.message.black_heart_held").withStyle(ChatFormatting.DARK_PURPLE), true);
            return;
        }
        RangiPowers.grant(player, PACKAGE);
        if (!RangiPowers.full(player)) {
            RangiPowers.select(player, RangiAbility.LAUNCH);
        }
        io.github.miguellopesdel.rangi.heart.Hearts.sendState(player);
        Taken.get(level).add(new ChunkPos(heart));
        level.setBlock(heart, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        level.playSound(null, heart, SoundEvents.WARDEN_HEARTBEAT, SoundSource.BLOCKS, 2.0F, 0.6F);
        level.playSound(null, heart, SoundEvents.WITHER_SPAWN, SoundSource.BLOCKS, 0.6F, 1.6F);
        level.sendParticles(ParticleTypes.SCULK_SOUL, heart.getX() + 0.5, heart.getY() + 0.5, heart.getZ() + 0.5, 60, 0.6, 0.6, 0.6, 0.08);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 1.0, player.getZ(), 80, 0.4, 0.8, 0.4, 0.2);
        player.displayClientMessage(Component.translatable("rangi.message.black_heart_taken").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD), false);
    }

    /** Shrines whose heart is gone (per overworld save). */
    public static final class Taken extends SavedData {
        private final LongSet chunks = new LongOpenHashSet();

        static Taken get(ServerLevel level) {
            ServerLevel overworld = level.getServer().overworld();
            return overworld.getDataStorage().computeIfAbsent(Taken::load, Taken::new, "rangi_shrines");
        }

        private static Taken load(CompoundTag tag) {
            Taken t = new Taken();
            for (long l : tag.getLongArray("taken")) {
                t.chunks.add(l);
            }
            return t;
        }

        boolean has(ChunkPos chunk) {
            return chunks.contains(chunk.toLong());
        }

        void add(ChunkPos chunk) {
            if (chunks.add(chunk.toLong())) {
                setDirty();
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("taken", chunks.toLongArray());
            return tag;
        }
    }
}
