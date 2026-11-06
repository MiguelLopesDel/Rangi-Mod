package io.github.miguellopesdel.rangi.client;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
/** Frozen original pose sampler, used to verify the packed arithmetic independently. */
final class ReferencePose {
    private static Vec3 toward(Vec3 root, Vec3 p, double grown) {
        return grown >= .999 ? p : root.add(p.subtract(root).scale(grown));
    }
    private static void store(ClientArms.Frame frame, Vec3[] points, double[] radius, float[] alpha, int sides, boolean fine) {
        ClientArms.SurfacePath path = frame.tube(points.length, sides, fine);
        for(int i=0;i<points.length;i++) {
            path.coordinates[i*3]=points[i].x;path.coordinates[i*3+1]=points[i].y;path.coordinates[i*3+2]=points[i].z;
        }
        System.arraycopy(radius,0,path.radius,0,radius.length);
        System.arraycopy(alpha,0,path.alpha,0,alpha.length);
    }
    static void arm(ClientArms.Frame frame, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double grow, double clock, double phase, double grown, Vec3 cam) {
        int n = 40;
        Vec3[] pts = new Vec3[n + 1];
        double[] radius = new double[n + 1];
        float[] alpha = new float[n + 1];
        double length = a.distanceTo(d);
        double amp = 0.012 + 0.012 * Math.min(length, 20);
        Vec3 axis = d.subtract(a);
        Vec3 side = axis.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1e-6) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 lift = side.cross(axis).normalize();
        for (int i = 0; i <= n; i++) {
            double s = i / (double) n, u = 1 - s;
            Vec3 p = a.scale(u * u * u).add(b.scale(3 * u * u * s)).add(c.scale(3 * u * s * s)).add(d.scale(s * s * s));
            // slow waves running out along it, still at both ends
            double wave = Math.sin(clock * 0.09 - s * 7 + phase) * amp * Math.sin(Math.PI * s);
            double wave2 = Math.cos(clock * 0.07 - s * 5 + phase * 1.3) * amp * 0.6 * Math.sin(Math.PI * s);
            p = p.add(side.scale(wave)).add(lift.scale(wave2));
            // rising out of the back, fullest in the forearm, narrowing at the wrist
            double thick = 0.016 + 0.014 * Math.sin(Math.PI * Math.min(1, s * 1.1)) + 0.006 * s;
            double big = 1 + (grow - 1) * Math.pow(s, 1.4) * 0.9;
            pts[i] = toward(a, p, grown).subtract(cam);
            radius[i] = thick * big * Math.max(0.2, grown);
            alpha[i] = (float) (smooth(0.0, 0.1, s) * Math.min(1, grown * 1.5));
        }
        store(frame, pts, radius, alpha, grow > 2 ? 16 : 10, false);
    }

    // ------------------------------------------------------------------ a hand

    /**
     * A slender, human hand: a flat palm, narrow at the wrist and widest across the knuckles;
     * four long fingers fanned from an arched row of knuckles (the middle one longest, the
     * little one shortest), each of three joints that bend most in the middle, thinning to a
     * sharp point; and a thumb out of the side of the palm near the wrist.
     */
    static void hand(ClientArms.Frame frame, Vec3 wrist, Vec3 f, Vec3 back, int side, double len, double curl, double spread,
                             double clock, double phase, double grown, Vec3 root, Vec3 cam) {
        // toward the thumb: a right hand (side +1) laid palm-down on the chest has it upward
        Vec3 across = f.cross(back).normalize().scale(-side);
        float a = (float) Math.min(1, grown * 1.5);
        Vec3 palmCentre = wrist.add(f.scale(len * 0.22));
        frame.palms.add(new ClientArms.Palm(toward(root, palmCentre, grown).subtract(cam), across.scale(len * 0.16 * grown),
                back.scale(len * 0.03 * grown), f.scale(len * 0.23 * grown), a));
        double[] lengths = {0.9, 1.0, 0.94, 0.74};
        double[] thickness = {0.026, 0.028, 0.026, 0.022};
        double finger = len * 0.56;
        for (int i = 0; i < 4; i++) {
            double offset = (1.5 - i) * len * 0.072; // the index finger next to the thumb
            double arch = 0.03 * (1 - Math.abs(i - 1.3) / 1.7);
            Vec3 base = wrist.add(f.scale(len * (0.38 + arch))).add(across.scale(offset));
            double fanned = (1.5 - i) * spread;
            Vec3 d0 = f.scale(Math.cos(fanned)).add(across.scale(Math.sin(fanned))).normalize();
            double c = curl + 0.08 * Math.sin(clock * 0.08 + phase + i * 0.9);
            finger(frame, base, d0, back, finger * lengths[i], len * thickness[i], c, grown, root, cam, a);
        }
        // the thumb, out of the side of the palm near the wrist, turned toward the palm
        Vec3 thumbBase = wrist.add(f.scale(len * 0.1)).add(across.scale(len * 0.11));
        Vec3 thumbDir = f.scale(0.7).add(across.scale(0.6)).subtract(back.scale(0.35)).normalize();
        finger(frame, thumbBase, thumbDir, back, len * 0.38, len * 0.032, curl * 0.6 + 0.15, grown, root, cam, a);
    }

    /**
     * Three joints, the middle one bending most, each turned further toward the palm; even in
     * thickness most of the way, then drawn to a sharp point like a claw.
     */
    private static void finger(ClientArms.Frame frame, Vec3 base, Vec3 dir, Vec3 back, double length, double thick, double curl,
                               double grown, Vec3 root, Vec3 cam, float alpha) {
        double[] parts = {0.42, 0.33, 0.25};
        double[] bend = {0.7, 1.15, 0.85};
        int per = 4, n = parts.length * per;
        Vec3[] pts = new Vec3[n + 1];
        double[] radius = new double[n + 1];
        float[] alphas = new float[n + 1];
        Vec3 p = base;
        Vec3 axis = dir.cross(back).normalize(); // curling turns about this
        pts[0] = toward(root, p, grown).subtract(cam);
        radius[0] = thick * grown;
        alphas[0] = alpha;
        double angle = 0;
        int k = 1;
        for (int j = 0; j < parts.length; j++) {
            angle += curl * bend[j];
            Vec3 d = rotate(dir, axis, -angle);
            for (int q = 1; q <= per; q++) {
                p = p.add(d.scale(length * parts[j] / per));
                double s = k / (double) n;
                double r = s < 0.75 ? 1 - 0.25 * s / 0.75 : 0.75 * (1 - (s - 0.75) / 0.25) + 0.04;
                pts[k] = toward(root, p, grown).subtract(cam);
                radius[k] = thick * r * grown;
                alphas[k] = alpha;
                k++;
            }
        }
        store(frame, pts, radius, alphas, 8, true);
    }

    /** Turns v about the unit axis k by an angle. */
    private static Vec3 rotate(Vec3 v, Vec3 k, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return v.scale(c).add(k.cross(v).scale(s)).add(k.scale(k.dot(v) * (1 - c)));
    }

    private static double smooth(double lo, double hi, double x) {
        double t = Mth.clamp((x - lo) / (hi - lo), 0, 1);
        return t * t * (3 - 2 * t);
    }

}
