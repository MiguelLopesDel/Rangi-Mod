package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import io.github.miguellopesdel.rangi.beyond.BeyondShapes.Shape;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The two places of the space that are no world at all, made to their own measure.
 *
 * <p>The world tree: no ground, only trees of light hanging in the dark, each one vast (a trunk
 * twenty blocks across rising out of the void, limbs to walk along, splitting and splitting
 * again, ending in clouds lit from within and glowing fruit). Below them, the void, which
 * hands whoever falls back to the space.
 *
 * <p>Inside the tesseract: rooms, endlessly, every one a cube of light-edged coloured glass
 * opening onto its neighbours, and within each the shadow of a cube of four dimensions, a cube
 * inside it joined to its corners. Whoever falls out of the bottom comes in again at the top.
 */
final class BeyondRealms {
    private BeyondRealms() {
    }

    /** Whether the place is one of these (a twisted one is made like any world, twisted). */
    static boolean special(Place p) {
        return !p.bizarre() && (p.kind() == Kind.TREE || p.kind() == Kind.TESSERACT);
    }

    static void fill(ChunkAccess chunk, Place p) {
        if (p.kind() == Kind.TREE) {
            int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
            for (int tx = Math.floorDiv(x0 - TREE_REACH, TREE_CELL); tx <= Math.floorDiv(x0 + 15 + TREE_REACH, TREE_CELL); tx++) {
                for (int tz = Math.floorDiv(z0 - TREE_REACH, TREE_CELL); tz <= Math.floorDiv(z0 + 15 + TREE_REACH, TREE_CELL); tz++) {
                    BeyondPieces.stampShapes(chunk, tree(p, tx, tz).shapes());
                }
            }
        } else {
            rooms(chunk, p);
        }
    }

    /** Where one coming in falls to: onto the crown of the nearest tree, or into a room's corner. */
    static Vec3 arrival(Place p, double x, double z) {
        if (p.kind() == Kind.TREE) {
            Tree t = tree(p, Math.floorDiv((int) Math.floor(x), TREE_CELL), Math.floorDiv((int) Math.floor(z), TREE_CELL));
            return t.crown().add(0, 14, 0);
        }
        int i = Math.floorDiv((int) Math.floor(x), ROOM), k = Math.floorDiv((int) Math.floor(z), ROOM);
        return new Vec3(i * ROOM + 10.5, LAYERS / 2 * ROOM + 1, k * ROOM + 10.5);
    }

    // ------------------------------------------------------------------ the world tree

