package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;

/**
 * The one shape of a hand of shadow, for everything that needs it: how it is drawn, what it
 * touches and breaks on the server, and what the tests measure. A hand is a palm and five
 * fingers (the thumb last), laid from a pose; each finger is a line of points with a thickness
 * at each, bent at three joints toward the palm, its tip rounded.
 *
 * <p>Nothing here knows about drawing or the world: it is only where things are.
 */
public final class HandShape {
    /** Points along a finger: its base, then four along each of its three parts. */
    public static final int FINGER_POINTS = 13;
    /** The fingers' lengths (as a share of the longest) and thicknesses (as a share of the hand), index to little. */
    static final double[] LENGTHS = {0.9, 1.0, 0.94, 0.74}, THICKNESS = {0.039, 0.041, 0.039, 0.033};
    /** Share of a finger's length in each part, and how much of its bending each joint takes. */
    static final double[] PARTS = {.44, .31, .25}, BENDS = {.7, 1.15, .85};
    /**
     * A finger's thickness at each of its points (as a share of its thickest): thinning a little
     * from the knuckle on, a touch fuller at its two joints, then closed off round at the tip like
     * a fingertip, not drawn to a spike.
     */
    static final double[] PROFILE = {1, .96, .93, .91, .92, .87, .84, .82, .83, .8, .76, .66, .3};
    /** The thumb's: its first part is the root of it inside the ball of the thumb, much fuller. */
    static final double[] THUMB_PROFILE = {1.5, 1.42, 1.3, 1.16, 1.04, .98, .95, .93, .93, .89, .83, .71, .32};
    /** How the last part of a finger is shared among its four points: closer together at the tip. */
    static final double[] TIP_STEPS = {.38, .3, .2, .12};

    private HandShape() {
    }

    /**
     * A hand: its wrist; the way it points (`forward`) and the way the back of it faces (`back`,
     * square to forward); which hand it is (`side`, which way round the thumb goes); how long it
     * is; how far each finger bends toward the palm (index to little, then the thumb); and how far
     * apart the fingers fan.
     */
    public record Pose(Vec3 wrist, Vec3 forward, Vec3 back, int side, double len, double[] curl, double spread) {
        /** Toward the thumb's side. */
        public Vec3 across() {
            return forward.cross(back).normalize().scale(-side);
        }

        /** The same hand moved by so much. */
        public Pose moved(Vec3 by) {
            return new Pose(wrist.add(by), forward, back, side, len, curl, spread);
        }
    }

    /** A pose with every finger bent alike (the thumb as a thumb bends with them), the way most hands are laid. */
    public static Pose pose(Vec3 wrist, Vec3 forward, Vec3 back, int side, double len, double curl, double spread) {
        return new Pose(wrist, forward, back, side, len, new double[]{curl, curl, curl, curl, thumbCurl(curl)}, spread);
    }

    /** How far the thumb bends for a hand whose fingers bend so far. */
    public static double thumbCurl(double curl) {
        return curl * 0.6 + 0.15;
    }

    /** The palm: its middle, and its half extents across (toward the thumb), through (toward the back) and along. */
    public record Palm(Vec3 centre, Vec3 across, Vec3 thick, Vec3 along) {
    }

    public static Palm palm(Pose p) {
        return new Palm(p.wrist().add(p.forward().scale(p.len() * 0.22)), p.across().scale(p.len() * 0.17),
                p.back().scale(p.len() * 0.042), p.forward().scale(p.len() * 0.23));
    }

    /**
     * A finger's points (x, y, z each, FINGER_POINTS of them) and its thickness at each: even most
     * of the way, then drawn to a point like a claw.
     */
    /** How far a thumb is stretched out flat beside the palm: none while it bends toward the fingers, all at THUMB_FLAT back. */
    public static double thumbFlat(double curl) {
        return Math.max(0, Math.min(1, -curl / THUMB_FLAT));
    }

    /** How far back a thumb bends to lie flat beside the palm. */
    public static final double THUMB_FLAT = 0.6;

