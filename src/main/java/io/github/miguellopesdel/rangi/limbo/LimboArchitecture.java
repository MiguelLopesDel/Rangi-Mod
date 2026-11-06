package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Everything that exists in the Limbo, as pure functions of the column (x, z): the colossal
 * Citadel (and its replicas) and the islands with ruins scattered through the void. Being a
 * function of position only, it is generated chunk by chunk, lazily, however huge it is.
 *
 * <p>The Citadel, around its origin (y levels absolute):
 * <ul>
 *   <li>a 600-block disc platform at y 64 whose underside is an inverted stepped ziggurat
 *       hanging 250 blocks into the void, with a pillared undercroft beneath the floor;</li>
 *   <li>floor of radial spokes and concentric rings and an outer wall with 16 towers;</li>
 *   <li>on it, the gothic cathedral-necropolis ({@link LimboCathedral}), circled high up by a
 *       floating halo.</li>
 * </ul>
 */
public final class LimboArchitecture {
    /** Same Limbo in every world: it is Rangi's place, not a random one. */
    private static final long SEED = 0x52414E47494CL;

    /**
     * The procedural Citadel (platform + gothic cathedral) is shelved: kept in the code but not
     * generated. The Limbo is now composed of ready-made structures ({@link LimboStructures}).
     */
    public static final boolean CITADEL_ENABLED = false;

    public static final int PLATFORM_Y = 64;
    /** Arrival pad at each home origin while the Citadel is off (so nobody falls on arrival). */
    private static final int PAD_R = 7;
    public static final int PLATFORM_R = 300;
    private static final int STEP_WIDTH = 12;
    private static final int STEP_DROP = 10;
    private static final int ISLAND_CELL = 160;

    // palette
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState TILES = Blocks.DEEPSLATE_TILES.defaultBlockState();
    private static final BlockState DEEP_BRICKS = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState POLISHED_DEEP = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
    private static final BlockState BLACK_BRICKS = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState CRYING = Blocks.CRYING_OBSIDIAN.defaultBlockState();
    private static final BlockState PURPUR = Blocks.PURPUR_BLOCK.defaultBlockState();
    private static final BlockState AMETHYST = Blocks.AMETHYST_BLOCK.defaultBlockState();
    private static final BlockState GREEN_LIGHT = Blocks.VERDANT_FROGLIGHT.defaultBlockState();
    private static final BlockState PURPLE_LIGHT = Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
    private static final BlockState GLASS = Blocks.TINTED_GLASS.defaultBlockState();
    private static final BlockState END_ROD = Blocks.END_ROD.defaultBlockState();
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState END_STONE = Blocks.END_STONE.defaultBlockState();
    private static final BlockState END_BRICKS = Blocks.END_STONE_BRICKS.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState CRACKED = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();

    /** Receives the blocks of one column. */
    @FunctionalInterface
    public interface Writer {
        void set(int y, BlockState state);
    }

    private LimboArchitecture() {
    }

    /** Generates column (x, z): a Citadel if one is near, otherwise islands. */
    public static void column(int x, int z, List<long[]> origins, Writer w) {
        for (long[] o : origins) {
            long dx = x - o[0];
            long dz = z - o[1];
            // The Citadel needs its whole disc; otherwise only the ready-made structures' own
            // footprint is reserved, so the satellite islands around the home can exist.
            boolean reserved = CITADEL_ENABLED
                    ? dx * dx + dz * dz <= (long) (PLATFORM_R + 4) * (PLATFORM_R + 4)
                    : LimboStructures.reserves(dx, dz);
            if (reserved) {
                if (CITADEL_ENABLED) {
                    citadel((int) dx, (int) dz, w);
                } else if (LimboTileLibrary.count() == 0) {
                    pad((int) dx, (int) dz, w);
                }
                return; // the area around a home stays clear for the ready-made structures
            }
        }
        if (!nearbyIslands(x, z, origins, w)) islands(x, z, origins, w);
    }

    /** Highest solid block of the column (heightmap queries), or Integer.MIN_VALUE. */
    public static int top(int x, int z, List<long[]> origins) {
        int[] top = {Integer.MIN_VALUE};
        column(x, z, origins, (y, s) -> {
            if (!s.isAir() && y > top[0]) {
                top[0] = y;
            }
        });
        return top[0];
    }

    /** A small floating arrival pad. */
    private static void pad(int dx, int dz, Writer w) {
        if (Math.abs(dx) > PAD_R || Math.abs(dz - 60) > PAD_R) {
            return;
        }
        boolean centre = dx == 0 && dz == 60;
        w.set(PLATFORM_Y, centre ? GREEN_LIGHT : (Math.max(Math.abs(dx), Math.abs(dz - 60)) == PAD_R ? BLACK_BRICKS : TILES));
        w.set(PLATFORM_Y - 1, OBSIDIAN);
    }