    /** One tree to a square this wide; a tree reaches at most this far from its cell's middle. */
    private static final int TREE_CELL = 1100, TREE_REACH = 560;
    private static final int TOP = 360;
    private static final Map<Long, Tree> TREES = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Tree> eldest) {
            return size() > 48;
        }
    };

    /** A tree: its parts, and the top of its crown (where one arrives). */
    record Tree(List<Shape> shapes, Vec3 crown) { }

    /** What a tree is made of: its wood, the veins of light in it, its clouds, and its lights. */
    private record Light(BlockState wood, BlockState vein, BlockState cloud, BlockState glow) { }

    static Tree tree(Place p, int tx, int tz) {
        long key = BeyondAtlas.mix(p.seed() ^ ((long) tx << 32 | (tz & 0xFFFFFFFFL)));
        synchronized (TREES) {
            Tree known = TREES.get(key);
            if (known != null) return known;
        }
        Tree built = growTree(RandomSource.create(key), tx, tz);
        synchronized (TREES) {
            TREES.put(key, built);
        }
        return built;
    }

    private static Tree growTree(RandomSource r, int tx, int tz) {
        Light[] lights = {
                new Light(st(Blocks.PRISMARINE_BRICKS), st(Blocks.SEA_LANTERN), st(Blocks.WHITE_WOOL), st(Blocks.PEARLESCENT_FROGLIGHT)),
                new Light(st(Blocks.CALCITE), st(Blocks.PEARLESCENT_FROGLIGHT), st(Blocks.WHITE_WOOL), st(Blocks.SEA_LANTERN)),
                new Light(st(Blocks.CYAN_CONCRETE), st(Blocks.SEA_LANTERN), st(Blocks.LIGHT_BLUE_WOOL), st(Blocks.VERDANT_FROGLIGHT)),
                new Light(st(Blocks.PURPUR_BLOCK), st(Blocks.PEARLESCENT_FROGLIGHT), st(Blocks.PINK_WOOL), st(Blocks.OCHRE_FROGLIGHT))};
        Light light = lights[r.nextInt(lights.length)];
        List<Shape> out = new ArrayList<>();
        double x = tx * (double) TREE_CELL + TREE_CELL / 2.0 + (r.nextDouble() - 0.5) * 400;
        double z = tz * (double) TREE_CELL + TREE_CELL / 2.0 + (r.nextDouble() - 0.5) * 400;
        Vec3 foot = new Vec3(x, -80, z);
        Vec3 top = new Vec3(x + (r.nextDouble() - 0.5) * 30, 90 + r.nextDouble() * 20, z + (r.nextDouble() - 0.5) * 30);
        out.add(BeyondShapes.veinedRod(foot, top, 24, 15, light.wood(), light.vein()));
        // roots trailing down into the void
        int roots = 5 + r.nextInt(3);
        for (int i = 0; i < roots; i++) {
            double a = i * Math.PI * 2 / roots + r.nextDouble() * 0.5, len = 60 + r.nextDouble() * 35;
            Vec3 from = new Vec3(x, -10 + r.nextDouble() * 20, z);
            out.add(BeyondShapes.veinedRod(from, from.add(Math.cos(a) * len, -70, Math.sin(a) * len), 11, 3, light.wood(), light.vein()));
        }
        Vec3[] crown = {top};
        int limbs = 3;
        double turn = r.nextDouble() * Math.PI * 2;
        for (int i = 0; i < limbs; i++) {
            double yaw = turn + i * Math.PI * 2 / limbs + (r.nextDouble() - 0.5) * 0.6, pitch = 0.35 + r.nextDouble() * 0.35;
            Vec3 dir = new Vec3(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch), Math.sin(yaw) * Math.cos(pitch));
            Vec3 from = top.subtract(0, r.nextDouble() * 20, 0);
            branch(out, r, light, from, dir, 95, 12, 4, crown);
        }
        out.add(BeyondShapes.ball(top, 15, light.wood()));
        return new Tree(out, crown[0]);
    }

    private static void branch(List<Shape> out, RandomSource r, Light light, Vec3 from, Vec3 dir, double length, double radius, int depth, Vec3[] crown) {
        Vec3 end = from.add(dir.scale(length));
        if (end.y > TOP - 20) end = new Vec3(end.x, TOP - 20, end.z); // the sky has a ceiling
        out.add(BeyondShapes.veinedRod(from, end, radius, Math.max(1.4, radius * 0.72), light.wood(), light.vein()));
        out.add(BeyondShapes.ball(end, Math.max(1.4, radius * 0.75), light.wood())); // the joint
        if (depth == 0) {
            canopy(out, r, light, end);
            if (end.y > crown[0].y) crown[0] = end;
            return;
        }
        int kids = depth > 3 ? 2 : 3;
        for (int k = 0; k < kids; k++) {
            Vec3 d = dir.add((r.nextDouble() - 0.5) * 1.3, 0.15 + r.nextDouble() * 0.35, (r.nextDouble() - 0.5) * 1.3).normalize();
            branch(out, r, light, end, d, length * (0.66 + r.nextDouble() * 0.12), Math.max(1.6, radius * 0.65), depth - 1, crown);
        }
    }

    /** A cloud lit from within at the end of every last limb, and now and then a fruit of light. */
    private static void canopy(List<Shape> out, RandomSource r, Light light, Vec3 at) {
        int puffs = 3 + r.nextInt(3);
        for (int i = 0; i < puffs; i++) {
            Vec3 c = at.add(r.nextGaussian() * 7, r.nextDouble() * 5, r.nextGaussian() * 7);
            out.add(BeyondShapes.ball(c, 6 + r.nextDouble() * 5, light.cloud()));
        }
        out.add(BeyondShapes.ball(at, 2.5, light.glow()));
        if (r.nextFloat() < 0.35F) out.add(BeyondShapes.ball(at.add(0, -9, 0), 1.6, Blocks.GLOWSTONE.defaultBlockState()));
    }

    // ------------------------------------------------------------------ inside the tesseract

    /** The side of a room; rooms are stacked so many high, from the ground of the world up. */
    static final int ROOM = 40, LAYERS = 8;
    /** Half the side of a doorway. */
    private static final int DOOR = 6;
    private static final Block[] GLASS = {Blocks.WHITE_STAINED_GLASS, Blocks.ORANGE_STAINED_GLASS, Blocks.MAGENTA_STAINED_GLASS,
            Blocks.LIGHT_BLUE_STAINED_GLASS, Blocks.YELLOW_STAINED_GLASS, Blocks.LIME_STAINED_GLASS, Blocks.PINK_STAINED_GLASS,
            Blocks.CYAN_STAINED_GLASS, Blocks.PURPLE_STAINED_GLASS, Blocks.BLUE_STAINED_GLASS, Blocks.GREEN_STAINED_GLASS,
            Blocks.RED_STAINED_GLASS, Blocks.TINTED_GLASS};
    private static final Block[] EDGES = {Blocks.SEA_LANTERN, Blocks.PEARLESCENT_FROGLIGHT, Blocks.VERDANT_FROGLIGHT, Blocks.OCHRE_FROGLIGHT};

    private enum Inside { CUBE, NESTED, SOLID, OPEN }

    /** How a room is: the glass of its three walls, the light of its edges, and what is within. */
    private record Room(BlockState glassX, BlockState glassY, BlockState glassZ, BlockState edge, Inside inside, long seed) { }

    private static Room room(Place p, int i, int j, int k) {
        long seed = BeyondAtlas.mix(p.seed() ^ (i * 0x9E3779B97F4A7C15L) ^ (j * 0xC2B2AE3D27D4EB4FL) ^ (k * 0x165667B19E3779F9L));
        RandomSource r = RandomSource.create(seed);
        float roll = r.nextFloat();
        Inside inside = roll < 0.6F ? Inside.CUBE : roll < 0.75F ? Inside.NESTED : roll < 0.9F ? Inside.SOLID : Inside.OPEN;
        return new Room(st(GLASS[r.nextInt(GLASS.length)]), st(GLASS[r.nextInt(GLASS.length)]), st(GLASS[r.nextInt(GLASS.length)]),
                st(EDGES[r.nextInt(EDGES.length)]), inside, seed);
    }

    /** Whether the wall between a room and the one before it along an axis has a doorway. */
    private static boolean door(Place p, int i, int j, int k, int axis) {
        long h = BeyondAtlas.mix(p.seed() ^ 0xD00DL ^ (i * 0x9E3779B97F4A7C15L) ^ (j * 0xC2B2AE3D27D4EB4FL) ^ (k * 0x165667B19E3779F9L) ^ axis);
        int chance = axis == 1 ? 30 : 70; // fewer holes in the floors than in the walls
        return Math.floorMod(h, 100L) < chance;
    }

    private static void rooms(ChunkAccess chunk, Place p) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        Map<Long, Room> known = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = LAYERS * ROOM;
        for (int x = x0; x < x0 + 16; x++) {
            int i = Math.floorDiv(x, ROOM), lx = x - i * ROOM;
            for (int z = z0; z < z0 + 16; z++) {
                int k = Math.floorDiv(z, ROOM), lz = z - k * ROOM;
                for (int y = 0; y <= top; y++) {
                    int j = Math.floorDiv(y, ROOM), ly = y - j * ROOM;
                    boolean wx = lx == 0, wy = ly == 0, wz = lz == 0;
                    int walls = (wx ? 1 : 0) + (wy ? 1 : 0) + (wz ? 1 : 0);
                    if (walls == 0 || (j == LAYERS && !wy)) continue;
                    Room room = known.computeIfAbsent(pack(i, j, k), key -> room(p, i, j, k));
                    BlockState state;
                    if (walls >= 2) {
                        state = room.edge();
                    } else if (wx) {
                        boolean open = door(p, i, j, k, 0) && Math.abs(ly - ROOM / 2) <= DOOR && Math.abs(lz - ROOM / 2) <= DOOR;
                        state = open || openRoom(known, p, i, j, k, i - 1, j, k) ? null : room.glassX();
                    } else if (wy) {
                        boolean open = door(p, i, j, k, 1) && Math.abs(lx - ROOM / 2) <= DOOR && Math.abs(lz - ROOM / 2) <= DOOR;
                        state = open || openRoom(known, p, i, j, k, i, j - 1, k) ? null : room.glassY();
                    } else {
                        boolean open = door(p, i, j, k, 2) && Math.abs(lx - ROOM / 2) <= DOOR && Math.abs(ly - ROOM / 2) <= DOOR;
                        state = open || openRoom(known, p, i, j, k, i, j, k - 1) ? null : room.glassZ();
                    }
                    if (state != null) chunk.setBlockState(pos.set(x, y, z), state, false);
                }
            }
        }
        // what is within each room touching this chunk
        for (int i = Math.floorDiv(x0, ROOM); i <= Math.floorDiv(x0 + 15, ROOM); i++) {
            for (int k = Math.floorDiv(z0, ROOM); k <= Math.floorDiv(z0 + 15, ROOM); k++) {
                for (int j = 0; j < LAYERS; j++) {
                    int fi = i, fj = j, fk = k;
                    Room room = known.computeIfAbsent(pack(i, j, k), key -> room(p, fi, fj, fk));
                    BeyondPieces.stampShapes(chunk, within(room, i, j, k));
                }
            }
        }
    }

    /** A room left open has no glass at all: the walls it shares with its neighbours are only edges. */
    private static boolean openRoom(Map<Long, Room> known, Place p, int i, int j, int k, int ni, int nj, int nk) {
        if (known.computeIfAbsent(pack(i, j, k), key -> room(p, i, j, k)).inside() == Inside.OPEN) return true;
        if (nj < 0 || nj >= LAYERS) return false;
        return known.computeIfAbsent(pack(ni, nj, nk), key -> room(p, ni, nj, nk)).inside() == Inside.OPEN;
    }

    /** The shadow of a cube of four dimensions: a cube in the room, its corners joined to the room's. */
    private static List<Shape> within(Room room, int i, int j, int k) {
        List<Shape> out = new ArrayList<>();
        if (room.inside() == Inside.OPEN) return out;
        RandomSource r = RandomSource.create(room.seed() ^ 0x1235L);
        Vec3 c = new Vec3(i * ROOM + ROOM / 2.0, j * ROOM + ROOM / 2.0, k * ROOM + ROOM / 2.0);
        double half = 6 + r.nextDouble() * 3, yaw = r.nextBoolean() ? 0 : Math.PI / 4;
        BlockState frame = st(r.nextBoolean() ? Blocks.CRYING_OBSIDIAN : Blocks.AMETHYST_BLOCK);
        BlockState strut = st(GLASS[r.nextInt(GLASS.length)]);
        Vec3[] inner = cube(c, half, yaw);
        if (room.inside() == Inside.SOLID) out.add(BeyondShapes.slab(c, half * 0.7, half * 0.7, half * 0.7, yaw, st(Blocks.TINTED_GLASS), null, 0));
        edges(out, inner, 1.0, frame);
        for (int n = 0; n < 8; n++) {
            Vec3 corner = c.add(((n & 1) == 0 ? -1 : 1) * ROOM / 2.0, ((n & 2) == 0 ? -1 : 1) * ROOM / 2.0, ((n & 4) == 0 ? -1 : 1) * ROOM / 2.0);
            out.add(BeyondShapes.rod(inner[n], corner, 0.6, 0.6, strut));
        }
        if (room.inside() == Inside.NESTED) {
            Vec3[] core = cube(c, half * 0.5, yaw + Math.PI / 4);
            edges(out, core, 0.8, room.edge());
            for (int n = 0; n < 8; n++) out.add(BeyondShapes.rod(core[n], inner[n], 0.5, 0.5, strut));
        } else {
            out.add(BeyondShapes.ball(c, 2.2, room.edge()));
        }
        return out;
    }

    private static void edges(List<Shape> out, Vec3[] v, double r, BlockState state) {
        int[][] e = {{0, 1}, {1, 3}, {3, 2}, {2, 0}, {4, 5}, {5, 7}, {7, 6}, {6, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] pair : e) out.add(BeyondShapes.rod(v[pair[0]], v[pair[1]], r, r, state));
    }

    private static Vec3[] cube(Vec3 c, double half, double yaw) {
        Vec3[] out = new Vec3[8];
        for (int n = 0; n < 8; n++) {
            Vec3 v = new Vec3((n & 1) == 0 ? -half : half, (n & 2) == 0 ? -half : half, (n & 4) == 0 ? -half : half);
            out[n] = c.add(v.yRot((float) yaw));
        }
        return out;
    }

    private static long pack(int i, int j, int k) {
        return ((long) i & 0x1FFFFFL) << 42 | ((long) j & 0x1FFFFFL) << 21 | ((long) k & 0x1FFFFFL);
    }

    private static BlockState st(Block block) {
        return block.defaultBlockState();
    }
}
