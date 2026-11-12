package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Contact between the shapes of shadow and what they touch, measured on the shapes themselves
 * (the same {@link HandShape} they are drawn from), never guessed: so a pose is not written by
 * eye, it is fitted to what it must touch.
 *
 * <p>Standing: what is under each point of a sole, and how to move the hands so the sole rests on
 * them (as much under it as over it at worst, none of it in the air).
 *
 * <p>Touching the world: how far a shape is from what is solid (into it, below nothing), how far
 * to move it so it just touches without going in, and how to bend an arm's path so it passes
 * through nothing.
 */
public final class Contact {
    // (measured, never guessed)
    private Contact() {
    }

    /** Hands, as they are: their palms' surfaces and their fingers' lines (with their thickness). */
    public static final class Shape {
        final List<double[]> palms = new ArrayList<>();
        final List<HandShape.Palm> slabs = new ArrayList<>();
        final int rings = HandShape.rings(false), sides = HandShape.sides(false);
        final List<double[]> fingers = new ArrayList<>(), radii = new ArrayList<>();

        public static Shape of(HandShape.Pose... hands) {
            Shape s = new Shape();
            for (HandShape.Pose p : hands) {
                HandShape.Palm palm = HandShape.palm(p);
                s.palms.add(HandShape.palmPoints(palm, false));
                s.slabs.add(palm);
                for (int f = 0; f < 5; f++) {
                    double[] pts = new double[HandShape.FINGER_POINTS * 3], r = new double[HandShape.FINGER_POINTS];
                    HandShape.finger(p, f, pts, r);
                    s.fingers.add(pts);
                    s.radii.add(r);
                }
            }
            return s;
        }

        /**
         * How far the hands are from what is solid, moved by so much: the least, over the palms'
         * surfaces and the fingers' lines less their thickness (into it, below nothing).
         */
        public double clearance(Solid world, Vec3 by) {
            return clearance(world, by, Double.NEGATIVE_INFINITY);
        }

        /** The same, stopping as soon as some part of them is nearer than `enough` (when only that matters). */
        public double clearance(Solid world, Vec3 by, double enough) {
            double least = Double.POSITIVE_INFINITY;
            for (double[] pts : palms)
                for (int i = 0; i < pts.length / 3; i += 2) {
                    least = Math.min(least, Contact.clearance(world, pts[i * 3] + by.x, pts[i * 3 + 1] + by.y, pts[i * 3 + 2] + by.z, 0));
                    if (least < enough) return least;
                }
            for (HandShape.Palm palm : slabs) {
                least = slab(world, palm, by, least, enough);
                if (least < enough) return least;
            }
            for (int f = 0; f < fingers.size(); f++) {
                least = line(world, fingers.get(f), radii.get(f), by.x, by.y, by.z, least, enough);
                if (least < enough) return least;
            }
            return least;
        }

        /**
         * The inside of a palm too big for its outline alone (a block could lie between its points): halved
         * and halved again, each part first asked as a whole (a ball round it) and gone into only if something
         * is near enough to matter, down to parts half a block across, asked at their middles through the
         * palm's thickness. A palm lying on something is gone into where it lies; one in the air, not at all.
         */
        private static double slab(Solid world, HandShape.Palm palm, Vec3 by, double least, double enough) {
            double hu = palm.across().length(), hv = palm.along().length(), t = palm.thick().length();
            if (Math.max(hu, hv) <= 0.5 || t <= 0) return least;
            // (only where a ball round a part is asked about cheaply: indexed, not block by block)
            if (!(world instanceof Voxels || world instanceof SpatialContact || world instanceof SpatialContact.World)) return least;
            Vec3 u = palm.across().scale(1 / hu), v = palm.along().scale(1 / hv), n = palm.thick().scale(1 / t);
            return cell(world, palm.centre().add(by), u, v, n, hu, hv, t, least, enough);
        }

