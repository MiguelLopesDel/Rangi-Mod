package io.github.miguellopesdel.rangi.arms;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * A whole mountain, as the arms take it: every column of ground that rises above the land about it
 * and hangs together with the one aimed at, each from just above the bedrock to its top. Found from
 * the world as it stands, the same way on the server and on every client that has it loaded (so the
 * clients need only be told where it was taken, not what it is made of: they see it for themselves).
 */
public final class Mountain {
    /** How far from where it is aimed at a mountain may reach (blocks). */
    public static final int REACH = 192;
    /** How far the land may rise again, going down a mountain, before it is the next one's (blocks, at the least). */
    static final int RISE = 10;
    /** How much of its height above the land about it a mountain is taken down to (the rest is its foot in the plain). */
    static final double FOOT = 0.9;
    /** How far about each column the ground is averaged over before its lie is read (blocks each way). */
    static final int SMOOTH = 6;

    /**
     * The ground averaged over a square so many blocks each way about each column (unknown columns left
     * out of it, and left unknown), by running sums: as quick for a wide square as for a narrow one.
     */
    static double[] smooth(double[] h, int side, int r) {
        double[] rows = new double[h.length], out = new double[h.length];
        int[] rowCount = new int[h.length];
        for (int i = 0; i < side; i++) {
            double sum = 0;
            int n = 0;
            for (int j = -r; j < side; j++) {
                int add = j + r, drop = j - r - 1;
                if (add < side && !Double.isNaN(h[i * side + add])) { sum += h[i * side + add]; n++; }
                if (drop >= 0 && !Double.isNaN(h[i * side + drop])) { sum -= h[i * side + drop]; n--; }
                if (j >= 0) { rows[i * side + j] = sum; rowCount[i * side + j] = n; }
            }
        }
        for (int j = 0; j < side; j++) {
            double sum = 0;
            int n = 0;
            for (int i = -r; i < side; i++) {
                int add = i + r, drop = i - r - 1;
                if (add < side) { sum += rows[add * side + j]; n += rowCount[add * side + j]; }
                if (drop >= 0) { sum -= rows[drop * side + j]; n -= rowCount[drop * side + j]; }
                if (i >= 0) {
                    int c = i * side + j;
                    out[c] = Double.isNaN(h[c]) || n == 0 ? Double.NaN : sum / n;
                }
            }
        }
        return out;
    }

    static double[] smooth(int[] ground, int side, int r) {
        double[] h = new double[ground.length];
        for (int c = 0; c < h.length; c++) h[c] = ground[c] == Integer.MIN_VALUE ? Double.NaN : ground[c];
        return smooth(h, side, r);
    }
    /** How many cells the coarse copy of it the hands hold is across, at most. */
    static final int PROXY = 40;

    /** The column aimed at; the lowest its columns start; the highest any reaches. */
    public final int ox, oz, base, top;
    private final int side;
    /** For each column of the square about the aimed one, the lowest and highest block taken (lo > hi: none). */
    private final int[] lo, hi;
    public final int columns;
    public final int minX, maxX, minZ, maxZ;
    /** About how heavy it is (kg). */
    public final double mass;

    private Mountain(int ox, int oz, int side, int[] lo, int[] hi, LevelReader level) {
        this.ox = ox;
        this.oz = oz;
        this.side = side;
        this.lo = lo;
        this.hi = hi;
        int n = 0, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        int ax = Integer.MAX_VALUE, bx = Integer.MIN_VALUE, az = Integer.MAX_VALUE, bz = Integer.MIN_VALUE;
        double tonnes = 0;
        for (int i = 0; i < lo.length; i++) {
            if (lo[i] > hi[i]) continue;
            n++;
            int x = ox + i / side - REACH, z = oz + i % side - REACH;
            low = Math.min(low, lo[i]);
            high = Math.max(high, hi[i]);
            ax = Math.min(ax, x); bx = Math.max(bx, x);
            az = Math.min(az, z); bz = Math.max(bz, z);
            // (weighed as ground mostly is, by how tall each column is: no block of its millions read for it)
            tonnes += (hi[i] - lo[i] + 1) * 2.0;
        }
        this.columns = n;
        this.base = low;
        this.top = high;
        this.minX = ax; this.maxX = bx; this.minZ = az; this.maxZ = bz;
        this.mass = Math.max(1000, tonnes * 1000);
    }

