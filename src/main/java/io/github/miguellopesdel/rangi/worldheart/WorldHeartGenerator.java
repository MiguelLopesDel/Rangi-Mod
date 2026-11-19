package io.github.miguellopesdel.rangi.worldheart;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.miguellopesdel.rangi.registry.ModWorldHeart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class WorldHeartGenerator extends ChunkGenerator {
    public static final Codec<WorldHeartGenerator> CODEC = RecordCodecBuilder.create(instance -> instance
            .group(Biome.CODEC.fieldOf("biome").forGetter(generator -> generator.biome))
            .apply(instance, WorldHeartGenerator::new));

    private static final int SPACING = 112;
    private static final int HALF_WIDTH = 6;
    private static final int FLOOR = 80;
    private static final int UNDERLIGHT_DEPTH = 5;
    private static final int COLUMN_BASE = FLOOR - UNDERLIGHT_DEPTH;
    private static final int ATRIUM_RADIUS = 18;
    private static final int MAX_ROOF = 103;
    private final Holder<Biome> biome;

    public WorldHeartGenerator(Holder<Biome> biome) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
    }

    private static int offset(int coordinate) {
        return Math.abs(local(coordinate));
    }

    private static int local(int coordinate) {
        return Math.floorMod(coordinate + SPACING / 2, SPACING) - SPACING / 2;
    }

    static BlockPos atriumCenter(BlockPos pos) {
        return new BlockPos(pos.getX() - local(pos.getX()), FLOOR + 1, pos.getZ() - local(pos.getZ()));
    }

    private static boolean corridor(int x, int z) {
        int dx = offset(x);
        int dz = offset(z);
        return dx <= HALF_WIDTH || dz <= HALF_WIDTH || atrium(dx, dz);
    }

    private static boolean atrium(int dx, int dz) {
        return Math.max(dx, dz) <= ATRIUM_RADIUS && dx + dz <= 29;
    }

    private static BlockState[] corridorColumn(int x, int z) {
        BlockState[] states = new BlockState[MAX_ROOF - FLOOR + 1];
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        if (!corridor(x, z)) {
            BlockState[] empty = new BlockState[MAX_ROOF - COLUMN_BASE + 1];
            Arrays.fill(empty, Blocks.AIR.defaultBlockState());
            return empty;
        }

        boolean edge = !corridor(x - 1, z) || !corridor(x + 1, z)
                || !corridor(x, z - 1) || !corridor(x, z + 1);
        int dx = offset(x);
        int dz = offset(z);
        boolean hall = atrium(dx, dz);
        int across = Math.min(dx, dz);
        int along = Math.max(dx, dz);
        boolean rib = !hall && (along - ATRIUM_RADIUS) % 12 == 0;
        BlockState solidLight = ModWorldHeart.SOLID_LIGHT.get().defaultBlockState();
        BlockState frame = Blocks.SMOOTH_QUARTZ.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        int ceiling = hall ? MAX_ROOF - FLOOR - along / 3 : 9 + (HALF_WIDTH - across) / 2;

        if (hall) {
            int radius = dx * dx + dz * dz;
            boolean halo = (radius >= 135 && radius <= 155) || (radius >= 45 && radius <= 54);
            states[0] = halo || radius <= 2 ? light : solidLight;
            if (radius > 10) states[ceiling] = halo ? light : solidLight;
            if (edge) Arrays.fill(states, 1, 4, solidLight);
            if (across == 10 && along == 16) Arrays.fill(states, 1, ceiling, solidLight);
        } else {
            states[0] = (across == 0 && along % 4 < 2) || (edge && rib) ? light : solidLight;
            states[ceiling] = rib ? frame : solidLight;
            if (edge) Arrays.fill(states, 1, ceiling, rib ? frame : solidLight);
        }
        if (hall) {
            furnishAtrium(states, local(x), local(z), solidLight, frame, light);
        } else {
            furnishPassage(states, across, along, solidLight, frame, light);
        }
        BlockState[] extended = new BlockState[states.length + UNDERLIGHT_DEPTH];
        Arrays.fill(extended, 0, UNDERLIGHT_DEPTH, Blocks.AIR.defaultBlockState());
        System.arraycopy(states, 0, extended, UNDERLIGHT_DEPTH, states.length);
        if (!hall && along >= 35 && along <= 41 && across <= 2) {
            if (along == 38 || across == 2) extended[0] = light;
            if (along == 38 && across == 2) Arrays.fill(extended, 1, UNDERLIGHT_DEPTH, solidLight);
        }
        return extended;
    }

    private static void furnishAtrium(BlockState[] column, int x, int z,
                                      BlockState veil, BlockState quartz, BlockState light) {
        int distance = Math.max(Math.abs(x), Math.abs(z));

        // Suspended prism and orbital ribbons.
        int diamond = Math.abs(x) + Math.abs(z);
        if (diamond <= 3) {
            int reach = 3 - diamond;
            for (int y = 12 - reach; y <= 12 + reach; y++) column[y] = y == 12 ? light : veil;
        }
        int radius = x * x + z * z;
        if (radius >= 77 && radius <= 92) column[10 + Math.floorDiv(x, 3)] = veil;
        if (radius >= 113 && radius <= 131) column[13 + Math.floorDiv(z, 3)] = light;

        // Reflecting basin.
        int basin = Math.max(Math.abs(x + 10), Math.abs(z + 10));
        if (basin <= 4) {
            column[1] = basin == 4 ? quartz : Blocks.WATER.defaultBlockState();
            if (basin == 0) column[0] = light;
        }

        // White garden, with low foliage and rooted flowers.
        int gardenX = x - 10;
        int gardenZ = z + 10;
        if (Math.abs(gardenX) <= 4 && Math.abs(gardenZ) <= 4) {
            if (Math.abs(gardenX) == 4 || Math.abs(gardenZ) == 4) {
                column[1] = quartz;
            } else if ((gardenX + gardenZ) % 2 == 0) {
                column[1] = Blocks.DIRT.defaultBlockState();
                column[2] = Blocks.AZURE_BLUET.defaultBlockState();
            } else {
                column[1] = Blocks.MOSS_CARPET.defaultBlockState();
            }
        }

        // Bell court with four playable bells around the resonance floor.
        int bellX = Math.abs(x + 10);
        int bellZ = Math.abs(z - 10);
        if (bellX <= 3 && bellZ <= 3) {
            column[0] = bellX == 0 || bellZ == 0 ? light : quartz;
            if (bellX + bellZ == 3 && (bellX == 0 || bellZ == 0)) {
                column[1] = quartz;
                column[2] = Blocks.BELL.defaultBlockState();
            }
        }

        // Mineral grotto and its hollow crystal spires.
        int crystalX = Math.abs(x - 10);
        int crystalZ = Math.abs(z - 10);
        if (crystalX + crystalZ <= 5) {
            column[0] = Blocks.CALCITE.defaultBlockState();
            if ((crystalX + crystalZ) % 3 == 0) {
                int height = 2 + Math.floorMod(x * 3 + z, 5);
                Arrays.fill(column, 1, height, veil);
                column[height] = Blocks.END_ROD.defaultBlockState();
            }
        }

        // Hanging lantern grove beyond the four axial paths.
        if (Math.min(Math.abs(x), Math.abs(z)) >= 7 && distance <= 15 && x % 5 == 0 && z % 5 == 0
                && (x < 0) != (z < 0)) {
            int top = MAX_ROOF - FLOOR - distance / 3;
            int end = top - 3 - Math.floorMod(x + z, 4);
            Arrays.fill(column, end + 1, top, Blocks.CHAIN.defaultBlockState());
            column[end] = Blocks.END_ROD.defaultBlockState();
        }

        // Compass rose and the four wayfinding pylons.
        if (Math.min(Math.abs(x), Math.abs(z)) <= 2 && distance >= 4 && distance <= 7
                && Math.min(Math.abs(x), Math.abs(z)) <= 7 - distance) column[0] = quartz;
        if (Math.min(Math.abs(x), Math.abs(z)) == 6 && distance == 15) {
            Arrays.fill(column, 1, 6, veil);
            column[6] = light;
        }
    }

    private static void furnishPassage(BlockState[] column, int across, int along,
                                       BlockState veil, BlockState quartz, BlockState light) {
        // The paired lookout shelves let visitors stop away from the central path.
        if (along >= 22 && along <= 29 && across >= 4 && across <= 5) {
            column[1] = quartz;
            if (along == 22 || along == 29) column[2] = veil;
        }
        // Three beacons mark each threshold.
        if (along == 31 && across >= 4) {
            column[1] = quartz;
            if (across == 5) column[2] = Blocks.END_ROD.defaultBlockState();
        }
        // A floor window exposes a suspended light array beneath the bridge.
        if (along >= 35 && along <= 41 && across <= 2) {
            column[0] = veil;
            column[1] = Blocks.AIR.defaultBlockState();
        }
        // Pearl insets, a playable note gallery, and open-sided vista bays.
        if (along == 44 && across >= 2 && across <= 4) column[8] = light;
        if (along >= 46 && along <= 50 && across == 5 && along % 2 == 0) {
            column[0] = quartz;
            column[1] = Blocks.NOTE_BLOCK.defaultBlockState();
        }
        if (along >= 52 && across == HALF_WIDTH) Arrays.fill(column, 3, 8, Blocks.AIR.defaultBlockState());
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structureManager, ChunkAccess chunk) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = chunk.getPos().getMinBlockX(); x <= chunk.getPos().getMaxBlockX(); x++) {
            for (int z = chunk.getPos().getMinBlockZ(); z <= chunk.getPos().getMaxBlockZ(); z++) {
                if (!corridor(x, z)) continue;
                BlockState[] states = corridorColumn(x, z);
                for (int i = 0; i < states.length; i++) {
                    int y = COLUMN_BASE + i;
                    if (!states[i].isAir() && !chunk.isOutsideBuildHeight(y)) {
                        chunk.setBlockState(pos.set(x, y, z), states[i], false);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        BlockState[] states = corridorColumn(x, z);
        for (int i = states.length - 1; i >= 0; i--) {
            int y = COLUMN_BASE + i;
            if (!level.isOutsideBuildHeight(y) && type.isOpaque().test(states[i])) return y + 1;
        }
        return level.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        BlockState[] states = new BlockState[level.getHeight()];
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        BlockState[] corridor = corridorColumn(x, z);
        for (int i = 0; i < corridor.length; i++) {
            int y = COLUMN_BASE + i;
            if (!level.isOutsideBuildHeight(y)) states[y - level.getMinBuildHeight()] = corridor[i];
        }
        return new NoiseColumn(level.getMinBuildHeight(), states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        info.add("World Heart");
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getGenDepth() {
        return 256;
    }

    @Override
    public int getSeaLevel() {
        return -64;
    }

    @Override
    public int getMinY() {
        return -64;
    }
}