        private static double cell(Solid world, Vec3 c, Vec3 u, Vec3 v, Vec3 n, double hu, double hv, double t, double least, double enough) {
            double reach = Math.sqrt(hu * hu + hv * hv + t * t);
            double bound = Contact.clearance(world, c.x, c.y, c.z, reach);
            // nothing in this part nearer than what is found already, or than matters at all
            if (bound >= least) return least;
            if (bound >= NEAR - 1e-9) return Math.min(least, NEAR);
            if (hu <= 0.25 && hv <= 0.25) {
                int layers = t > 0.5 ? 2 : 1;
                for (int k = -layers; k <= layers; k++) {
                    double d = t * k / layers;
                    least = Math.min(least, Contact.clearance(world, c.x + n.x * d, c.y + n.y * d, c.z + n.z * d, 0));
                }
                return least;
            }
            if (hu >= hv) {
                Vec3 d = u.scale(hu / 2);
                least = cell(world, c.subtract(d), u, v, n, hu / 2, hv, t, least, enough);
                return least < enough ? least : cell(world, c.add(d), u, v, n, hu / 2, hv, t, least, enough);
            }
            Vec3 d = v.scale(hv / 2);
            least = cell(world, c.subtract(d), u, v, n, hu, hv / 2, t, least, enough);
            return least < enough ? least : cell(world, c.add(d), u, v, n, hu, hv / 2, t, least, enough);
        }

        /** The top of the hands right over a point, or NaN if nothing is under it. */
        public double top(double x, double z) {
            double top = Double.NaN;
            for (double[] pts : palms) {
                for (int r = 0; r + 1 < rings; r++)
                    for (int k = 0; k < sides; k++) {
                        int a = r * sides + k, b = r * sides + (k + 1) % sides, c = (r + 1) * sides + (k + 1) % sides, d = (r + 1) * sides + k;
                        top = higher(top, through(pts, a, b, c, x, z));
                        top = higher(top, through(pts, a, c, d, x, z));
                    }
            }
            for (int f = 0; f < fingers.size(); f++) {
                double[] pts = fingers.get(f), r = radii.get(f);
                // along each part, not only at its points, so a finger lying under a foot is not missed between them
                for (int k = 0; k + 1 < r.length; k++)
                    for (int s = 0; s <= 4; s++) {
                        double t = s / 4.0;
                        double px = pts[k * 3] + (pts[k * 3 + 3] - pts[k * 3]) * t, py = pts[k * 3 + 1] + (pts[k * 3 + 4] - pts[k * 3 + 1]) * t;
                        double pz = pts[k * 3 + 2] + (pts[k * 3 + 5] - pts[k * 3 + 2]) * t, rr = r[k] + (r[k + 1] - r[k]) * t;
                        double h = rr * rr - (px - x) * (px - x) - (pz - z) * (pz - z);
                        if (h > 0) top = higher(top, py + Math.sqrt(h));
                    }
            }
            return top;
        }
    }

    // ------------------------------------------------------------------ the world

    /** What is solid in the world, block by block: the boxes a block collides with there (none: empty). */
    public interface Solid {
        List<AABB> boxes(int x, int y, int z);
    }

    /** The world's blocks as they collide, each looked up once (make one for each time it is asked about). */
    public static Solid of(BlockGetter level) {
        var seen = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<AABB>>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> {
            long key=BlockPos.asLong(x,y,z);
            List<AABB> cached=seen.get(key);
            if(cached!=null)return cached;
            pos.set(x,y,z);
            var shape=level.getBlockState(pos).getCollisionShape(level,pos);
            List<AABB> boxes=shape.isEmpty()?List.of():shape.move(x,y,z).toAabbs();
            seen.put(key,boxes);return boxes;
        };
    }

    /** A lookup of blocks, each asked once (as {@link #of} does for the world). */
    public static Solid of0(Solid lookup) {
        var seen = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<AABB>>();
        return (x,y,z)->{
            long key=BlockPos.asLong(x,y,z);List<AABB> boxes=seen.get(key);
            if(boxes==null){boxes=lookup.boxes(x,y,z);seen.put(key,boxes);}
            return boxes;
        };
    }