    /** A mountain as it was found elsewhere (its columns, as `columnList` gives them), about a column. */
    public static Mountain of(int ox, int oz, int[] columns) {
        int side = 2 * REACH + 1;
        int[] lo = new int[side * side], hi = new int[side * side];
        Arrays.fill(lo, 1);
        Arrays.fill(hi, 0);
        for (int c = 0; c + 3 < columns.length; c += 4) {
            int i = columns[c] - ox + REACH, j = columns[c + 1] - oz + REACH;
            if (i < 0 || j < 0 || i >= side || j >= side) continue;
            lo[i * side + j] = columns[c + 2];
            hi[i * side + j] = columns[c + 3];
        }
        return new Mountain(ox, oz, side, lo, hi, null);
    }

    /** Whether nothing was found. */
    public boolean empty() {
        return columns == 0;
    }

    private int index(int x, int z) {
        int i = x - ox + REACH, j = z - oz + REACH;
        return i < 0 || j < 0 || i >= side || j >= side ? -1 : i * side + j;
    }

    /** The lowest block taken in a column (Integer.MIN_VALUE: the column is not part of it). */
    public int low(int x, int z) {
        int i = index(x, z);
        return i < 0 || lo[i] > hi[i] ? Integer.MIN_VALUE : lo[i];
    }

    /** The highest block taken in a column (Integer.MIN_VALUE: the column is not part of it). */
    public int high(int x, int z) {
        int i = index(x, z);
        return i < 0 || lo[i] > hi[i] ? Integer.MIN_VALUE : hi[i];
    }

    /** Whether a block is part of it (by its column and height; what is air there is air all the same). */
    public boolean has(int x, int y, int z) {
        int i = index(x, z);
        return i >= 0 && lo[i] <= hi[i] && y >= lo[i] && y <= hi[i];
    }

    /** Every column of it: x, z, low, high, four ints to a column. */
    public int[] columnList() {
        IntArrayList out = new IntArrayList(columns * 4);
        for (int i = 0; i < lo.length; i++) {
            if (lo[i] > hi[i]) continue;
            out.add(ox + i / side - REACH);
            out.add(oz + i % side - REACH);
            out.add(lo[i]);
            out.add(hi[i]);
        }
        return out.toIntArray();
    }

    /** Where it stands in the world: the bottom middle block it is laid out about (its origin). */
    public BlockPos origin() {
        return new BlockPos((minX + maxX) >> 1, base, (minZ + maxZ) >> 1);
    }

    /** How many blocks across a cell of the coarse copy of it is. */
    public int cell() {
        int span = Math.max(Math.max(maxX - minX + 1, maxZ - minZ + 1), top - base + 1);
        return Math.max(1, (int) Math.ceil(span / (double) PROXY));
    }

    /**
     * The coarse copy of it the hands take hold of: cells of `cell()` blocks a side, each full where the
     * column through its middle is part of the mountain at its middle height; as packed positions about
     * the origin, in cells.
     */
    public long[] proxy() {
        int k = cell();
        BlockPos origin = origin();
        it.unimi.dsi.fastutil.longs.LongArrayList out = new it.unimi.dsi.fastutil.longs.LongArrayList();
        int half = k / 2;
        for (int cx = Math.floorDiv(minX - origin.getX(), k); cx * k + origin.getX() <= maxX; cx++)
            for (int cz = Math.floorDiv(minZ - origin.getZ(), k); cz * k + origin.getZ() <= maxZ; cz++) {
                int x = origin.getX() + cx * k + half, z = origin.getZ() + cz * k + half;
                int a = low(x, z), b = high(x, z);
                if (a == Integer.MIN_VALUE) continue;
                for (int cy = 0; base + cy * k <= top; cy++) {
                    int y = base + cy * k + half;
                    if (y >= a && y <= b) out.add(BlockPos.asLong(cx, cy, cz));
                }
            }
        return out.toLongArray();
    }

    // ------------------------------------------------------------------ finding it

    /** The ground as finding a mountain needs it, column by column. */
    public interface Ground {
        /** Whether the column is loaded (known) at all. */
        boolean known(int x, int z);
        /** How high the ground itself is (its highest block, leaves, plants and liquids aside). */
        int ground(int x, int z);
        /** Its highest block of all (trees and all). */
        int top(int x, int z);
        /** Its lowest block that can be broken (just above the bedrock). */
        int bottom(int x, int z);
        /** What stands highest in it: the ground itself (0), a tree (1), or something built (2). */
        default int kind(int x, int z) {
            return GROUND;
        }
        /** How high the land itself is under whatever stands on it (trees and buildings looked through). */
        default int soil(int x, int z) {
            return ground(x, z);
        }
    }

