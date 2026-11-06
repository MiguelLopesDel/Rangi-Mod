package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where things lie in the hyperversal space. The space is cut into square cells; a cell holds at
 * most one place (a world, or something stranger), drawn from the atlas seed and the cell alone,
 * so the server and every client find the same places without being told. Each place is a
 * world of its own, made the first time someone comes close.
 */
public final class BeyondAtlas {
    /** The side of a cell, in blocks. */
    public static final int CELL = 3200;
    /** The places sit within this height of the space's middle. */
    private static final double SPREAD_Y = 250;
    /** A world's surface, unrolled: this many blocks each way from its centre. */
    public static final double SURFACE_SPAN = 4000;

    /**
     * What a place is. Radii in blocks (as seen in the space); capture: how far into that radius
     * one must come to be taken in (the strange ones are open shapes, entered deep inside);
     * weight: how often it is drawn.
     */
    public enum Kind {
        TERRA(260, 500, 1.0F, 6),
        GAS(380, 560, 1.0F, 5),
        ICE(180, 380, 1.0F, 5),
        LAVA(160, 340, 1.0F, 5),
        MOON(90, 200, 1.0F, 4),
        MARS(150, 320, 1.0F, 5),
        RINGED(200, 360, 1.0F, 4),
        EYE(140, 260, 1.0F, 2),
        HOLE(120, 210, 0.6F, 2),
        TESSERACT(160, 300, 0.7F, 2),
        TREE(300, 480, 0.5F, 3),
        CHAINS(260, 440, 0.45F, 2),
        SKELETON(300, 460, 0.4F, 2),
        RUINS(200, 360, 0.6F, 3);

        public final float minRadius, maxRadius, capture;
        public final int weight;

        Kind(float minRadius, float maxRadius, float capture, int weight) {
            this.minRadius = minRadius;
            this.maxRadius = maxRadius;
            this.capture = capture;
            this.weight = weight;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** How far its shape reaches past its radius (rings, discs), so it stays inside its cell. */
        float extent() {
            return switch (this) {
                case HOLE -> 4.6F;
                case RINGED -> 2.6F;
                default -> 1.8F;
            };
        }
    }

    /**
     * A place: in which cell, what it is, where its centre hangs, how large it is, the seed all
     * its details come from, and whether it came out twisted (blocks and life drawn from anything).
     */
    public record Place(int cx, int cz, Kind kind, Vec3 centre, float radius, long seed, boolean bizarre) {
        /** The distance at which it takes in whoever comes closer. */
        public double captureRadius() {
            return radius * kind.capture;
        }

        public boolean captures(Vec3 pos) {
            return pos.distanceToSqr(centre) < captureRadius() * captureRadius();
        }

        public ResourceKey<Level> dimension() {
            return keyOf(this);
        }

        /**
         * Where on the world's ground one arrives coming in from that point of the space: the
         * direction of the approach, unrolled (longitude east-west, latitude north-south).
         */
        public double[] surfacePoint(Vec3 from) {
            Vec3 u = from.subtract(centre);
            if (u.lengthSqr() < 1.0E-6) u = new Vec3(1, 0, 0);
            u = u.normalize();
            double lon = Math.atan2(u.z, u.x), lat = Math.asin(Mth.clamp(u.y, -1, 1));
            return new double[]{lon / Math.PI * SURFACE_SPAN, -lat / (Math.PI / 2) * SURFACE_SPAN};
        }

        /** The other way round: leaving the world from (x, z), out where in the space. */
        public Vec3 spacePoint(double x, double z, double distance) {
            double lon = Mth.clamp(x / SURFACE_SPAN, -1, 1) * Math.PI;
            double lat = -Mth.clamp(z / SURFACE_SPAN, -1, 1) * (Math.PI / 2);
            Vec3 u = new Vec3(Math.cos(lat) * Math.cos(lon), Math.sin(lat), Math.cos(lat) * Math.sin(lon));
            return centre.add(u.scale(distance));
        }
    }

    private BeyondAtlas() {
    }

    /** The atlas seed of a world: its own, stirred so it does not repeat the terrain's. */
    public static long seedOf(long worldSeed) {
        return mix(worldSeed ^ 0x6A09E667F3BCC909L);
    }

    /** The place in a cell, or null if the cell is empty. */
    public static Place at(long atlas, int cx, int cz) {
        RandomSource r = RandomSource.create(mix(atlas + cx * 0x9E3779B97F4A7C15L + cz * 0xC2B2AE3D27D4EB4FL));
        if (r.nextFloat() > 0.55F) return null;
        Kind kind = pick(r);
        float radius = kind.minRadius + r.nextFloat() * (kind.maxRadius - kind.minRadius);
        // keep the whole shape inside the cell, so no two places ever overlap
        double margin = Math.min(CELL / 2.0 - 1, radius * kind.extent() + 100);
        double x = cx * (double) CELL + margin + r.nextDouble() * (CELL - 2 * margin);
        double z = cz * (double) CELL + margin + r.nextDouble() * (CELL - 2 * margin);
        double y = (r.nextDouble() * 2 - 1) * SPREAD_Y;
        boolean bizarre = r.nextFloat() < 0.1F;
        return new Place(cx, cz, kind, new Vec3(x, y, z), radius, r.nextLong(), bizarre);
    }