    /** How near what is solid has to be to be told apart from nothing (farther off, a ball is only "clear"). */
    private static final double NEAR = 0.3;

    /** How far a ball (a point with a thickness) is from what is solid: into it, below nothing; clear of anything nearer than NEAR, just that. */
    /**
     * Whole blocks, held as a dense grid of bits over their bounds: asked about a place, it answers at
     * once (no lookup by hash, nothing made), and how far a ball is from them is worked out from the
     * blocks about it directly. For a piece of the world asked about many thousands of times over.
     */
    public static final class Voxels implements Solid {
        private final int x0, y0, z0, sx, sy, sz;
        private final long[] bits;

        public Voxels(it.unimi.dsi.fastutil.longs.LongCollection blocks) {
            int ax = Integer.MAX_VALUE, ay = Integer.MAX_VALUE, az = Integer.MAX_VALUE, bx = Integer.MIN_VALUE, by = Integer.MIN_VALUE, bz = Integer.MIN_VALUE;
            for (long packed : blocks) {
                int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
                ax = Math.min(ax, x); ay = Math.min(ay, y); az = Math.min(az, z);
                bx = Math.max(bx, x); by = Math.max(by, y); bz = Math.max(bz, z);
            }
            if (blocks.isEmpty()) ax = ay = az = bx = by = bz = 0;
            x0 = ax; y0 = ay; z0 = az;
            sx = bx - ax + 1; sy = by - ay + 1; sz = bz - az + 1;
            bits = new long[(int) (((long) sx * sy * sz + 63) >> 6)];
            for (long packed : blocks) {
                int i = index(BlockPos.getX(packed), BlockPos.getY(packed), BlockPos.getZ(packed));
                bits[i >> 6] |= 1L << (i & 63);
            }
        }

        private int index(int x, int y, int z) {
            return ((x - x0) * sy + (y - y0)) * sz + (z - z0);
        }

        /** Whether there is a block there. */
        public boolean has(int x, int y, int z) {
            if (x < x0 || y < y0 || z < z0 || x >= x0 + sx || y >= y0 + sy || z >= z0 + sz) return false;
            int i = index(x, y, z);
            return (bits[i >> 6] & 1L << (i & 63)) != 0;
        }

        @Override
        public List<AABB> boxes(int x, int y, int z) {
            return has(x, y, z) ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();
        }

        /** How far a ball is from the blocks (into them, below nothing), as {@link Contact#clearance} gives it. */
        double clearance(double x, double y, double z, double r) {
            double reach = r + NEAR;
            int ax = Math.max(x0, (int) Math.floor(x - reach)), bx = Math.min(x0 + sx - 1, (int) Math.floor(x + reach));
            int ay = Math.max(y0, (int) Math.floor(y - reach)), by = Math.min(y0 + sy - 1, (int) Math.floor(y + reach));
            int az = Math.max(z0, (int) Math.floor(z - reach)), bz = Math.min(z0 + sz - 1, (int) Math.floor(z + reach));
            double best = reach;
            for (int cx = ax; cx <= bx; cx++)
                for (int cy = ay; cy <= by; cy++) {
                    int row = ((cx - x0) * sy + (cy - y0)) * sz - z0;
                    for (int cz = az; cz <= bz; cz++) {
                        int i = row + cz;
                        if ((bits[i >> 6] & 1L << (i & 63)) == 0) continue;
                        // the unit block's box, signed (as `signed` does, without making one)
                        double dx = Math.max(cx - x, x - cx - 1), dy = Math.max(cy - y, y - cy - 1), dz = Math.max(cz - z, z - cz - 1);
                        double d;
                        if (dx <= 0 && dy <= 0 && dz <= 0) d = Math.max(dx, Math.max(dy, dz));
                        else {
                            double ox = Math.max(0, dx), oy = Math.max(0, dy), oz = Math.max(0, dz);
                            d = Math.sqrt(ox * ox + oy * oy + oz * oz);
                        }
                        if (d < best) best = d;
                    }
                }
            return best - r;
        }
    }