    // ------------------------------------------------------------------ citadel (shelved)

    private static void citadel(int dx, int dz, Writer w) {
        double r = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (r > PLATFORM_R) {
            return;
        }
        double ang = Math.atan2(dz, dx);
        undercarriage(dx, dz, r, w);
        floor(dx, dz, r, ang, w);
        walls(dx, dz, r, ang, w);
        if (LimboCathedral.covers(dx, dz)) {
            LimboCathedral.column(dx, dz, w);
        }
        halo(r, ang, PLATFORM_Y + 330, 80.0, 3.0, w);
    }

    /** The inverted stepped ziggurat under the platform, hollow inside, with a pillared hall. */
    private static void undercarriage(int dx, int dz, double r, Writer w) {
        int k = (int) ((PLATFORM_R - r) / STEP_WIDTH);
        int bottom = PLATFORM_Y - 4 - k * STEP_DROP;
        double fromEdge = (PLATFORM_R - STEP_WIDTH * k) - r;
        int shellTop = fromEdge < 3 ? bottom + STEP_DROP + 4 : bottom + 4;
        for (int y = bottom; y <= Math.min(shellTop, PLATFORM_Y - 9); y++) {
            boolean trim = y == bottom && k % 3 == 0 && ((int) r) % 6 == 0;
            w.set(y, trim ? GREEN_LIGHT : (y == bottom ? BLACK_BRICKS : DEEP_BRICKS));
        }
        // hanging lamps under the deepest steps
        if (k > 6 && Math.floorMod(dx, 24) == 0 && Math.floorMod(dz, 24) == 0) {
            for (int y = bottom - 6; y < bottom; y++) {
                w.set(y, y == bottom - 6 ? PURPLE_LIGHT : Blocks.CHAIN.defaultBlockState());
            }
        }
        // undercroft: walls/ceiling slab with a pillar grid inside
        boolean pillar = Math.floorMod(dx, 16) < 3 && Math.floorMod(dz, 16) < 3;
        boolean rim = r > PLATFORM_R - 4;
        for (int y = PLATFORM_Y - 8; y < PLATFORM_Y; y++) {
            boolean slab = y >= PLATFORM_Y - 2 || y == PLATFORM_Y - 8;
            if (slab || pillar || rim) {
                boolean lamp = pillar && y == PLATFORM_Y - 4 && Math.floorMod(dx, 16) == 1 && Math.floorMod(dz, 16) == 1;
                w.set(y, lamp ? GREEN_LIGHT : (slab ? DEEP_BRICKS : POLISHED_DEEP));
            }
        }
    }

    /** Floor: tiles, concentric purpur rings, 8 radial spokes with green lamps. */
    private static void floor(int dx, int dz, double r, double ang, Writer w) {
        BlockState s = TILES;
        if (((int) r) % 24 < 2) {
            s = PURPUR;
        }
        double sector = Math.PI / 4.0;
        double a = ang - Math.round(ang / sector) * sector;
        double perp = Math.abs(Math.sin(a) * r);
        if (perp < 2.5 && r > 48) {
            s = ((int) r) % 12 == 0 ? GREEN_LIGHT : BLACK_BRICKS;
        }
        w.set(PLATFORM_Y, s);
    }

    /** Outer wall with crenellations and 16 towers; inner wall with gates on the spokes. */
    private static void walls(int dx, int dz, double r, double ang, Writer w) {
        if (r >= PLATFORM_R - 8) {
            int top = PLATFORM_Y + 31;
            for (int y = PLATFORM_Y + 1; y <= top; y++) {
                w.set(y, y % 10 == 0 ? PURPUR : BLACK_BRICKS);
            }
            if (((int) (ang * PLATFORM_R / 2.0)) % 4 < 2) {
                w.set(top + 1, BLACK_BRICKS);
            }
        }
        for (int i = 0; i < 16; i++) {
            double ta = i * Math.PI / 8.0;
            double tx = Math.cos(ta) * (PLATFORM_R - 4);
            double tz = Math.sin(ta) * (PLATFORM_R - 4);
            double d = Math.hypot(dx - tx, dz - tz);
            if (d <= 9.0) {
                tower(d, 9.0, 7.0, PLATFORM_Y + 1, PLATFORM_Y + 76, 25, PURPLE_LIGHT, w);
            }
        }
    }

