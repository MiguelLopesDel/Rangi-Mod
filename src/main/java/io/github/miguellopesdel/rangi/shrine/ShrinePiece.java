package io.github.miguellopesdel.rangi.shrine;

import io.github.miguellopesdel.rangi.registry.ModShrine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * The shrine, built block by block: a round plaza of blackstone (cracked, overgrown with sculk,
 * crumbling at the rim) on a foundation that reaches down to the ground, six obsidian pillars
 * (some broken) crowned with soul fire, and a stepped altar with the Black Heart on top.
 *
 * <p>Every random choice is a hash of the block position, so each chunk builds its share of the
 * shrine the same way whatever order chunks generate in.
 */
public final class ShrinePiece extends StructurePiece {
    public static final int RADIUS = 11;
    private static final int DEPTH = 28, HEIGHT = 14;
    private final BlockPos centre;

    public ShrinePiece(BlockPos centre) {
        super(ModShrine.SHRINE_PIECE.get(), 0, box(centre));
        this.centre = centre;
    }

    public ShrinePiece(CompoundTag tag) {
        super(ModShrine.SHRINE_PIECE.get(), tag);
        this.centre = NbtUtils.readBlockPos(tag.getCompound("centre"));
    }

    private static BoundingBox box(BlockPos c) {
        return new BoundingBox(c.getX() - RADIUS - 1, c.getY() - DEPTH, c.getZ() - RADIUS - 1,
                c.getX() + RADIUS + 1, c.getY() + HEIGHT, c.getZ() + RADIUS + 1);
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.put("centre", NbtUtils.writeBlockPos(centre));
    }

    /** Where the heart sits, for a shrine generated at this centre (the first free block). */
    public static BlockPos heartOf(BlockPos centre) {
        return centre.above(2);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator, RandomSource random,
                            BoundingBox chunkBox, ChunkPos chunkPos, BlockPos pivot) {
        // the heightmap gives the first free block: the plaza replaces the ground's top layer
        BlockPos c = centre.below();
        int cx = c.getX(), y0 = c.getY(), cz = c.getZ();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r > RADIUS + 0.5) {
                    continue;
                }
                int x = cx + dx, z = cz + dz;
                if (!chunkBox.isInside(x, y0, z)) {
                    continue;
                }
                boolean rim = r > RADIUS - 1.5;
                // the rim crumbles away in places
                if (rim && hash(x, y0, z) < 0.35) {
                    continue;
                }
                // clear the space above (trees, grass, snow) and lay the floor
                for (int y = y0 + 1; y <= y0 + HEIGHT; y++) {
                    set(level, p.set(x, y, z), Blocks.AIR.defaultBlockState(), chunkBox);
                }
                set(level, p.set(x, y0, z), floor(x, y0, z, r), chunkBox);
                // foundation down to solid ground (over water or a slope)
                for (int y = y0 - 1; y > y0 - DEPTH; y--) {
                    p.set(x, y, z);
                    BlockState below = level.getBlockState(p);
                    if (!below.canBeReplaced() && below.getFluidState().isEmpty()) {
                        break;
                    }
                    set(level, p, hash(x, y, z) < 0.25 ? Blocks.BLACKSTONE.defaultBlockState()
                            : Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), chunkBox);
                }
                // scattered remains on the floor
                double h = hash(x, y0 + 1, z);
                if (r > 4 && r < RADIUS - 1 && h < 0.035) {
                    set(level, p.set(x, y0 + 1, z), Blocks.SKELETON_SKULL.defaultBlockState()
                            .setValue(SkullBlock.ROTATION, (int) (hash(z, x, y0) * 16)), chunkBox);
                } else if (r > 3.5 && r < RADIUS - 1 && h < 0.09) {
                    set(level, p.set(x, y0 + 1, z), Blocks.SCULK_VEIN.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.MultifaceBlock.getFaceProperty(Direction.DOWN), true), chunkBox);
                }
            }
        }
        altar(level, chunkBox, cx, y0, cz);
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + Math.PI / 6;
            pillar(level, chunkBox, cx + (int) Math.round(Math.cos(a) * 8), y0, cz + (int) Math.round(Math.sin(a) * 8), i);
        }
        // soul lanterns on the four paths to the altar
        for (Direction d : Direction.Plane.HORIZONTAL) {
            set(level, p.set(cx + d.getStepX() * 5, y0 + 1, cz + d.getStepZ() * 5),
                    Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), chunkBox);
        }
    }

    private static BlockState floor(int x, int y, int z, double r) {
        double h = hash(x, y, z);
        if (r <= 3.5) {
            return h < 0.15 ? Blocks.CRYING_OBSIDIAN.defaultBlockState() : Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        }
        if (Math.abs(r - 6.5) < 0.6) {
            return Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(); // the inner ring
        }
        if (r > RADIUS - 1.5) {
            return h < 0.5 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        }
        if (h < 0.12) {
            return Blocks.SCULK.defaultBlockState();
        }
        if (h < 0.4) {
            return Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        }
        return Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    }

    /** Two steps up to the pedestal; the heart floats on top. */
    private static void altar(WorldGenLevel level, BoundingBox box, int cx, int y0, int cz) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean corner = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                set(level, p.set(cx + dx, y0 + 1, cz + dz), corner ? Blocks.CRYING_OBSIDIAN.defaultBlockState()
                        : Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), box);
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    set(level, p.set(cx + dx, y0 + 2, cz + dz), dx == 0 && dz == 0 ? Blocks.REINFORCED_DEEPSLATE.defaultBlockState()
                            : Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), box);
                }
            }
        }
        set(level, p.set(cx, y0 + 3, cz), ModShrine.BLACK_HEART.get().defaultBlockState(), box);
    }

    /** An obsidian pillar; some stand whole with soul fire on top, others are broken stumps. */
    private static void pillar(WorldGenLevel level, BoundingBox box, int x, int y0, int z, int index) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        boolean broken = hash(x, index, z) < 0.35;
        int height = broken ? 2 + (int) (hash(z, index, x) * 3) : 6 + (int) (hash(x, z, index) * 3);
        for (int y = 1; y <= height; y++) {
            BlockState s = (y % 3 == 0 || hash(x, y0 + y, z) < 0.2) ? Blocks.CRYING_OBSIDIAN.defaultBlockState() : Blocks.OBSIDIAN.defaultBlockState();
            set(level, p.set(x, y0 + y, z), s, box);
        }
        if (broken) {
            set(level, p.set(x, y0 + height + 1, z), Blocks.BLACKSTONE_SLAB.defaultBlockState(), box);
            return;
        }
        set(level, p.set(x, y0 + height + 1, z), Blocks.SOUL_SOIL.defaultBlockState(), box);
        set(level, p.set(x, y0 + height + 2, z), Blocks.SOUL_FIRE.defaultBlockState(), box);
    }

    private static void set(WorldGenLevel level, BlockPos pos, BlockState state, BoundingBox box) {
        if (box.isInside(pos)) {
            level.setBlock(pos, state, 2);
        }
    }

    /** 0..1, fixed per position. */
    private static double hash(int x, int y, int z) {
        long h = Mth.getSeed(x, y, z) * 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
