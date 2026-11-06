package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import io.github.miguellopesdel.rangi.beyond.BeyondShapes.Shape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The great things standing in the worlds of the beyond, each kind its own: trees a mountain
 * high, chains hanging out of the sky, the ribs of something that died here, eyes in the ground,
 * monoliths still lit, crystals, frozen spires, a cube of four dimensions caught in three.
 * The ground is cut into cells; each cell may hold one piece, drawn from the world's seed and
 * the cell alone.
 */
final class BeyondPieces {
    /** The side of a cell, and how far a piece may reach outside its own. */
    private static final int CELL = 160, REACH = 112;
    private static final Vec3 UP = new Vec3(0, 1, 0);

    /** Pieces lately built (generation asks for the same cells from many chunks). */
    private static final Map<Long, List<Shape>> CACHE = new LinkedHashMap<>(256, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, List<Shape>> eldest) {
            return size() > 1024;
        }
    };

    private BeyondPieces() {
    }

    /** Lays into the chunk every part of every piece that falls inside it. */
    static void stamp(ChunkAccess chunk, Place place) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int gx = Math.floorDiv(x0 - REACH, CELL); gx <= Math.floorDiv(x0 + 15 + REACH, CELL); gx++) {
            for (int gz = Math.floorDiv(z0 - REACH, CELL); gz <= Math.floorDiv(z0 + 15 + REACH, CELL); gz++) {
                stampShapes(chunk, cell(place, gx, gz));
            }
        }
    }

    /** Lays into the chunk the part of each shape that falls inside it; later shapes win. */
    static void stampShapes(ChunkAccess chunk, Iterable<Shape> shapes) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        BoundingBox here = new BoundingBox(x0, chunk.getMinBuildHeight(), z0, x0 + 15, chunk.getMaxBuildHeight() - 1, z0 + 15);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Shape s : shapes) {
            if (!s.box.intersects(here)) continue;
            int ax = Math.max(s.box.minX(), here.minX()), bx = Math.min(s.box.maxX(), here.maxX());
            int ay = Math.max(s.box.minY(), here.minY()), by = Math.min(s.box.maxY(), here.maxY());
            int az = Math.max(s.box.minZ(), here.minZ()), bz = Math.min(s.box.maxZ(), here.maxZ());
            for (int x = ax; x <= bx; x++) {
                for (int z = az; z <= bz; z++) {
                    for (int y = ay; y <= by; y++) {
                        BlockState state = s.at(x, y, z);
                        if (state != null) chunk.setBlockState(pos.set(x, y, z), state, false);
                    }
                }
            }
        }
    }

    static List<Shape> cell(Place place, int gx, int gz) {
        long key = BeyondAtlas.mix(place.seed() ^ ((long) gx << 32 | (gz & 0xFFFFFFFFL)));
        synchronized (CACHE) {
            List<Shape> known = CACHE.get(key);
            if (known != null) return known;
        }
        List<Shape> built = build(place, gx, gz, key);
        synchronized (CACHE) {
            CACHE.put(key, built);
        }
        return built;
    }

    private static List<Shape> build(Place place, int gx, int gz, long key) {
        RandomSource r = RandomSource.create(key);
        double x = gx * (double) CELL + 16 + r.nextDouble() * (CELL - 32);
        double z = gz * (double) CELL + 16 + r.nextDouble() * (CELL - 32);
        Kind kind = place.bizarre() ? Kind.values()[r.nextInt(Kind.values().length)] : place.kind();
        List<Shape> out = new ArrayList<>();
        switch (kind) {
            case TREE -> { if (r.nextFloat() < 0.22F) tree(out, r, x, z, 1.0); }
            case TERRA -> { if (r.nextFloat() < 0.04F) tree(out, r, x, z, 0.6); }
            case ICE -> { if (r.nextFloat() < 0.3F) spires(out, r, x, z, 45, new BlockState[]{Blocks.PACKED_ICE.defaultBlockState(), Blocks.BLUE_ICE.defaultBlockState()}, null); }
            case LAVA -> lava(out, r, x, z);
            case MOON -> { if (r.nextFloat() < 0.25F) out.add(BeyondShapes.ball(new Vec3(x, 62 + r.nextDouble() * 12, z), 18 + r.nextDouble() * 27, Blocks.AIR.defaultBlockState())); }
            case MARS -> mars(out, r, x, z);
            case GAS -> { if (r.nextFloat() < 0.25F) jelly(out, r, x, z); }
            case RINGED -> { if (r.nextFloat() < 0.2F) crystals(out, r, x, z); }
            case EYE -> { if (r.nextFloat() < 0.15F) eye(out, r, x, z); }
            case HOLE -> { if (r.nextFloat() < 0.1F) accretion(out, r, x, z); }
            case TESSERACT -> { if (r.nextFloat() < 0.12F) tesseract(out, r, x, z); }
            case CHAINS -> { if (r.nextFloat() < 0.15F) chain(out, r, x, z); }
            case SKELETON -> { if (r.nextFloat() < 0.08F) skeleton(out, r, x, z); }
            case RUINS -> { if (r.nextFloat() < 0.3F) ruins(out, r, x, z); }
        }
        if (place.bizarre()) {
            long swap = place.seed();
            List<Shape> twisted = new ArrayList<>(out.size());
            for (Shape s : out) {
                twisted.add(new Shape(s.box) {
                    @Override
                    BlockState at(int bx, int by, int bz) {
                        BlockState state = s.at(bx, by, bz);
                        return state == null || state.isAir() ? state : twist(state, swap);
                    }
                });
            }
            return twisted;
        }
        return out;
    }

    // ------------------------------------------------------------------ the pieces

    private static void tree(List<Shape> out, RandomSource r, double x, double z, double scale) {
        BlockState wood = pick(r, Blocks.OAK_WOOD, Blocks.CHERRY_WOOD, Blocks.MANGROVE_WOOD, Blocks.WARPED_HYPHAE, Blocks.CRIMSON_HYPHAE, Blocks.DARK_OAK_WOOD);
        BlockState leaves = persistent(pick(r, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES, Blocks.CHERRY_LEAVES, Blocks.OAK_LEAVES, Blocks.MANGROVE_LEAVES));
        BlockState glow = pick(r, Blocks.SHROOMLIGHT, Blocks.OCHRE_FROGLIGHT, Blocks.VERDANT_FROGLIGHT, Blocks.PEARLESCENT_FROGLIGHT);
        double base = 30, h = (150 + r.nextDouble() * 90) * scale, tr = (9 + r.nextDouble() * 5) * scale;
        Vec3 foot = new Vec3(x, base, z), top = new Vec3(x + (r.nextDouble() - 0.5) * 20 * scale, base + h, z + (r.nextDouble() - 0.5) * 20 * scale);
        out.add(BeyondShapes.rod(foot, top, tr, tr * 0.35, wood));
        int roots = 4 + r.nextInt(3);
        for (int i = 0; i < roots; i++) {
            double a = i * Math.PI * 2 / roots + r.nextDouble() * 0.6, len = (28 + r.nextDouble() * 18) * scale;
            out.add(BeyondShapes.rod(foot.add(0, 14 * scale, 0), foot.add(Math.cos(a) * len, -12, Math.sin(a) * len), tr * 0.6, 2, wood));
        }
        int branches = 5 + r.nextInt(4);
        for (int i = 0; i < branches; i++) {
            double t = 0.45 + r.nextDouble() * 0.5, yaw = r.nextDouble() * Math.PI * 2, pitch = 0.3 + r.nextDouble() * 0.5;
            Vec3 from = foot.lerp(top, t);
            Vec3 dir = new Vec3(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch), Math.sin(yaw) * Math.cos(pitch));
            Vec3 end = from.add(dir.scale((30 + r.nextDouble() * 30) * scale));
            out.add(BeyondShapes.rod(from, end, tr * 0.45 * (1 - t) + 2, 1.5, wood));
            double crown = (10 + r.nextDouble() * 8) * scale;
            out.add(BeyondShapes.ball(end, crown, leaves));
            out.add(BeyondShapes.ball(end, Math.max(1.5, crown * 0.2), glow));
        }
        double crown = (16 + r.nextDouble() * 6) * scale;
        out.add(BeyondShapes.ball(top, crown, leaves));
        out.add(BeyondShapes.ball(top, crown * 0.2, glow));
    }

    /** Spires leaning out of the ground, thick at the foot and sharp at the tip. */
    private static void spires(List<Shape> out, RandomSource r, double x, double z, double base, BlockState[] states, BlockState tip) {
        int n = 1 + r.nextInt(3);
        for (int i = 0; i < n; i++) {
            Vec3 foot = new Vec3(x + (r.nextDouble() - 0.5) * 24, base + r.nextDouble() * 15, z + (r.nextDouble() - 0.5) * 24);
            Vec3 lean = new Vec3((r.nextDouble() - 0.5) * 0.5, 1, (r.nextDouble() - 0.5) * 0.5).normalize();
            Vec3 end = foot.add(lean.scale(60 + r.nextDouble() * 80));
            out.add(BeyondShapes.rod(foot, end, 5 + r.nextDouble() * 5, 0.6, states[r.nextInt(states.length)]));
            if (tip != null) out.add(BeyondShapes.ball(end, 2.5, tip));
        }
    }

    private static void lava(List<Shape> out, RandomSource r, double x, double z) {
        if (r.nextFloat() < 0.25F) {
            spires(out, r, x, z, 45, new BlockState[]{Blocks.OBSIDIAN.defaultBlockState(), Blocks.BLACKSTONE.defaultBlockState(), Blocks.BASALT.defaultBlockState()},
                    Blocks.MAGMA_BLOCK.defaultBlockState());
        } else if (r.nextFloat() < 0.12F) {
            // a burning rock adrift in the air
            Vec3 c = new Vec3(x, 150 + r.nextDouble() * 80, z);
            double rad = 6 + r.nextDouble() * 8;
            out.add(BeyondShapes.ball(c, rad, Blocks.BLACKSTONE.defaultBlockState()));
            out.add(BeyondShapes.ball(c.add(0, -rad * 0.4, 0), rad * 0.75, Blocks.MAGMA_BLOCK.defaultBlockState()));
        }
    }

    private static void mars(List<Shape> out, RandomSource r, double x, double z) {
        float roll = r.nextFloat();
        if (roll < 0.03F) {
            // a black slab, its sides as one to four to nine, standing where no one put it
            out.add(BeyondShapes.slab(new Vec3(x, 84, z), 1.5, 13.5, 6, r.nextDouble() * Math.PI, Blocks.BLACK_CONCRETE.defaultBlockState(), null, 0));
        } else if (roll < 0.13F) {
            out.add(BeyondShapes.ball(new Vec3(x, 66 + r.nextDouble() * 10, z), 20 + r.nextDouble() * 25, Blocks.AIR.defaultBlockState()));
        }
    }

    /** Glass drifting in the haze, lit from within, its strands hanging below. */
    private static void jelly(List<Shape> out, RandomSource r, double x, double z) {
        BlockState glass = pick(r, Blocks.LIGHT_BLUE_STAINED_GLASS, Blocks.MAGENTA_STAINED_GLASS, Blocks.PINK_STAINED_GLASS, Blocks.CYAN_STAINED_GLASS,
                Blocks.PURPLE_STAINED_GLASS, Blocks.LIME_STAINED_GLASS);
        Vec3 c = new Vec3(x, 140 + r.nextDouble() * 100, z);
        double rad = 6 + r.nextDouble() * 7;
        out.add(BeyondShapes.ball(c, rad, glass));
        out.add(BeyondShapes.ball(c, rad * 0.35, Blocks.SEA_LANTERN.defaultBlockState()));
        int strands = 5 + r.nextInt(4);
        for (int i = 0; i < strands; i++) {
            double a = i * Math.PI * 2 / strands;
            Vec3 from = c.add(Math.cos(a) * rad * 0.7, -rad * 0.6, Math.sin(a) * rad * 0.7);
            Vec3 mid = from.add((r.nextDouble() - 0.5) * 6, -(8 + r.nextDouble() * 10), (r.nextDouble() - 0.5) * 6);
            Vec3 end = mid.add((r.nextDouble() - 0.5) * 6, -(8 + r.nextDouble() * 12), (r.nextDouble() - 0.5) * 6);
            out.add(BeyondShapes.rod(from, mid, 0.9, 0.7, glass));
            out.add(BeyondShapes.rod(mid, end, 0.7, 0.5, glass));
        }
    }

    private static void crystals(List<Shape> out, RandomSource r, double x, double z) {
        Vec3 base = new Vec3(x, 55 + r.nextDouble() * 20, z);
        out.add(BeyondShapes.ball(base, 6, Blocks.CALCITE.defaultBlockState()));
        int n = 3 + r.nextInt(4);
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            Vec3 dir = new Vec3(Math.cos(a) * 0.5, 1, Math.sin(a) * 0.5).normalize();
            out.add(BeyondShapes.rod(base, base.add(dir.scale(20 + r.nextDouble() * 30)), 4 + r.nextDouble() * 3, 0.6, Blocks.AMETHYST_BLOCK.defaultBlockState()));
        }
    }

    private static void eye(List<Shape> out, RandomSource r, double x, double z) {
        boolean floating = r.nextFloat() < 0.25F;
        Vec3 c = new Vec3(x, floating ? 130 + r.nextDouble() * 90 : 58 + r.nextDouble() * 20, z);
        double a = r.nextDouble() * Math.PI * 2;
        Vec3 gaze = floating ? new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize()
                : new Vec3(Math.cos(a), 0.3 + r.nextDouble() * 0.7, Math.sin(a)).normalize();
        BlockState iris = pick(r, Blocks.BLUE_CONCRETE, Blocks.GREEN_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.PURPLE_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.RED_CONCRETE);
        out.add(BeyondShapes.eye(c, 8 + r.nextDouble() * 10, gaze, iris));
    }

    /** A dark knot hanging in the air, a burning ring around it, and what it has torn loose. */
    private static void accretion(List<Shape> out, RandomSource r, double x, double z) {
        Vec3 c = new Vec3(x, 120 + r.nextDouble() * 100, z);
        out.add(BeyondShapes.ball(c, 6 + r.nextDouble() * 6, Blocks.BLACK_CONCRETE.defaultBlockState()));
        Vec3 axis = new Vec3(r.nextGaussian() * 0.4, 1, r.nextGaussian() * 0.4).normalize();
        out.add(BeyondShapes.torus(c, axis, 18 + r.nextDouble() * 18, 2 + r.nextDouble(), Blocks.MAGMA_BLOCK.defaultBlockState(), Blocks.SHROOMLIGHT.defaultBlockState()));
        int bits = 3 + r.nextInt(3);
        for (int i = 0; i < bits; i++) {
            Vec3 at = c.add(r.nextGaussian() * 25, r.nextGaussian() * 12, r.nextGaussian() * 25);
            out.add(BeyondShapes.ball(at, 2 + r.nextDouble() * 3, r.nextBoolean() ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.CRYING_OBSIDIAN.defaultBlockState()));
        }
    }

    /** Two cubes, one within the other, their corners joined: a cube of four dimensions, caught. */
    private static void tesseract(List<Shape> out, RandomSource r, double x, double z) {
        Vec3 c = new Vec3(x, 110 + r.nextDouble() * 110, z);
        double outer = 16 + r.nextDouble() * 12, yaw = r.nextDouble() * Math.PI, tilt = (r.nextDouble() - 0.5) * 0.8;
        BlockState frame = pick(r, Blocks.CRYING_OBSIDIAN, Blocks.PURPUR_BLOCK, Blocks.PRISMARINE_BRICKS, Blocks.QUARTZ_BLOCK);
        BlockState core = pick(r, Blocks.SEA_LANTERN, Blocks.AMETHYST_BLOCK, Blocks.PEARLESCENT_FROGLIGHT);
        Vec3[] big = cube(c, outer, yaw, tilt), small = cube(c, outer * 0.45, yaw + 0.4, -tilt);
        int[][] edges = {{0, 1}, {1, 3}, {3, 2}, {2, 0}, {4, 5}, {5, 7}, {7, 6}, {6, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] e : edges) {
            out.add(BeyondShapes.rod(big[e[0]], big[e[1]], 1.6, 1.6, frame));
            out.add(BeyondShapes.rod(small[e[0]], small[e[1]], 1.2, 1.2, core));
        }
        for (int i = 0; i < 8; i++) out.add(BeyondShapes.rod(big[i], small[i], 0.9, 0.9, Blocks.TINTED_GLASS.defaultBlockState()));
    }

    private static Vec3[] cube(Vec3 c, double half, double yaw, double tilt) {
        Vec3[] out = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            Vec3 v = new Vec3((i & 1) == 0 ? -half : half, (i & 2) == 0 ? -half : half, (i & 4) == 0 ? -half : half);
            v = v.xRot((float) tilt).yRot((float) yaw);
            out[i] = c.add(v);
        }
        return out;
    }

    /** A chain out of the top of the sky, its links taller than a house, a weight at its end. */
    private static void chain(List<Shape> out, RandomSource r, double x, double z) {
        double top = 370, bottom = 50 + r.nextDouble() * 110, yaw = r.nextDouble() * Math.PI;
        Vec3 a = new Vec3(Math.cos(yaw), 0, Math.sin(yaw)), b = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        BlockState metal = pick(r, Blocks.IRON_BLOCK, Blocks.POLISHED_BLACKSTONE, Blocks.NETHERITE_BLOCK, Blocks.DEEPSLATE_TILES);
        BlockState rust = Blocks.OXIDIZED_COPPER.defaultBlockState();
        int i = 0;
        for (double y = top; y > bottom; y -= 9, i++) {
            BlockState link = r.nextFloat() < 0.2F ? rust : metal;
            out.add(BeyondShapes.torus(new Vec3(x, y, z), i % 2 == 0 ? a : b, 5.5, 1.5, link, null));
        }
        out.add(BeyondShapes.ball(new Vec3(x, bottom - 6, z), 9 + r.nextDouble() * 4, Blocks.POLISHED_BLACKSTONE.defaultBlockState()));
    }

    /** What is left of something vast that died here: its spine, its ribs arching over, its skull. */
    private static void skeleton(List<Shape> out, RandomSource r, double x, double z) {
        BlockState bone = Blocks.BONE_BLOCK.defaultBlockState();
        double yaw = r.nextDouble() * Math.PI * 2, length = 80 + r.nextDouble() * 40;
        Vec3 dir = new Vec3(Math.cos(yaw), 0, Math.sin(yaw)), side = new Vec3(-dir.z, 0, dir.x);
        Vec3 c = new Vec3(x, 62 + r.nextDouble() * 10, z);
        Vec3 tail = c.subtract(dir.scale(length / 2)), neck = c.add(dir.scale(length / 2));
        for (double t = 0; t <= 1.0001; t += 7 / length) out.add(BeyondShapes.ball(tail.lerp(neck, t), 4, bone));
        int ribs = 9 + r.nextInt(5);
        for (int i = 0; i < ribs; i++) {
            double t = 0.2 + 0.5 * i / (double) (ribs - 1);
            Vec3 root = tail.lerp(neck, t);
            double reach = 18 + 10 * Math.sin(Math.PI * (t - 0.2) / 0.5);
            for (int s = -1; s <= 1; s += 2) {
                Vec3 prev = root;
                for (int k = 1; k <= 8; k++) {
                    double th = k / 8.0 * 2.2;
                    Vec3 p = root.add(side.scale(s * reach * Math.sin(th))).add(UP.scale(reach * 1.2 * (1 - Math.cos(th))));
                    out.add(BeyondShapes.rod(prev, p, 2.2, 2.0, bone));
                    prev = p;
                }
            }
        }
        // the tail, thinning
        out.add(BeyondShapes.rod(tail, tail.subtract(dir.scale(30)).add(0, -4, 0), 3.5, 1, bone));
        // the skull, its eyes empty
        Vec3 head = neck.add(dir.scale(14)).add(0, 6, 0);
        double size = 13 + r.nextDouble() * 3;
        out.add(BeyondShapes.ball(head, size, bone));
        for (int s = -1; s <= 1; s += 2) out.add(BeyondShapes.ball(head.add(dir.scale(size * 0.7)).add(side.scale(s * 6)).add(0, 3, 0), 4.5, Blocks.AIR.defaultBlockState()));
    }

    /** Monoliths and slabs of a city fallen from somewhere, some still adrift, their windows lit. */
    private static void ruins(List<Shape> out, RandomSource r, double x, double z) {
        BlockState stone = pick(r, Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.STONE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS);
        BlockState light = pick(r, Blocks.GLOWSTONE, Blocks.SHROOMLIGHT, Blocks.OCHRE_FROGLIGHT, Blocks.SEA_LANTERN);
        int n = 4 + r.nextInt(5);
        for (int i = 0; i < n; i++) {
            boolean adrift = r.nextFloat() < 0.25F;
            double hy = 12 + r.nextDouble() * 33;
            Vec3 c = new Vec3(x + (r.nextDouble() - 0.5) * 60, (adrift ? 110 + r.nextDouble() * 90 : 40 + r.nextDouble() * 40) + hy, z + (r.nextDouble() - 0.5) * 60);
            out.add(BeyondShapes.slab(c, 3 + r.nextDouble() * 5, hy, 3 + r.nextDouble() * 5, r.nextDouble() * Math.PI, stone, light, r.nextLong()));
        }
    }

    // ------------------------------------------------------------------ blocks

    private static BlockState pick(RandomSource r, Block... blocks) {
        return blocks[r.nextInt(blocks.length)].defaultBlockState();
    }

    /** Leaves that stay, far from any log as they are. */
    static BlockState persistent(BlockState state) {
        return state.hasProperty(LeavesBlock.PERSISTENT) ? state.setValue(LeavesBlock.PERSISTENT, true) : state;
    }

    private static List<Block> anyBlocks;

    /**
     * Blocks a twisted world may be made of: whole, solid, plain blocks (no block entities, none
     * that fall or cannot be broken), from anything loaded.
     */
    static synchronized List<Block> anyBlocks() {
        if (anyBlocks == null) {
            List<Block> out = new ArrayList<>();
            for (Block b : BuiltInRegistries.BLOCK) {
                BlockState s = b.defaultBlockState();
                if (b instanceof EntityBlock || b instanceof FallingBlock || s.isAir() || s.getRenderShape() != RenderShape.MODEL) continue;
                if (s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0 || !s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) continue;
                if (s.getFluidState().isEmpty()) out.add(b);
            }
            if (out.isEmpty()) out.add(Blocks.STONE);
            anyBlocks = out;
        }
        return anyBlocks;
    }

    /** The same block always turns into the same other one, in a given twisted world. */
    static BlockState twist(BlockState state, long seed) {
        List<Block> all = anyBlocks();
        int n = (int) Math.floorMod(BeyondAtlas.mix(seed ^ BuiltInRegistries.BLOCK.getId(state.getBlock())), (long) all.size());
        return all.get(n).defaultBlockState();
    }
}
