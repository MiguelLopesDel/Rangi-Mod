package io.github.miguellopesdel.rangi.arms;
import net.minecraft.world.phys.Vec3;
import io.github.miguellopesdel.rangi.arms.Legion.Grip;
final class CollisionShapeReference {
static final int BODY=13,CAPSULE=7;
    static int shape(Vec3 root, Vec3 tip, double scale, double grown, int index, Grip grip, double[] out) {
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 rise = root.lerp(tip, 0.3).add(0, Math.min(reach * 0.3, 8), 0);
        Vec3 along = tip.subtract(rise);
        Vec3 dir = along.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : along.normalize();
        Vec3 c = tip.subtract(dir.scale(Math.min(reach * 0.3, 6)));
        int n = 0;
        double px = 0, py = 0, pz = 0, pr = 0;
        for (int k = 0; k <= BODY; k++) {
            double s = 0.12 + 0.88 * k / BODY, u = 1 - s;
            double w0 = u * u * u, w1 = 3 * u * u * s, w2 = 3 * u * s * s, w3 = s * s * s;
            double x = root.x * w0 + rise.x * w1 + c.x * w2 + tip.x * w3;
            double y = root.y * w0 + rise.y * w1 + c.y * w2 + tip.y * w3;
            double z = root.z * w0 + rise.z * w1 + c.z * w2 + tip.z * w3;
            double r = drawnRadius(s, scale, grown);
            if (k > 0) n = capsule(out, n, px, py, pz, x, y, z, Math.max(pr, r));
            px = x;
            py = y;
            pz = z;
            pr = r;
        }
        // the hand: the one shape hands have (as clients draw it), in capsules
        Vec3 back = new Vec3(0, 1, 0).subtract(dir.scale(dir.y));
        if (back.lengthSqr() < 1.0E-3) {
            Vec3 fallback = new Vec3(Math.cos(index), 0, Math.sin(index));
            back = fallback.subtract(dir.scale(fallback.dot(dir)));
        }
        back = back.normalize();
        double curl = grip == Grip.HOLD || grip == Grip.FIST ? 1.25 : grip == Grip.REACH ? 0.1 : 0.3;
        double spread = grip == Grip.HOLD || grip == Grip.FIST ? 0 : grip == Grip.REACH ? 0.2 : 0.12;
        double g = Math.max(0.2, grown);
        HandShapeReference.Pose hand = HandShapeReference.pose(tip, dir, back, index % 2 == 0 ? 1 : -1, 0.3 * scale, curl, spread);
        HandShapeReference.Palm palm = HandShapeReference.palm(hand);
        for (int o = -1; o <= 1; o++) {
            // across the palm in three, each as thick as the palm and wide enough to meet the next
            Vec3 off = palm.across().scale(o * 0.62);
            Vec3 a = palm.centre().add(off).subtract(palm.along().scale(0.9)), b = palm.centre().add(off).add(palm.along().scale(0.9));
            n = capsule(out, n, a.x, a.y, a.z, b.x, b.y, b.z, Math.max(palm.thick().length(), palm.across().length() * 0.38) * g);
        }
        int points = HandShapeReference.FINGER_POINTS;
        double[] pts = new double[points * 3], r = new double[points];
        for (int f = 0; f < 5; f++) {
            HandShapeReference.finger(hand, f, pts, r);
            // a capsule to each of the finger's three parts
            for (int j = 0; j < 3; j++) {
                int a = j * 4, b = j * 4 + 4;
                n = capsule(out, n, pts[a * 3], pts[a * 3 + 1], pts[a * 3 + 2], pts[b * 3], pts[b * 3 + 1], pts[b * 3 + 2], Math.max(r[a], r[b]) * g);
            }
        }
        return n;
    }
    static double drawnRadius(double s, double scale, double grown) {
        double thick = .016 + .014 * Math.sin(Math.PI * Math.min(1, s * 1.1)) + .006 * s;
        return thick * (1 + (scale - 1) * Math.pow(s, 1.4) * .9) * Math.max(.2, grown) * 1.15;
    }
    private static int capsule(double[] out, int n, double ax, double ay, double az, double bx, double by, double bz, double r) {
        int o = n * CAPSULE;
        out[o] = ax;
        out[o + 1] = ay;
        out[o + 2] = az;
        out[o + 3] = bx;
        out[o + 4] = by;
        out[o + 5] = bz;
        out[o + 6] = r;
        return n + 1;
    }
}
