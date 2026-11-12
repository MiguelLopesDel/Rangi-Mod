package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * How well a way of holding a piece really holds it, as one who sees it would judge: whether it is borne
 * (its weight's middle over what the hands bear it on from under, or squeezed between hands or fingers on
 * its opposite sides), how much of it is within the hands' reach (a wide thing held by one corner is not
 * held), and how much of the hands lies on it (a palm a hand's breadth off it, fingers closed on the air,
 * hold nothing). Each from 0 to 1; together, the grip's worth.
 *
 * <p>Worked out on the piece's own blocks (its grid space: a block at x,y,z fills x..x+1 and so on), from
 * points over each hand: its palm's face and along every finger, each touching the piece if it lies on it
 * (no further off than a little, by the hand's size, nor deep in it), and touching it from under, from a
 * side, or from above as the piece lies that way of it.
 */
final class GripQuality {
    /** How the parts weigh in the whole. */
    static final double SUPPORT = 0.45, REACH = 0.35, CONTACT = 0.2;

    private GripQuality() {
    }

    /** Its blocks: their middles, and its weight's middle. */
    record Mass(List<Vec3> blocks, Vec3 centre, double size) {
        static Mass of(ClientUproot.Piece p) {
            List<Vec3> blocks = new ArrayList<>(p.local.size());
            double x = 0, y = 0, z = 0;
            for (long packed : p.local) {
                Vec3 c = new Vec3(BlockPos.getX(packed) + 0.5, BlockPos.getY(packed) + 0.5, BlockPos.getZ(packed) + 0.5);
                blocks.add(c);
                x += c.x;
                y += c.y;
                z += c.z;
            }
            int n = Math.max(1, blocks.size());
            double size = Math.max(1, Math.max(p.maxX - p.minX + 1, Math.max(p.maxZ - p.minZ + 1, p.maxY + 1)));
            return new Mass(blocks, new Vec3(x / n, y / n, z / n), size);
        }
    }

    /** What a grip comes to: its worth, and each part of it. */
    record Worth(double total, double support, double reach, double contact) {
    }

    static Worth of(ClientUproot.Piece p, Contact.Solid own, Mass mass, List<HandShape.Pose> hands) {
        List<double[]> under = new ArrayList<>();      // x, z of points bearing it from under
        List<double[]> sides = new ArrayList<>();      // x, y, z, nx, nz of points pressing on a side of it
        int touching = 0, samples = 0;
        double[] pts = new double[HandShape.FINGER_POINTS * 3], radius = new double[HandShape.FINGER_POINTS];
        for (HandShape.Pose hand : hands) {
            double tol = Math.max(0.12, 0.02 * hand.len());
            int handTouching = 0, handSamples = 0;
            // the palm's face, a few points across and along it
            HandShape.Palm palm = HandShape.palm(hand);
            Vec3 face = palm.centre().subtract(palm.thick());
            for (int i = 0; i <= 4; i++)
                for (int j = 0; j <= 4; j++) {
                    double u = -0.85 + 1.7 * i / 4, v = -0.85 + 1.7 * j / 4;
                    Vec3 at = face.add(palm.across().scale(u)).add(palm.along().scale(v));
                    handSamples += 2;
                    if (touch(own, at, 0, tol, under, sides)) handTouching += 2;
                }
            // along every finger (past its knuckle)
            for (int f = 0; f < 5; f++) {
                HandShape.finger(hand, f, pts, radius);
                for (int k = 2; k < HandShape.FINGER_POINTS; k += 2) {
                    handSamples++;
                    if (touch(own, new Vec3(pts[k * 3], pts[k * 3 + 1], pts[k * 3 + 2]), radius[k], tol, under, sides)) handTouching++;
                }
            }
            touching += handTouching;
            samples += handSamples;
        }
        double contact = samples == 0 ? 0 : Math.min(1, 3.0 * touching / samples);
        double support = Math.max(borne(under, mass), 0.85 * squeezed(sides, mass));
        double reach = reach(p, mass, hands);
        double total = SUPPORT * support + REACH * reach + CONTACT * contact;
        return new Worth(total, support, reach, contact);
    }

    /**
     * Whether a point of a hand (of so thick a part) lies on the piece; if it does, which way the piece is
     * from it (it bears it from under, or presses a side of it).
     */
    private static boolean touch(Contact.Solid own, Vec3 at, double r, double tol, List<double[]> under, List<double[]> sides) {
        double gap = Contact.clearance(own, at.x, at.y, at.z, r);
        if (gap > tol || gap < -0.12) return false;
        double reach = r + tol + 0.35;
        if (solid(own, at.add(0, reach, 0))) under.add(new double[]{at.x, at.z});
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
            if (solid(own, at.add(d[0] * reach, 0, d[1] * reach))) sides.add(new double[]{at.x, at.y, at.z, d[0], d[1]});
        return true;
    }

    private static boolean solid(Contact.Solid own, Vec3 at) {
        return !own.boxes((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)).isEmpty();
    }

    /** Borne from under: 1 with its weight's middle over what bears it, less the farther it is outside that. */
    static double borne(List<double[]> under, Mass mass) {
        if (under.size() < 3) return 0;
        List<double[]> hull = hull(under);
        double out = outside(hull, mass.centre().x, mass.centre().z);
        return Math.exp(-out / Math.max(1, 0.15 * mass.size()));
    }

    /**
     * Squeezed between opposite sides: the best pair of points pressing it from opposite ways, the more nearly
     * the line between them passes over its weight's middle the better.
     */
    static double squeezed(List<double[]> sides, Mass mass) {
        double best = 0;
        int n = sides.size();
        // (a few hundred points at most; pairs of them looked at, a stride through them if there are more)
        int stride = Math.max(1, n / 160);
        for (int i = 0; i < n; i += stride)
            for (int j = i + 1; j < n; j += stride) {
                double[] a = sides.get(i), b = sides.get(j);
                if (a[3] * b[3] + a[4] * b[4] > -0.5) continue;
                double off = segment(a[0], a[2], b[0], b[2], mass.centre().x, mass.centre().z);
                best = Math.max(best, Math.exp(-off / Math.max(1, 0.2 * mass.size())));
            }
        return best;
    }

    /** How much of it (by its weight) is within some hand's reach, seen from above. */
    static double reach(ClientUproot.Piece p, Mass mass, List<HandShape.Pose> hands) {
        if (hands.isEmpty() || mass.blocks().isEmpty()) return 0;
        double[][] near = new double[hands.size()][3];
        for (int i = 0; i < hands.size(); i++) {
            HandShape.Pose hand = hands.get(i);
            // the middle of the palm and fingers together, and as far round it as they reach (a little more than a hand's half)
            Vec3 c = hand.wrist().add(hand.forward().scale(hand.len() * 0.45));
            near[i] = new double[]{c.x, c.z, 0.55 * hand.len()};
        }
        int within = 0;
        for (Vec3 b : mass.blocks())
            for (double[] h : near)
                if ((b.x - h[0]) * (b.x - h[0]) + (b.z - h[1]) * (b.z - h[1]) <= h[2] * h[2]) {
                    within++;
                    break;
                }
        return within / (double) mass.blocks().size();
    }

    // ------------------------------------------------------------------ on the level

    /** The hull round points (x, z), anticlockwise. */
    static List<double[]> hull(List<double[]> points) {
        List<double[]> sorted = new ArrayList<>(points);
        sorted.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
        int n = sorted.size();
        double[][] h = new double[2 * n][];
        int k = 0;
        for (double[] q : sorted) {
            while (k >= 2 && cross(h[k - 2], h[k - 1], q) <= 0) k--;
            h[k++] = q;
        }
        for (int i = n - 2, t = k + 1; i >= 0; i--) {
            double[] q = sorted.get(i);
            while (k >= t && cross(h[k - 2], h[k - 1], q) <= 0) k--;
            h[k++] = q;
        }
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < Math.max(0, k - 1); i++) out.add(h[i]);
        return out;
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** How far a point is outside a hull (0 inside it). */
    static double outside(List<double[]> hull, double x, double z) {
        if (hull.isEmpty()) return Double.MAX_VALUE;
        if (hull.size() == 1) return Math.hypot(x - hull.get(0)[0], z - hull.get(0)[1]);
        boolean in = hull.size() >= 3;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < hull.size(); i++) {
            double[] a = hull.get(i), b = hull.get((i + 1) % hull.size());
            if (cross(a, b, new double[]{x, z}) < 0) in = false;
            least = Math.min(least, segment(a[0], a[1], b[0], b[1], x, z));
        }
        return in ? 0 : least;
    }

    private static double segment(double ax, double az, double bx, double bz, double x, double z) {
        double dx = bx - ax, dz = bz - az, l = dx * dx + dz * dz;
        double t = l < 1e-9 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (z - az) * dz) / l));
        return Math.hypot(x - ax - dx * t, z - az - dz * t);
    }
}