    public static void finger(Pose p, int finger, double[] points, double[] radius) {
        Vec3 f=p.forward(),back=p.back(),wrist=p.wrist();
        double xx=f.y*back.z-f.z*back.y,xy=f.z*back.x-f.x*back.z,xz=f.x*back.y-f.y*back.x;
        double norm=Math.sqrt(xx*xx+xy*xy+xz*xz);
        if(norm<1e-4){xx=xy=xz=0;}else{double scale=-p.side()/norm;xx*=scale;xy*=scale;xz*=scale;}
        double len=p.len(),px,py,pz,dx0,dy0,dz0,length,thick;
        if(finger==4) {
            // out of the side of the palm near the wrist, through the ball of the thumb, lying a little before the
            // palm; stretched out flat (bent back) it comes up level with the palm, as a hand laid flat on a table
            // has its thumb beside it, not under it
            double flat=thumbFlat(p.curl()[4]),sink=len*(.02-.035*flat),dip=.12*(1-flat);
            px=wrist.x+f.x*len*.07+xx*len*.1-back.x*sink;py=wrist.y+f.y*len*.07+xy*len*.1-back.y*sink;pz=wrist.z+f.z*len*.07+xz*len*.1-back.z*sink;
            dx0=f.x*.8+xx*.55-back.x*dip;dy0=f.y*.8+xy*.55-back.y*dip;dz0=f.z*.8+xz*.55-back.z*dip;
            length=len*.5;thick=len*.038;
        } else {
            // side by side, touching at their roots, along an arched row of knuckles
            double off=(1.5-finger)*len*.08,arch=.03*(1-Math.abs(finger-1.3)/1.7),along=len*(.38+arch);
            px=wrist.x+f.x*along+xx*off;py=wrist.y+f.y*along+xy*off;pz=wrist.z+f.z*along+xz*off;
            double fan=(1.5-finger)*p.spread(),co=Math.cos(fan),si=Math.sin(fan);
            dx0=f.x*co+xx*si;dy0=f.y*co+xy*si;dz0=f.z*co+xz*si;
            length=len*.54*LENGTHS[finger];thick=len*THICKNESS[finger];
        }
        norm=Math.sqrt(dx0*dx0+dy0*dy0+dz0*dz0);
        if(norm<1e-4){dx0=dy0=dz0=0;}else{dx0/=norm;dy0/=norm;dz0/=norm;}
        double curl=p.curl()[finger];
        // a hand at rest does not bend its fingers alike: the index least, the little finger most (a
        // cascade), less so the further they are bent, and none of it in a fist
        if (finger < 4) curl += (finger == 0 ? -.06 : finger == 1 ? 0 : finger == 2 ? .07 : .15) * Math.max(0, 1 - curl / 1.25);
        // a finger bends toward the palm; the thumb across it, toward the fingers (it opposes them)
        double bx = back.x, by = back.y, bz = back.z;
        if (finger == 4) {
            bx = back.x * .55 + xx * .85;
            by = back.y * .55 + xy * .85;
            bz = back.z * .55 + xz * .85;
        }
        double ax = dy0 * bz - dz0 * by, ay = dz0 * bx - dx0 * bz, az = dx0 * by - dy0 * bx;
        double al = Math.sqrt(ax * ax + ay * ay + az * az);
        if (al > .0001) {
            ax /= al;
            ay /= al;
            az /= al;
        } else {
            ax = ay = az = 0;
        }
        // the knuckle: the root of each finger rides up a little toward the back of the hand, so the
        // back shows a row of them
        double knuckle = finger == 4 ? 0 : thick * .42;
        points[0] = px + back.x * knuckle;
        points[1] = py + back.y * knuckle;
        points[2] = pz + back.z * knuckle;
        radius[0] = thick * (finger == 4 ? THUMB_PROFILE[0] : 1.12);
        double angle = 0;
        int k = 1;
        for (int joint = 0; joint < 3; joint++) {
            angle += curl * BENDS[joint];
            double cos = Math.cos(-angle), sin = Math.sin(-angle), dot = ax * dx0 + ay * dy0 + az * dz0;
            double dx = dx0 * cos + (ay * dz0 - az * dy0) * sin + ax * dot * (1 - cos);
            double dy = dy0 * cos + (az * dx0 - ax * dz0) * sin + ay * dot * (1 - cos);
            double dz = dz0 * cos + (ax * dy0 - ay * dx0) * sin + az * dot * (1 - cos);
            double part = length * PARTS[joint];
            for (int q = 0; q < 4; q++, k++) {
                // the last part's points crowd toward the end, so its tip can be rounded off
                double step = part * (joint == 2 ? TIP_STEPS[q] : .25);
                px += dx * step;
                py += dy * step;
                pz += dz * step;
                points[k * 3] = px;
                points[k * 3 + 1] = py;
                points[k * 3 + 2] = pz;
                // fuller at the root, where the skin runs on from one finger to the next (the web between them)
                radius[k] = thick * (finger == 4 ? THUMB_PROFILE[k] : PROFILE[k] * (k == 1 ? 1.12 : k == 2 ? 1.05 : 1));
            }
        }
    }

    // ------------------------------------------------------------------ the palm's surface

    private static final double[] FLAT = palmShape(false), ROUND = palmShape(true);

    /**
     * The palm's surface as a grid (rings from one end of it to the other, points round each),
     * on a unit ball: x across, y through, z along; and the outward direction at each point. Six
     * numbers a point. Squared off a little, and narrower at the wrist (72% there).
     */
    public static double[] palmShape(boolean rounded) {
        return palmShape(rounded,sides(rounded),rings(rounded));
    }