    public static double clearance(Solid world, double x, double y, double z, double r) {
        if (world instanceof SpatialContact indexed) return indexed.clearance(x,y,z,r);
        if (world instanceof SpatialContact.World indexed) return indexed.clearance(x,y,z,r);
        if (world instanceof Voxels voxels) return voxels.clearance(x, y, z, r);
        double best = r + NEAR;
        int x0 = (int) Math.floor(x - r - NEAR), x1 = (int) Math.floor(x + r + NEAR);
        int y0 = (int) Math.floor(y - r - NEAR), y1 = (int) Math.floor(y + r + NEAR);
        int z0 = (int) Math.floor(z - r - NEAR), z1 = (int) Math.floor(z + r + NEAR);
        for (int bx = x0; bx <= x1; bx++)
            for (int by = y0; by <= y1; by++)
                for (int bz = z0; bz <= z1; bz++)
                    {
                        List<AABB> boxes=world.boxes(bx,by,bz);
                        for(int i=0;i<boxes.size();i++)best=Math.min(best,signed(boxes.get(i),x,y,z));
                    }
        return best - r;
    }

    /** How far a point is from a box: out of it, as the crow flies; in it, below nothing, by as little as it takes to get out. */
    static double signed(AABB b, double x, double y, double z) {
        double dx = Math.max(b.minX - x, x - b.maxX), dy = Math.max(b.minY - y, y - b.maxY), dz = Math.max(b.minZ - z, z - b.maxZ);
        if (dx <= 0 && dy <= 0 && dz <= 0) return Math.max(dx, Math.max(dy, dz));
        double ox = Math.max(0, dx), oy = Math.max(0, dy), oz = Math.max(0, dz);
        return Math.sqrt(ox * ox + oy * oy + oz * oz);
    }

    /**
     * How far to move a shape along `away` (a unit way out of what it is meant to touch) so it just
     * touches it, nothing of it in it: back toward it if it stands off, out if it is in. NaN if,
     * even moved `limit` toward it, it touches nothing.
     */
    public static double touch(Shape shape, Solid world, Vec3 away, double limit) {
        double lo = -limit, hi = limit;
        // (only whether it is in or not matters here: each look stops at the first part found in)
        if (shape.clearance(world, away.scale(lo), 0) >= 0) return Double.NaN;
        if (shape.clearance(world, away.scale(hi), 0) < 0) return hi;
        for (int i = 0; i < 11; i++) {
            double mid = (lo + hi) / 2;
            if (shape.clearance(world, away.scale(mid), 0) < 0) lo = mid;
            else hi = mid;
        }
        return hi;
    }

    /**
     * An arm's path (a curve from `a` through `b` and `c` to `d`, as thick as `radius`) made to
     * pass through nothing up to the share `until` of the way (its hand, at the end, is fitted on
     * its own): its two middle points raised until it is clear, or as far as they may go. Returns
     * the two middle points.
     */
    public static Vec3[] clearCurve(Solid world, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double radius, double until) {
        for (int tries = 0; tries <= 20; tries++) {
            if (clearCurveAt(world, a, b, c, d, radius, until)) break;
            b = b.add(0, 0.6, 0);
            c = c.add(0, 0.6, 0);
        }
        return new Vec3[]{b, c};
    }

