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