    public static double[] palmShape(boolean rounded,int sides,int rings) {
        double[] data = new double[rings * sides * 6];
        for (int ring = 0; ring < rings; ring++) {
            double latitude = -Math.PI / 2 + Math.PI * ring / (rings - 1);
            for (int k = 0; k < sides; k++) {
                double angle = k * Math.PI * 2 / sides;
                int i = (ring * sides + k) * 6;
                double[] at = palmAt(rounded, latitude, angle);
                data[i] = at[0];
                data[i + 1] = at[1];
                data[i + 2] = at[2];
                // the outward direction of the surface itself (not of the ball it was made from)
                double e = 1e-4;
                double[] a0 = palmAt(rounded, latitude, angle - e), a1 = palmAt(rounded, latitude, angle + e);
                double[] l0 = palmAt(rounded, Math.max(-Math.PI / 2, latitude - e), angle), l1 = palmAt(rounded, Math.min(Math.PI / 2, latitude + e), angle);
                double ux = a1[0] - a0[0], uy = a1[1] - a0[1], uz = a1[2] - a0[2];
                double vx = l1[0] - l0[0], vy = l1[1] - l0[1], vz = l1[2] - l0[2];
                double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                double n = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (n < 1e-12 || Math.abs(Math.cos(latitude)) < 1e-6) { // at the two ends: straight out along
                    nx = 0;
                    ny = 0;
                    nz = Math.signum(Math.sin(latitude));
                } else {
                    // outward: the same side as the point is from the middle
                    double sign = Math.signum(nx * at[0] + ny * at[1] + nz * at[2]);
                    nx *= sign / n;
                    ny *= sign / n;
                    nz *= sign / n;
                }
                data[i + 3] = nx;
                data[i + 4] = ny;
                data[i + 5] = nz;
            }
        }
        return data;
    }

    /**
     * A point of the palm's surface (on a unit ball: x across toward the thumb, y through toward
     * the back, z along toward the fingers). The flat palm is shaped as a palm is: narrower at the
     * wrist; its knuckle end arched, the little finger's side further back; thinner at its edges
     * than in its middle; and on its inside, the ball of the thumb and the smaller one on the
     * little finger's side, with the hollow between them.
     */
    static double[] palmAt(boolean rounded, double latitude, double angle) {
        double c = Math.cos(latitude), s = Math.sin(latitude), ca = Math.cos(angle), sa = Math.sin(angle);
        if (rounded) return new double[]{c * ca * (.72 + .28 * (s + 1) / 2), c * sa, s};
        double sc = soft(c, .5), ss = soft(s, .55);
        double x = sc * soft(ca, .5), y = soft(c, .8) * soft(sa, .8), z = ss;
        x *= .8 + .2 * Math.sqrt(Math.max(0, (z + 1) / 2)); // narrower toward the wrist
        if (z > 0) z *= 1 - .07 * x * x - .05 * Math.max(0, -x); // the knuckles in an arch, the little finger's furthest back
        y *= .78 + .22 * (1 - x * x); // thinner at the edges
        if (y < 0) { // the inside: the two balls, the hollow between
            double thenar = Math.exp(-((x - .5) * (x - .5) / .09 + (z + .3) * (z + .3) / .2));
            double hypothenar = Math.exp(-((x + .6) * (x + .6) / .06 + (z + .15) * (z + .15) / .25));
            y *= 1 + .55 * thenar + .25 * hypothenar - .12 * (1 - x * x) * Math.max(0, 1 - z * z * 2);
        }
        return new double[]{x, y, z};
    }
    public static int sides(boolean rounded) {
        return rounded ? 20 : 14;
    }

    public static int rings(boolean rounded) {
        return rounded ? 11 : 9;
    }

    private static double soft(double c, double power) {
        return Math.signum(c) * Math.pow(Math.abs(c), power);
    }

    /** The points of a palm's surface where it is (x, y, z each), ring by ring. */
    public static double[] palmPoints(Palm palm, boolean rounded) {
        double[] shape = rounded ? ROUND : FLAT;
        int n = sides(rounded) * rings(rounded);
        Vec3 c = palm.centre(), x = palm.across(), y = palm.thick(), z = palm.along();
        double[] out = new double[n * 3];
        for (int i = 0; i < n; i++) {
            double px = shape[i * 6], py = shape[i * 6 + 1], pz = shape[i * 6 + 2];
            out[i * 3] = c.x + x.x * px + y.x * py + z.x * pz;
            out[i * 3 + 1] = c.y + x.y * px + y.y * py + z.y * pz;
            out[i * 3 + 2] = c.z + x.z * px + y.z * py + z.z * pz;
        }
        return out;
    }
}