    private static Kind pick(RandomSource r) {
        int total = 0;
        for (Kind k : Kind.values()) total += k.weight;
        int n = r.nextInt(total);
        for (Kind k : Kind.values()) {
            n -= k.weight;
            if (n < 0) return k;
        }
        return Kind.TERRA;
    }

    /** The place whose cell holds that point, or of a neighbouring cell, nearest to it; or null. */
    public static Place nearest(long atlas, Vec3 pos) {
        int cx = Math.floorDiv((int) Math.floor(pos.x), CELL), cz = Math.floorDiv((int) Math.floor(pos.z), CELL);
        Place best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Place p = at(atlas, cx + dx, cz + dz);
                if (p == null) continue;
                double d = p.centre().distanceToSqr(pos) - p.radius() * (double) p.radius();
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
        }
        return best;
    }

    /** Every place whose centre lies within range (horizontally) of that point. */
    public static List<Place> near(long atlas, double x, double z, double range) {
        List<Place> out = new ArrayList<>();
        int x0 = Math.floorDiv((int) Math.floor(x - range), CELL), x1 = Math.floorDiv((int) Math.floor(x + range), CELL);
        int z0 = Math.floorDiv((int) Math.floor(z - range), CELL), z1 = Math.floorDiv((int) Math.floor(z + range), CELL);
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                Place p = at(atlas, cx, cz);
                if (p == null) continue;
                double dx = p.centre().x - x, dz = p.centre().z - z;
                if (dx * dx + dz * dz <= range * range) out.add(p);
            }
        }
        return out;
    }

    /**
     * The nearest place of that kind (twisted ones aside: they are no longer what they look like),
     * searched ring by ring of cells out from a point, up to so many rings; or null.
     */
    public static Place nearestOfKind(long atlas, Vec3 from, Kind kind, int rings) {
        int cx = Math.floorDiv((int) Math.floor(from.x), CELL), cz = Math.floorDiv((int) Math.floor(from.z), CELL);
        Place best = null;
        double bestD = Double.MAX_VALUE;
        for (int ring = 0; ring <= rings; ring++) {
            // nothing in this ring can beat what was found two rings in
            if (best != null && (ring - 1) * (double) CELL > Math.sqrt(bestD)) break;
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    Place p = at(atlas, cx + dx, cz + dz);
                    if (p == null || p.kind() != kind || p.bizarre()) continue;
                    double d = p.centre().distanceToSqr(from);
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ names for the search

    private static final String SEEK = "beyond/";

    /** The search's name for a kind of place: rangi:beyond/tree. */
    public static ResourceLocation seekId(Kind kind) {
        return Rangi.id(SEEK + kind.id());
    }

    /** The kind a search name stands for, or null. */
    public static Kind seekKind(ResourceLocation id) {
        if (id == null || !Rangi.MOD_ID.equals(id.getNamespace()) || !id.getPath().startsWith(SEEK)) return null;
        String rest = id.getPath().substring(SEEK.length());
        for (Kind k : Kind.values()) if (k.id().equals(rest)) return k;
        return null;
    }

    // ------------------------------------------------------------------ dimension names

    private static final String PREFIX = "beyond/";

    /** rangi:beyond/tree_m3_12 for the tree in cell (-3, 12). */
    public static ResourceKey<Level> keyOf(Place p) {
        return ResourceKey.create(Registries.DIMENSION, Rangi.id(PREFIX + p.kind().id() + "_" + num(p.cx()) + "_" + num(p.cz())));
    }

    /** The cell a world of the beyond stands for, or null if that is no such world. */
    public static int[] cellOf(ResourceLocation id) {
        if (!Rangi.MOD_ID.equals(id.getNamespace()) || !id.getPath().startsWith(PREFIX)) return null;
        String[] parts = id.getPath().substring(PREFIX.length()).split("_");
        if (parts.length != 3) return null;
        try {
            return new int[]{parse(parts[1]), parse(parts[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The place a dimension of the beyond stands for (checked against the atlas), or null. */
    public static Place placeOf(long atlas, ResourceLocation id) {
        int[] cell = cellOf(id);
        if (cell == null) return null;
        Place p = at(atlas, cell[0], cell[1]);
        return p != null && keyOf(p).location().equals(id) ? p : null;
    }

    private static String num(int n) {
        return n < 0 ? "m" + (-(long) n) : Integer.toString(n);
    }

    private static int parse(String s) {
        return s.startsWith("m") ? -Integer.parseInt(s.substring(1)) : Integer.parseInt(s);
    }

    static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