    /** A round tower: shell, floors, windows, then a conical roof. */
    private static void tower(double d, double radius, double inner, int from, int to, int roof, BlockState lamp, Writer w) {
        for (int y = from; y <= to; y++) {
            boolean shell = d >= inner;
            boolean floor = (y - from) % 20 == 0;
            if (shell) {
                boolean window = (y - from) % 20 > 6 && (y - from) % 20 < 13 && ((int) (d * 7 + y)) % 5 == 0;
                w.set(y, window ? GLASS : BLACK_BRICKS);
            } else if (floor) {
                w.set(y, d < 2 ? lamp : DEEP_BRICKS);
            }
        }
        for (int y = to + 1; y <= to + roof; y++) {
            double rr = radius * (1.0 - (double) (y - to) / roof);
            if (d <= rr) {
                w.set(y, d > rr - 1.5 ? OBSIDIAN : (y == to + 1 ? PURPUR : AIR));
            }
        }
    }

    /** A floating torus around the spire. */
    private static void halo(double r, double ang, int yc, double ringR, double tube, Writer w) {
        double dr = Math.abs(r - ringR);
        if (dr > tube) {
            return;
        }
        int h = (int) Math.round(Math.sqrt(tube * tube - dr * dr));
        boolean lamp = ((int) Math.floor((ang + Math.PI) / (Math.PI / 12.0))) % 3 == 0;
        for (int y = yc - h; y <= yc + h; y++) {
            w.set(y, lamp && dr < 1.0 ? PURPLE_LIGHT : CRYING);
        }
    }

    // ------------------------------------------------------------------ islands

    /** Stable satellites relative to each home, rather than distant world-grid coincidences. */
    public static net.minecraft.core.BlockPos islandAnchor(long[] home, int index) {
        var b = LimboStructures.bounds((int) home[0], (int) home[1]);
        int west = b.minX() - 60, east = b.maxX() + 60;
        int north = b.minZ() - 60, south = b.maxZ() + 60;
        int x = (int) home[0], z = (int) home[1];
        return switch (Math.floorMod(index, 8)) {
            case 0 -> new net.minecraft.core.BlockPos(x - 120, 72, north);
            case 1 -> new net.minecraft.core.BlockPos(east, 112, z - 120);
            case 2 -> new net.minecraft.core.BlockPos(x + 110, 48, south);
            case 3 -> new net.minecraft.core.BlockPos(west, 96, z + 100);
            case 4 -> new net.minecraft.core.BlockPos(x + 150, 166, north - 85);
            case 5 -> new net.minecraft.core.BlockPos(east + 100, -24, z + 150);
            case 6 -> new net.minecraft.core.BlockPos(x - 180, 138, south + 100);
            default -> new net.minecraft.core.BlockPos(west - 90, 24, z - 180);
        };
    }

    private static boolean nearbyIslands(int x, int z, List<long[]> origins, Writer w) {
        for (long[] home : origins) for (int i = 0; i < 8; i++) {
            var anchor = islandAnchor(home, i);
            int lx = x - anchor.getX(), lz = z - anchor.getZ();
            int radius = 30 + (i % 3) * 7;
            if (Math.abs(lx) > radius + 3 || Math.abs(lz) > radius + 3) continue;
            double d = Math.hypot(lx, lz * 1.12);
            long salt = hash(i, (int) home[0] ^ (int) home[1]);
            double edge = radius + noise2(x * .12, z * .12, salt) * 3;
            if (d > edge) continue;
            double fraction = Math.max(0, 1 - d / edge);
            int top = anchor.getY() + (int)(fraction * 5 + noise2(x*.08,z*.08,salt)*2);
            int bottom = anchor.getY() - 3 - (int)(Math.pow(fraction,.7) * (30 + i * 3));
            BlockState surface = i % 3 == 0 ? MOSS : i % 3 == 1 ? CALCITE : PURPUR;
            for (int y = bottom; y <= top; y++) w.set(y, y == top ? surface : (i % 3 == 0 ? BLACKSTONE : TUFF));
            ruin(lx, lz, radius, top, salt, CRACKED, w);
            return true;
        }
        return false;
    }

    private static void islands(int x, int z, List<long[]> origins, Writer w) {
        int cx = Math.floorDiv(x, ISLAND_CELL);
        int cz = Math.floorDiv(z, ISLAND_CELL);
        long h = hash(cx, cz);
        if (Math.floorMod(h, 100) >= 55) {
            return;
        }
        int icx = cx * ISLAND_CELL + 40 + (int) Math.floorMod(h >>> 8, 80);
        int icz = cz * ISLAND_CELL + 40 + (int) Math.floorMod(h >>> 16, 80);
        for (long[] o : origins) {
            long ddx = icx - o[0], ddz = icz - o[1];
            if (CITADEL_ENABLED ? Math.hypot(ddx, ddz) < PLATFORM_R + 150
                    : Math.hypot(ddx, ddz) < 260 || touchesHome(ddx, ddz, 40)) {
                return;
            }
        }
        int iy = -150 + (int) Math.floorMod(h >>> 24, 550);
        int radius = 10 + (int) Math.floorMod(h >>> 34, 26);
        double d = Math.hypot(x - icx, z - icz);
        if (d > radius) {
            return;
        }
        int palette = (int) Math.floorMod(h >>> 40, 3);
        BlockState surface = palette == 0 ? CALCITE : palette == 1 ? MOSS : PURPUR;
        BlockState body = palette == 0 ? TUFF : palette == 1 ? BLACKSTONE : END_STONE;
        double wobble = noise2(x * 0.15, z * 0.15, h);
        int top = iy + (int) (Math.sqrt(radius * radius - d * d) * 0.25 + wobble * 1.5);
        int bottom = iy - (int) ((radius - d) * 1.3 + wobble * 3.0) - 1;
        for (int y = bottom; y <= top; y++) {
            w.set(y, y == top ? surface : body);
        }
        ruin(x - icx, z - icz, radius, top, h, palette == 2 ? END_BRICKS : CRACKED, w);
    }

