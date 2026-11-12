package io.github.miguellopesdel.rangi.arms;

/**
 * How a torn-up piece is crushed in the hands, one of four ways, the same on the server (when its
 * blocks break and what they drop is sent off) and on the clients (how it gives and where the hands
 * are): a clap, two palms slammed together on it from its two sides, again and again; a fist, one
 * hand under it closing round it and squeezing in pulses; a grinding, pressed between a palm under
 * it and a palm on top of it that twists back and forth as it bears down; and a pounding, the piece
 * on an open palm while a fist comes down on it from high above, blow after blow.
 *
 * <p>Its own blocks break as it is crushed, a share at every blow, from where the hands bear on it
 * inward (see {@link #order}); the hands, each of its own size, bear on what is left of it and go in
 * as it gives. At {@link #GONE} of the way there is nothing left of it but what it dropped; the hands
 * then open (or rise) and fade.
 */
public final class Crush {
    public static final int CLAP = 0, FIST = 1, GRIND = 2, POUND = 3, STYLES = 4;
    /** How long a crushing takes, all told (ticks); how far through it the piece is gone. */
    public static final int TICKS = 64;
    public static final double GONE = 0.8;

    private Crush() {
    }

    // ------------------------------------------------------------------ the timings

    /** How far apart the palms are, past the piece's faces (in hand lengths). */
    private static final double[] CLAP_GAP_T = {0, .18, .26, .44, .52, .60, GONE, 1};
    private static final double[] CLAP_GAP = {.05, .5, 0, 0, .22, 0, 0, .55};

    private static final double[] POUND_BLOWS = {.2, .38, .56, .74};

    /** When the blows land (the piece breaks most then, and the ground shakes). */
    public static double[] blows(int style) {
        return switch (style) {
            case CLAP -> new double[]{.26, .60, GONE};
            case FIST -> new double[]{.40, .55, .70, GONE};
            case GRIND -> new double[]{.3, .45, .6, .72, GONE};
            default -> POUND_BLOWS.clone();
        };
    }

    /** Whether it rests on a palm under it as it is crushed (worn down from the top), or is squeezed from its sides. */
    public static boolean resting(int style) {
        return style == GRIND || style == POUND;
    }

    /**
     * How long a blow bears on it before what it bears on gives (a share of the whole crushing): the hand
     * stopped against it, pressing, the piece shaking harder and cracking (as a block being mined cracks),
     * and then it breaks. What makes a blow felt (the moment held), not one that only passes through.
     */
    public static final double PRESS = 0.075;

    /** How far through bearing on it a blow is (0 as it lands, 1 as it gives), or -1 if none is bearing on it now. */
    public static double pressing(int style, double t) {
        if (t >= GONE) return -1;
        if (style == GRIND) return t < .2 ? -1 : ((t - .2) / (GONE - .2) * 16) % 1; // (worn away all the while)
        for (double blow : blows(style)) if (blow < GONE && t >= blow && t < blow + PRESS) return (t - blow) / PRESS;
        return -1;
    }

    /** When what the blows bear on next gives (or GONE). */
    public static double nextBreak(int style, double t) {
        if (style == GRIND) return Math.min(GONE, t + PRESS);
        for (double blow : blows(style)) {
            double at = blow < GONE ? blow + PRESS : GONE;
            if (at > t) return at;
        }
        return GONE;
    }

    /** How much of it has broken by each blow (the rest of it goes as it is gone). */
    private static final double[][] BREAKS = {{.35, .8, 1}, {.3, .55, .8, 1}, {}, {.25, .5, .72, .92, 1}};

    /**
     * How much of it has broken by then (0 to 1): a share at every blow as it lands (a grinding wears it
     * down all the while), all of it once it is gone.
     */
    public static double broken(int style, double t) {
        if (t >= GONE) return 1;
        if (style == GRIND) return t < .2 ? 0 : smooth((t - .2) / (GONE - .2));
        double[] at = blows(style), share = BREAKS[style];
        double b = 0;
        // (each share once the blow has borne on it, not as it lands)
        for (int i = 0; i < at.length; i++) if (t >= (at[i] < GONE ? at[i] + PRESS : GONE)) b = share[i];
        return b;
    }

    // ------------------------------------------------------------------ which way it is crushed, and in what order it breaks

    /**
     * A crushing as told to the clients: which way ({@link #CLAP} and so on), across which of the piece's own
     * level ways (0 its x, 2 its z: whichever lies more nearly along its owner's left and right, so the clapping
     * palms come from the sides), which way along that is its owner's right, and which way along the other is
     * away from them.
     */
    public static int pack(int style, int axis, int side, int away) {
        return style | (axis == 2 ? 4 : 0) | (side > 0 ? 8 : 0) | (away > 0 ? 16 : 0);
    }

    public static int style(int packed) {
        return packed & 3;
    }

    public static int axis(int packed) {
        return (packed & 4) != 0 ? 2 : 0;
    }

    public static int side(int packed) {
        return (packed & 8) != 0 ? 1 : -1;
    }

    public static int away(int packed) {
        return (packed & 16) != 0 ? 1 : -1;
    }