    /** How far one finger of a hand (0 to 3, index to little; 4, the thumb) is from what is solid (into it, below nothing). */
    public static double clearance(Solid world, HandShape.Pose hand, int finger) {
        double[] pts = new double[HandShape.FINGER_POINTS * 3], r = new double[HandShape.FINGER_POINTS];
        HandShape.finger(hand, finger, pts, r);
        return line(world, pts, r, 0, 0, 0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    /**
     * How far a finger's line (its points, each with its thickness) is from what is solid, moved by so much;
     * between points further apart than its thickness keeps whole (two balls far apart for their size leave a
     * waist between them a block's corner could come into: by about s²/8r, held under 0.06 here), at more
     * points between them. Stops once nearer than `enough`.
     */
    static double line(Solid world, double[] pts, double[] r, double bx, double by, double bz, double least, double enough) {
        for (int k = 0; k < r.length; k++) {
            least = Math.min(least, clearance(world, pts[k * 3] + bx, pts[k * 3 + 1] + by, pts[k * 3 + 2] + bz, r[k]));
            if (least < enough) return least;
            if (k + 1 == r.length) break;
            double dx = pts[k * 3 + 3] - pts[k * 3], dy = pts[k * 3 + 4] - pts[k * 3 + 1], dz = pts[k * 3 + 5] - pts[k * 3 + 2];
            // (against a piece's own blocks, where a great hand lies on what it holds; the world about it is
            // asked at the points alone, as it always was, by the drawing every frame)
            if (!(world instanceof Voxels)) continue;
            double span = Math.sqrt(dx * dx + dy * dy + dz * dz), thin = Math.min(r[k], r[k + 1]);
            if (thin <= 0) continue;
            int between = Math.min(2, (int) Math.ceil(span / Math.sqrt(0.48 * thin)) - 1);
            for (int i = 1; i <= between; i++) {
                double t = i / (double) (between + 1);
                least = Math.min(least, clearance(world, pts[k * 3] + dx * t + bx, pts[k * 3 + 1] + dy * t + by, pts[k * 3 + 2] + dz * t + bz,
                        r[k] + (r[k + 1] - r[k]) * t));
                if (least < enough) return least;
            }
        }
        return least;
    }

    /** The same, drawn in toward its wrist when it must be smaller. */
    public static HandShape.Pose keepOut(Solid world, HandShape.Pose hand) {
        return keepOut(world, hand, hand.wrist());
    }

    /**
     * A hand kept out of what is solid, changing it as little as will do: each finger that would go
     * in bent further toward the palm (as far as a finger bends) until it is clear; then, if it is
     * still in something, the whole hand made smaller about `keep` (what it must not let go of, as
     * the place under a rider's feet: that stays where it is) until it is clear, down to half its size.
     */
    public static HandShape.Pose keepOut(Solid world, HandShape.Pose hand, Vec3 keep) {
        if (Shape.of(hand).clearance(world, Vec3.ZERO, 0) >= 0) return hand;
        double[] curls = hand.curl().clone();
        for (int f = 0; f < 5; f++) {
            HandShape.Pose now = new HandShape.Pose(hand.wrist(), hand.forward(), hand.back(), hand.side(), hand.len(), curls, hand.spread());
            while (curls[f] < 1.7 && clearance(world, now, f) < 0) {
                curls[f] += 0.12;
                now = new HandShape.Pose(hand.wrist(), hand.forward(), hand.back(), hand.side(), hand.len(), curls, hand.spread());
            }
        }
        HandShape.Pose kept = new HandShape.Pose(hand.wrist(), hand.forward(), hand.back(), hand.side(), hand.len(), curls, hand.spread());
        for (int k = 0; k < 7 && Shape.of(kept).clearance(world, Vec3.ZERO, 0) < 0; k++) {
            // every point of the hand is the wrist and its length times something: scaling both about `keep` scales it all about it
            Vec3 wrist = keep.add(kept.wrist().subtract(keep).scale(0.9));
            kept = new HandShape.Pose(wrist, kept.forward(), kept.back(), kept.side(), kept.len() * 0.9, curls, kept.spread());
        }
        return kept;
    }

    /**
     * Where an arm comes out of the air: there, or (if that is inside something solid) the nearest
     * clear place straight above it, so no arm comes out of the inside of the ground.
     */
    public static Vec3 clearRoot(Solid world, Vec3 root, double radius) {
        for (int tries = 0; tries < 24 && clearance(world, root.x, root.y, root.z, radius) < 0; tries++) root = root.add(0, 0.5, 0);
        return root;
    }

    /** An arm's whole way, kept clear: its root out of the ground, its path over whatever is in it. Returns root, then the two middle points. */
    public static Vec3[] clearArm(Solid world, Vec3 root, Vec3 b, Vec3 c, Vec3 tip, double radius, double until) {
        Vec3 r = clearRoot(world, root, radius);
        Vec3 up = r.subtract(root);
        Vec3[] mid = clearCurve(world, r, b.add(up), c.add(up.scale(0.5)), tip, radius, until);
        return new Vec3[]{r, mid[0], mid[1]};
    }

    /** Whether a curve passes through nothing, up to that share of the way. */
    public static boolean clearCurveAt(Solid world, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double radius, double until) {
        for (int k = 2; k <= 24; k++) {
            double s = k / 24.0 * until, u = 1 - s;
            double w0 = u * u * u, w1 = 3 * u * u * s, w2 = 3 * u * s * s, w3 = s * s * s;
            double x = a.x * w0 + b.x * w1 + c.x * w2 + d.x * w3, y = a.y * w0 + b.y * w1 + c.y * w2 + d.y * w3,
                    z = a.z * w0 + b.z * w1 + c.z * w2 + d.z * w3;
            if (clearance(world, x, y, z, radius) < 0) return false;
        }
        return true;
    }

    private static double higher(double a, double b) {
        return Double.isNaN(a) ? b : Double.isNaN(b) ? a : Math.max(a, b);
    }

    /** Where an upright line through (x, z) passes through a triangle of points, its height there; NaN if it misses. */
    private static double through(double[] p, int a, int b, int c, double x, double z) {
        double ax = p[a * 3], az = p[a * 3 + 2], bx = p[b * 3], bz = p[b * 3 + 2], cx = p[c * 3], cz = p[c * 3 + 2];
        double det = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz);
        if (Math.abs(det) < 1.0E-12) return Double.NaN;
        double l1 = ((bz - cz) * (x - cx) + (cx - bx) * (z - cz)) / det;
        double l2 = ((cz - az) * (x - cx) + (ax - cx) * (z - cz)) / det;
        double l3 = 1 - l1 - l2;
        if (l1 < -1.0E-9 || l2 < -1.0E-9 || l3 < -1.0E-9) return Double.NaN;
        return l1 * p[a * 3 + 1] + l2 * p[b * 3 + 1] + l3 * p[c * 3 + 1];
    }

    /**
     * A sole resting on hands: how far to move the hands up (or down) for it to rest there (as far
     * into them at worst as off them, so neither is more than it must be); then how far off them its
     * point most in the air is, how far into them its point most sunk is; and how many of its points
     * have nothing under them at all.
     */
    public record Rest(double lift, double gap, double into, int bare) {
    }

    /** The points under a sole, a little inside it: a grid across its width and length, as it faces. */
    public static Vec3[] sole(Vec3 middle, float yaw, double width, double length) {
        Vec3 fwd = Vec3.directionFromRotation(0, yaw);
        Vec3 side = fwd.cross(new Vec3(0, 1, 0)).normalize();
        Vec3[] out = new Vec3[9];
        int k = 0;
        for (int i = -1; i <= 1; i++)
            for (int j = -1; j <= 1; j++) out[k++] = middle.add(side.scale(i * width * 0.5)).add(fwd.scale(j * length * 0.5));
        return out;
    }

    public static Rest rest(Shape shape, Vec3[] sole, double height) {
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        int bare = 0;
        for (Vec3 p : sole) {
            double top = shape.top(p.x, p.z);
            if (Double.isNaN(top)) {
                bare++;
                continue;
            }
            low = Math.min(low, top);
            high = Math.max(high, top);
        }
        if (bare == sole.length) return new Rest(0, Double.POSITIVE_INFINITY, 0, bare);
        double lift = height - (low + high) / 2;
        return new Rest(lift, (high - low) / 2, (high - low) / 2, bare);
    }
}