    /** What a column is crowned with, or what is aimed at: the ground, a tree, something built. */
    public static final int GROUND = 0, TREE = 1, BUILT = 2;

    /** What a block is, as finding what to take tells things apart. */
    public static int kind(BlockState s) {
        if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES)) return TREE;
        return Legion.built(s) ? BUILT : GROUND;
    }

    /**
     * The mountain a block is part of, or an empty one if it stands on no high ground. The ground about
     * it is read from the heightmap both sides have (the highest blocking block, then down past leaves,
     * plants and liquids to the ground itself); its base is how high the land about it lies (low ground
     * of the circle about it); the mountain is every column joined to the aimed one standing well above that.
     */
    public static Mountain find(LevelReader level, BlockPos at) {
        return find(level, at, true);
    }

    /** The same; weighed only if asked (the clients need not know what it weighs). */
    public static Mountain find(LevelReader level, BlockPos at, boolean weigh) {
        int min = level.getMinBuildHeight();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        Ground ground = new Ground() {
            @Override public boolean known(int x, int z) {
                return level.hasChunk(x >> 4, z >> 4);
            }
            @Override public int ground(int x, int z) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                for (int k = 0; k < 48 && y > min; k++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (!s.isAir() && !s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS) && !(s.getBlock() instanceof LiquidBlock) && !s.canBeReplaced()) break;
                    y--;
                }
                return y;
            }
            @Override public int kind(int x, int z) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                int k = Mountain.kind(level.getBlockState(p.set(x, y, z)));
                if (k != GROUND) return k;
                // (a floor laid on the ground, open to the sky)
                return Mountain.kind(level.getBlockState(p.set(x, ground(x, z), z))) == BUILT ? BUILT : GROUND;
            }
            @Override public int soil(int x, int z) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                for (int k = 0; k < 96 && y > min; k++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (!s.isAir() && !(s.getBlock() instanceof LiquidBlock) && !s.canBeReplaced() && Mountain.kind(s) == GROUND) break;
                    y--;
                }
                return y;
            }
            @Override public int top(int x, int z) {
                return level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
            }
            @Override public int bottom(int x, int z) {
                int bottom = min;
                for (int y = min; y < min + 8; y++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (s.getDestroySpeed(level, p) < 0) bottom = y + 1;
                }
                return bottom;
            }
        };
        return find(ground, at.getX(), at.getZ(), weigh ? level : null, kind(level.getBlockState(at)));
    }

    /** The mountain about a column (a whole mountain of the ground: see the kinds below for the others). */
    public static Mountain find(Ground g, int ax, int az, LevelReader level) {
        return find(g, ax, az, level, GROUND);
    }

    /**
     * What is taken about a column, by what was aimed at: a tree, the whole wood it stands in (with the
     * ground under it, roots and all); something built, the whole of what is built there (with its
     * footing); the ground, the whole mountain it rises in.
     */
    public static Mountain find(Ground g, int ax, int az, LevelReader level, int aimed) {
        if (aimed == TREE) return gather(g, ax, az, TREE, WOOD_GAP, 3);
        if (aimed == BUILT) return gather(g, ax, az, BUILT, BUILT_GAP, 2);
        return mountain(g, ax, az, level);
    }

    /** How far apart trees may stand and still be one wood; buildings, and still be one place (blocks). */
    static final int WOOD_GAP = 3, BUILT_GAP = 4;

    /**
     * Everything of a kind about a column that hangs together (trees in a wood, the buildings of a place),
     * gaps between them closed (so a wood is taken with the ground between its trees, a place with its
     * yards and paths): the columns of that kind, spread by `gap` each way, the spread joined to the aimed
     * column, and that drawn back in by `gap` again (so the edge of it is where the trees end, not `gap`
     * past them); each column from `under` blocks down into the land itself to its top.
     */
    static Mountain gather(Ground g, int ax, int az, int kind, int gap, int under) {
        int side = 2 * REACH + 1;
        boolean[] mark = new boolean[side * side], known = new boolean[side * side];
        for (int i = 0; i < side; i++)
            for (int j = 0; j < side; j++) {
                int dx = i - REACH, dz = j - REACH;
                if (dx * dx + dz * dz > REACH * REACH) continue;
                int x = ax + dx, z = az + dz;
                if (!g.known(x, z)) continue;
                known[i * side + j] = true;
                mark[i * side + j] = g.kind(x, z) == kind;
            }
        int[] lo = new int[side * side], hi = new int[side * side];
        Arrays.fill(lo, 1);
        Arrays.fill(hi, 0);
        // spread (a square `gap` each way about every marked column), by running counts
        boolean[] spread = dilate(mark, side, gap);
        // the spread joined to the aimed column (or the nearest marked column to it, a few blocks off)
        int start = -1;
        for (int r = 0; r <= gap + 2 && start < 0; r++)
            for (int dx = -r; dx <= r && start < 0; dx++)
                for (int dz = -r; dz <= r && start < 0; dz++) {
                    int c = (REACH + dx) * side + REACH + dz;
                    if (mark[c]) start = c;
                }
        if (start < 0) return new Mountain(ax, az, side, lo, hi, null);
        boolean[] joined = new boolean[side * side];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        joined[start] = true;
        queue.add(start);
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int c = queue.poll();
            int i = c / side, j = c % side;
            for (int[] w : ways) {
                int a = i + w[0], b = j + w[1];
                if (a < 0 || b < 0 || a >= side || b >= side) continue;
                int n = a * side + b;
                if (joined[n] || !spread[n] || !known[n]) continue;
                joined[n] = true;
                queue.add(n);
            }
        }
        // its holes filled (a clearing in the wood, a yard among the buildings: whatever it closes round,
        // not reached from beyond it, is part of it)
        boolean[] beyond = new boolean[side * side];
        ArrayDeque<Integer> out = new ArrayDeque<>();
        for (int i = 0; i < side; i++)
            for (int j = 0; j < side; j++)
                if ((i == 0 || j == 0 || i == side - 1 || j == side - 1) && !joined[i * side + j]) {
                    beyond[i * side + j] = true;
                    out.add(i * side + j);
                }
        while (!out.isEmpty()) {
            int c = out.poll();
            int i = c / side, j = c % side;
            for (int[] w : ways) {
                int a = i + w[0], b = j + w[1];
                if (a < 0 || b < 0 || a >= side || b >= side) continue;
                int n = a * side + b;
                if (beyond[n] || joined[n]) continue;
                beyond[n] = true;
                out.add(n);
            }
        }
        for (int c = 0; c < joined.length; c++) if (!beyond[c] && known[c]) joined[c] = true;
        // drawn back in (what is left joined after a shrink of `gap`), keeping every column of the kind itself
        boolean[] outside = new boolean[side * side];
        for (int c = 0; c < outside.length; c++) outside[c] = !joined[c];
        boolean[] near = dilate(outside, side, gap);
        for (int c = 0; c < joined.length; c++) {
            if (!joined[c] || near[c] && !mark[c] || !known[c]) continue;
            int x = ax + c / side - REACH, z = az + c % side - REACH;
            int bottom = g.bottom(x, z), top = g.top(x, z), floor = Math.max(bottom, g.soil(x, z) - under);
            if (top < floor) continue;
            lo[c] = floor;
            hi[c] = top;
        }
        return new Mountain(ax, az, side, lo, hi, null);
    }

    /** Every cell within `r` each way (a square) of a set one, by running counts along rows then columns. */
    static boolean[] dilate(boolean[] set, int side, int r) {
        int[] rows = new int[set.length];
        for (int i = 0; i < side; i++) {
            int count = 0;
            for (int j = -r; j < side; j++) {
                int add = j + r, drop = j - r - 1;
                if (add < side && set[i * side + add]) count++;
                if (drop >= 0 && set[i * side + drop]) count--;
                if (j >= 0) rows[i * side + j] = count;
            }
        }
        boolean[] out = new boolean[set.length];
        for (int j = 0; j < side; j++) {
            int count = 0;
            for (int i = -r; i < side; i++) {
                int add = i + r, drop = i - r - 1;
                if (add < side) count += rows[add * side + j];
                if (drop >= 0) count -= rows[drop * side + j];
                if (i >= 0) out[i * side + j] = count > 0;
            }
        }
        return out;
    }

    /** The mountain about a column, from the ground as given (weighed from `level`, if given one). */
    static Mountain mountain(Ground g, int ax, int az, LevelReader level) {
        int side = 2 * REACH + 1;
        int[] ground = new int[side * side];
        Arrays.fill(ground, Integer.MIN_VALUE);
        IntArrayList heights = new IntArrayList();
        for (int i = 0; i < side; i++)
            for (int j = 0; j < side; j++) {
                int dx = i - REACH, dz = j - REACH;
                if (dx * dx + dz * dz > REACH * REACH) continue;
                int x = ax + dx, z = az + dz;
                if (!g.known(x, z)) continue;
                int y = g.ground(x, z);
                ground[i * side + j] = y;
                heights.add(y);
            }
        int[] lo = new int[side * side], hi = new int[side * side];
        Arrays.fill(lo, 1);
        Arrays.fill(hi, 0);
        int start = REACH * side + REACH;
        if (heights.isEmpty() || ground[start] == Integer.MIN_VALUE) return new Mountain(ax, az, side, lo, hi, null);
        int[] sorted = heights.toIntArray();
        Arrays.sort(sorted);
        int base = sorted[sorted.length / 5];
        // (aimed at the low land itself, there is no mountain: else every column of it would stand "above" it)
        int above = base + 4;
        if (ground[start] < above) return new Mountain(ax, az, side, lo, hi, null);
        // the ground smoothed (two passes of an average over some thirteen blocks about each column): crags,
        // ledges and the steps of a rough mountainside are no cols, only the lie of the land is looked at
        double[] smooth = smooth(ground, side, SMOOTH);
        smooth = smooth(smooth, side, SMOOTH);
        // up from where it was aimed at to the top of that rise (always to the highest of the columns about)
        int peak = start;
        int[][] round = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (boolean climbing = true; climbing; ) {
            climbing = false;
            int i = peak / side, j = peak % side, best = peak;
            for (int[] w : round) {
                int a = i + w[0], b = j + w[1];
                if (a < 0 || b < 0 || a >= side || b >= side) continue;
                int n = a * side + b;
                if (ground[n] != Integer.MIN_VALUE && smooth[n] > smooth[best]) best = n;
            }
            if (best != peak) {
                peak = best;
                climbing = true;
            }
        }
        // then down from its top, the highest of what borders it first (as water rising would cover it, from
        // the top down), until the land rises again well past where it had come down to: the col where this
        // mountain ends and the next begins (well past: by a share of how high it stands, so its own ridges on
        // the way down are not taken for one); or until only the low land about it is left
        double rise = Math.max(RISE, 0.25 * (smooth[peak] - base));
        // and no lower than its foot: the low land about it, however much there is of it and however it rolls,
        // is not the mountain (its foot as the last of its height above the land about it)
        double foot = Math.max(above, smooth[peak] - FOOT * (smooth[peak] - base));
        boolean[] in = new boolean[side * side];
        java.util.PriorityQueue<double[]> frontier = new java.util.PriorityQueue<>((u, v) -> Double.compare(v[1], u[1]));
        boolean[] queued = new boolean[side * side];
        frontier.add(new double[]{peak, smooth[peak]});
        queued[peak] = true;
        double lowest = smooth[peak];
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!frontier.isEmpty()) {
            double[] next = frontier.poll();
            int c = (int) next[0];
            double h = next[1];
            if (h < foot) break;
            if (h > lowest + rise) break;
            lowest = Math.min(lowest, h);
            in[c] = true;
            int i = c / side, j = c % side;
            for (int[] w : ways) {
                int a = i + w[0], b = j + w[1];
                if (a < 0 || b < 0 || a >= side || b >= side) continue;
                int n = a * side + b;
                if (queued[n] || ground[n] == Integer.MIN_VALUE) continue;
                queued[n] = true;
                frontier.add(new double[]{n, smooth[n]});
            }
        }
        for (int c = 0; c < in.length; c++) {
            if (!in[c]) continue;
            int x = ax + c / side - REACH, z = az + c % side - REACH;
            // from just above the bedrock (what cannot be broken at the bottom of the world stays)
            int bottom = g.bottom(x, z), topmost = g.top(x, z);
            if (topmost < bottom) continue;
            lo[c] = bottom;
            hi[c] = topmost;
        }
        return new Mountain(ax, az, side, lo, hi, level);
    }
}