    /** The way across which it is crushed, for a piece turned so (radians about the up way) and an owner looking so (degrees, as a creature's yaw). */
    public static int packFor(int style, double pieceYaw, float ownerYaw) {
        double r = Math.toRadians(ownerYaw);
        double lx = -Math.sin(r), lz = Math.cos(r);           // the way they look, level
        double rx = -lz, rz = lx;                              // their right
        double c = Math.cos(pieceYaw), s = Math.sin(pieceYaw);
        double xx = c, xz = -s, zx = s, zz = c;               // its own x and z, turned (as about the up way)
        boolean alongX = Math.abs(xx * rx + xz * rz) >= Math.abs(zx * rx + zz * rz);
        double ax = alongX ? xx : zx, az = alongX ? xz : zz, tx = alongX ? zx : xx, tz = alongX ? zz : xz;
        return pack(style, alongX ? 0 : 2, ax * rx + az * rz >= 0 ? 1 : -1, tx * lx + tz * lz >= 0 ? 1 : -1);
    }

    /**
     * The order its blocks break in (indices into them), from where the hands bear on it inward: a clap's from
     * its two sides toward its middle, a fist's from all round toward its middle, a grinding's and a pounding's
     * from the top down; a little unevenly (as things crumble), the same on the server and on every client.
     */
    public static int[] order(int packed, int[] xs, int[] ys, int[] zs) {
        int n = xs.length, style = style(packed);
        if (n == 0) return new int[0];
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, xs[i]); maxX = Math.max(maxX, xs[i]);
            minY = Math.min(minY, ys[i]); maxY = Math.max(maxY, ys[i]);
            minZ = Math.min(minZ, zs[i]); maxZ = Math.max(maxZ, zs[i]);
        }
        double cx = (minX + maxX) * 0.5, cy = (minY + maxY) * 0.5, cz = (minZ + maxZ) * 0.5;
        boolean alongX = axis(packed) == 0;
        double[] key = new double[n];
        for (int i = 0; i < n; i++) {
            double depth = switch (style) {
                case CLAP -> Math.abs(alongX ? xs[i] - cx : zs[i] - cz);
                case FIST -> Math.sqrt((xs[i] - cx) * (xs[i] - cx) + (ys[i] - cy) * (ys[i] - cy) + (zs[i] - cz) * (zs[i] - cz));
                default -> ys[i];
            };
            key[i] = -(depth + 0.9 * noise(xs[i], ys[i], zs[i]));
        }
        Integer[] boxed = new Integer[n];
        for (int i = 0; i < n; i++) boxed[i] = i;
        java.util.Arrays.sort(boxed, (a, b) -> Double.compare(key[a], key[b]));
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = boxed[i];
        return out;
    }

    /** A steady unevenness for a block (0 to 1), the same wherever it is worked out. */
    static double noise(int x, int y, int z) {
        long h = x * 73856093L ^ y * 19349663L ^ z * 83492791L;
        h ^= h >>> 13;
        h *= 0x5bd1e995L;
        h ^= h >>> 15;
        return (h & 0xffff) / 65535.0;
    }

    /** How far apart a clap's palms are, past the piece's faces (in hand lengths). */
    public static double clapGap(double t) {
        return keys(t, CLAP_GAP_T, CLAP_GAP);
    }

    /** How far a fist's fingers have closed round it (0 open, 1 shut tight). */
    public static double fistClose(double t) {
        return smooth((t - 0.12) / 0.26);
    }

    /** How far a grinding's upper palm is turned (radians, about the up way), and with it the piece. */
    public static double twist(double t) {
        if (t < .15 || t > GONE) return 0;
        double k = (t - .15) / (GONE - .15);
        return Math.sin(k * Math.PI * 6) * 0.55 * Math.sin(k * Math.PI);
    }

    /** How far a grinding's upper palm is off the top of it (in hand lengths): coming down, bearing down, lifted away. */
    public static double grindLift(double t) {
        if (t < .15) return 0.5 * (1 - smooth(t / .15));
        if (t < GONE) return 0;
        return 0.6 * smooth((t - GONE) / (1 - GONE));
    }

    /** How high a pounding fist is over the top of it (in hand lengths): raised, then brought down on each blow. */
    public static double poundLift(double t) {
        double from = 0;
        for (double blow : POUND_BLOWS) {
            // (kept down on it while it bears on it, then raised again)
            if (t >= blow && t < blow + PRESS) return 0;
            if (t < blow) {
                double k = (t - from) / (blow - from);
                // raised for the first part of the stroke, then driven down faster and faster
                if (k < 0.6) return 0.9 * smooth(k / 0.6);
                double down = (k - 0.6) / 0.4;
                return 0.9 * (1 - down * down);
            }
            from = blow + PRESS;
        }
        return 0.9 * smooth((t - from) / (1 - from));
    }

    // ------------------------------------------------------------------ easing

    /** Between key values: eased in (faster and faster) into each, as a blow lands. */
    private static double keys(double t, double[] ts, double[] vs) {
        if (t <= ts[0]) return vs[0];
        for (int i = 1; i < ts.length; i++) {
            if (t < ts[i]) {
                double k = (t - ts[i - 1]) / (ts[i] - ts[i - 1]);
                return vs[i - 1] + (vs[i] - vs[i - 1]) * k * k;
            }
        }
        return vs[vs.length - 1];
    }

    static double smooth(double k) {
        k = Math.max(0, Math.min(1, k));
        return k * k * (3 - 2 * k);
    }
}