    /** Whether a square of half-size r around (dx, dz) reaches the home's reserved area. */
    private static boolean touchesHome(long dx, long dz, int r) {
        return LimboStructures.reserves(dx, dz) || LimboStructures.reserves(dx - r, dz - r)
                || LimboStructures.reserves(dx + r, dz - r) || LimboStructures.reserves(dx - r, dz + r)
                || LimboStructures.reserves(dx + r, dz + r);
    }

    /** One of a few ruin types standing on an island. */
    private static void ruin(int lx, int lz, int radius, int top, long h, BlockState stone, Writer w) {
        int type = (int) Math.floorMod(h >>> 46, 5);
        switch (type) {
            case 0 -> { // broken ring of pillars
                for (int j = 0; j < 6; j++) {
                    double a = j * Math.PI / 3.0 + (h & 7);
                    int px = (int) Math.round(Math.cos(a) * radius * 0.55);
                    int pz = (int) Math.round(Math.sin(a) * radius * 0.55);
                    if (lx >= px && lx <= px + 1 && lz >= pz && lz <= pz + 1) {
                        int height = 4 + (int) Math.floorMod(hash(j, (int) h), 10);
                        for (int y = top + 1; y <= top + height; y++) {
                            w.set(y, stone);
                        }
                    }
                }
            }
            case 1 -> { // obelisk
                int ox = Math.abs(lx);
                int oz = Math.abs(lz);
                if (ox <= 2 && oz <= 2) {
                    for (int y = top + 1; y <= top + 26; y++) {
                        int taper = (y - top) / 10;
                        if (ox <= 2 - taper && oz <= 2 - taper) {
                            w.set(y, y >= top + 24 ? GREEN_LIGHT : POLISHED_DEEP);
                        }
                    }
                }
            }
            case 2 -> { // gate: two pillars and a lintel
                int half = Math.max(3, radius / 3);
                boolean leftPillar = Math.abs(lx + half) <= 1 && Math.abs(lz) <= 1;
                boolean rightPillar = Math.abs(lx - half) <= 1 && Math.abs(lz) <= 1;
                if (leftPillar || rightPillar) {
                    for (int y = top + 1; y <= top + 12; y++) {
                        w.set(y, stone);
                    }
                }
                if (Math.abs(lx) <= half + 1 && Math.abs(lz) <= 1) {
                    w.set(top + 13, BLACK_BRICKS);
                    w.set(top + 14, lx == 0 ? PURPLE_LIGHT : BLACK_BRICKS);
                }
            }
            case 3 -> { // crystal cluster
                double d = Math.hypot(lx, lz);
                if (d < radius * 0.5) {
                    long c = hash(lx, lz ^ (int) h);
                    if (Math.floorMod(c, 7) == 0) {
                        int height = 2 + (int) Math.floorMod(c >>> 8, 7);
                        for (int y = top + 1; y <= top + height; y++) {
                            w.set(y, AMETHYST);
                        }
                    }
                }
            }
            default -> {
            }
        }
    }

    private static long hash(int a, int b) {
        long h = SEED ^ (a * 0x9E3779B97F4A7C15L) ^ (b * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    /** Smooth-ish value noise in [-1, 1]. */
    private static double noise2(double x, double z, long salt) {
        int x0 = Mth.floor(x);
        int z0 = Mth.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double a = val(x0, z0, salt);
        double b = val(x0 + 1, z0, salt);
        double c = val(x0, z0 + 1, salt);
        double d = val(x0 + 1, z0 + 1, salt);
        double ux = fx * fx * (3 - 2 * fx);
        double uz = fz * fz * (3 - 2 * fz);
        return Mth.lerp(uz, Mth.lerp(ux, a, b), Mth.lerp(ux, c, d));
    }

    private static double val(int x, int z, long salt) {
        return (Math.floorMod(hash(x ^ (int) salt, z), 2001) - 1000) / 1000.0;
    }
}
