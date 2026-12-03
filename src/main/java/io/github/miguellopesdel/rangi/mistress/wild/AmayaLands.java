package io.github.miguellopesdel.rangi.mistress.wild;

/**
 * Where Amaya's land lies in a world. The overworld is cut into square cells; each cell holds one land, a rough disc
 * around a point the world seed picks, so on average there is one land per circle of {@link #MEAN_RADIUS} blocks.
 * The point is the first of a few seeded candidates that stands on dry ground (asked of the world's own generation
 * through {@link Ground}), so a land does not drown in the sea. Pure arithmetic otherwise: the same seed and the same
 * ground always give the same lands, on any thread.
 */
public final class AmayaLands {
    /** One land per circle of this radius, on average (the user's choice: 100 000 blocks). */
    static final double MEAN_RADIUS = 100_000;
    /** The side of a cell holding one land: its area equals that circle's. */
    static final long CELL = Math.round(Math.sqrt(Math.PI) * MEAN_RADIUS);
    /** The land's radius before its edge is roughened, and how far the edge wanders in or out (a fraction). */
    static final double RADIUS = 700, ROUGHNESS = 0.22;
    /** The land never comes closer than this to its cell's edge, so a point only ever needs its own cell. */
    static final double MARGIN = RADIUS * (1 + ROUGHNESS) + 64;
    /** How many places are tried for a land's centre, and how much of the ground around it must be dry. */
    static final int CANDIDATES = 24, RING = 8, DRY_NEEDED = 7;

    private AmayaLands() {
    }

    /** Whether a block column is dry land as the world generates it (no sea, river or shore). */
    @FunctionalInterface
    public interface Ground {
        boolean dry(long x, long z);

        /** Any ground at all: the first candidate wins (no world to ask). */
        Ground ANY = (x, z) -> true;
    }

    /** A land's centre, in blocks. */
    public record Site(long x, long z) {
        public double distance(double px, double pz) {
            return Math.hypot(px - x, pz - z);
        }
    }

    /** Where each cell's land is; {@link Lands} computes, a cache may sit in front of it. */
    @FunctionalInterface
    public interface Sites {
        Site at(long cellX, long cellZ);
    }

    public static long cell(double coordinate) {
        return Math.floorDiv((long) Math.floor(coordinate), CELL);
    }

    /** The land of a cell: the first candidate whose centre and most of its surroundings are dry. */
    public static Site site(long seed, long cellX, long cellZ, Ground ground) {
        long h = mix(seed ^ mix(cellX * 0x9E3779B97F4A7C15L + cellZ));
        Site first = null;
        for (int i = 0; i < CANDIDATES; i++) {
            Site candidate = candidate(cellX, cellZ, h);
            h = mix(h + 0x632BE59BD9B4E019L);
            if (first == null) first = candidate;
            if (dryAround(candidate, ground)) return candidate;
        }
        return first;
    }

    private static Site candidate(long cellX, long cellZ, long h) {
        double span = CELL - 2 * MARGIN;
        double fx = (h >>> 11) * 0x1.0p-53, fz = (mix(h) >>> 11) * 0x1.0p-53;
        return new Site(Math.round(cellX * CELL + MARGIN + fx * span), Math.round(cellZ * CELL + MARGIN + fz * span));
    }

    private static boolean dryAround(Site s, Ground ground) {
        if (!ground.dry(s.x(), s.z())) return false;
        int dry = 0;
        for (int i = 0; i < RING; i++) {
            double a = Math.PI * 2 * i / RING, r = RADIUS * 0.75;
            if (ground.dry(Math.round(s.x() + Math.cos(a) * r), Math.round(s.z() + Math.sin(a) * r))) dry++;
        }
        return dry >= DRY_NEEDED;
    }

    /** Lands of one seed over one ground. */
    public record Lands(long seed, Ground ground) implements Sites {
        @Override
        public Site at(long cellX, long cellZ) {
            return site(seed, cellX, cellZ, ground);
        }
    }

    /** The land of the cell holding this block. */
    public static Site siteNear(Sites sites, double x, double z) {
        return sites.at(cell(x), cell(z));
    }

    /** Whether this block column lies inside a land. */
    public static boolean inside(long seed, Sites sites, double x, double z) {
        Site site = siteNear(sites, x, z);
        double dx = x - site.x(), dz = z - site.z();
        double d2 = dx * dx + dz * dz, far = RADIUS * (1 + ROUGHNESS);
        if (d2 > far * far) return false;
        return Math.sqrt(d2) <= edge(seed, site, Math.atan2(dz, dx));
    }

    /** The land's radius at this angle: a few slow waves around the circle, so it reads as a region, not a coin. */
    static double edge(long seed, Site site, double angle) {
        long h = mix(seed ^ site.x() * 31 ^ site.z());
        double wave = 0;
        double[] weights = {0.55, 0.3, 0.15};
        int[] frequencies = {2, 5, 11};
        for (int i = 0; i < 3; i++) {
            h = mix(h);
            double phase = (h >>> 11) * 0x1.0p-53 * Math.PI * 2;
            wave += weights[i] * Math.sin(frequencies[i] * angle + phase);
        }
        return RADIUS * (1 + ROUGHNESS * wave);
    }

    /** The nearest land to a point, looking through the surrounding cells. */
    public static Site nearest(Sites sites, double x, double z) {
        long cx = cell(x), cz = cell(z);
        Site best = null;
        double bestDistance = Double.MAX_VALUE;
        for (long i = cx - 1; i <= cx + 1; i++) {
            for (long j = cz - 1; j <= cz + 1; j++) {
                Site s = sites.at(i, j);
                double d = s.distance(x, z);
                if (d < bestDistance) {
                    bestDistance = d;
                    best = s;
                }
            }
        }
        return best;
    }

    /** SplitMix64's finaliser: a good, cheap scramble of 64 bits. */
    static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
