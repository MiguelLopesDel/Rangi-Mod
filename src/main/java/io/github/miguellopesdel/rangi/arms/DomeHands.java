package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;

/**
 * How a hand of the closed dome lies, for whoever needs it (the server fitting it to the ground,
 * clients drawing it): on the shell round its owner, palm in, fingers spread and pointing up over
 * the shell (a little turned, hand by hand) and bent to follow it, so the hands close over their
 * owner like the petals of a bud.
 */
public final class DomeHands {
    private DomeHands() {
    }

    /** How far from its owner the closed dome is: wide enough to see out of and move about in. */
    public static final double RADIUS = 10;
    /** How far round the dome each arm winds (a little less than all the way). */
    static final double SWEEP = Math.PI * 1.6;

    /** Whether an arm is one of those that close into the dome (one in three: the rest stay free about it). */
    public static boolean winds(int index) {
        return index % 3 == 0;
    }

    /** How far out an arm winds: a layer of its own (so where two cross, one lies over the other, as yarn does). */
    public static double radius(int index) {
        return RADIUS + (index % 4) * 0.22;
    }

    /**
     * The way out from the dome's middle to a point of an arm wound round it, part way along it (0 where
     * it comes to the dome, 1 its hand): each arm on a great circle of its own (their axes spread evenly,
     * turning slowly), round most of the way, so together they wind a ball, as yarn is wound.
     */
    public static Vec3 along(int index, double part, double clock) {
        double y = 1 - 2 * (index + 0.5) / 120.0, r = Math.sqrt(Math.max(0, 1 - y * y));
        double a = index * 2.399963229728653 + clock * 0.002;
        Vec3 axis = new Vec3(Math.cos(a) * r, y, Math.sin(a) * r);
        Vec3 u = Math.abs(axis.y) < 0.9 ? new Vec3(0, 1, 0).cross(axis).normalize() : new Vec3(1, 0, 0).cross(axis).normalize();
        Vec3 v = axis.cross(u);
        double angle = index * 1.7 + clock * 0.004 + part * SWEEP;
        return u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle)));
    }

    /** How far from its owner the shut dome is: near enough to close without a gap, far enough to see the ground about them. */
    public static final double SHUT = 5.2;
    /** How many rings the shut dome is wound of (one for each arm wound into it). */
    static final int RINGS = 40;

    /** How thick an arm of the shut dome is: more than the rings lie apart, so that each lies over the next and no gap is left. */
    public static double ringThickness() {
        return SHUT * Math.PI / RINGS * 0.8;
    }

    /**
     * The way out from the shut dome's middle to a point of an arm wound into it, part way along it: each
     * arm a ring of its own, round the dome from top to bottom, one beside the next (turning slowly, every
     * other one the other way), and all the way round, a little more (its hand lying over where it began).
     */
    public static Vec3 ring(int index, double part, double clock) {
        int k = Math.floorMod(index / 3, RINGS);
        double polar = Math.PI * (k + 0.5) / RINGS;
        double turn = (k % 2 == 0 ? 1 : -1) * clock * 0.01 + k * 0.9 + part * Math.PI * 2.1;
        return new Vec3(Math.sin(polar) * Math.cos(turn), Math.cos(polar), Math.sin(polar) * Math.sin(turn));
    }

    /** The way out of the shell at a hand: from the middle of the dome to it. */
    public static Vec3 out(Vec3 wrist, Vec3 shell) {
        Vec3 out = wrist.subtract(shell);
        return out.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : out.normalize();
    }

    /** The hand at a wrist on the shell about `shell`: the `i`th of the dome, as big as an arm of that scale has, at that time. */
    public static HandShape.Pose pose(Vec3 wrist, Vec3 shell, int i, double scale, double clock) {
        Vec3 out = out(wrist, shell);
        Vec3 upOver = new Vec3(0, 1, 0).subtract(out.scale(out.y));
        if (upOver.lengthSqr() < 1.0E-3) {
            Vec3 aside = new Vec3(Math.cos(i), 0, Math.sin(i));
            upOver = aside.subtract(out.scale(out.dot(aside)));
        }
        upOver = upOver.normalize();
        double twist = Math.sin(i * 2.3) * 0.45;
        Vec3 sideways = out.cross(upOver).normalize();
        Vec3 dir = upOver.scale(Math.cos(twist)).add(sideways.scale(Math.sin(twist))).normalize();
        double phase = i * 1.7;
        double curl = 0.42 + 0.05 * Math.sin(clock * 0.06 + phase);
        double[] curls = new double[5];
        for (int f = 0; f < 4; f++) curls[f] = curl + 0.08 * Math.sin(clock * 0.08 + phase + f * 0.9);
        curls[4] = HandShape.thumbCurl(curl);
        return new HandShape.Pose(wrist, dir, out, i % 2 == 0 ? 1 : -1, 0.3 * scale * 0.8, curls, 0.26);
    }
}
