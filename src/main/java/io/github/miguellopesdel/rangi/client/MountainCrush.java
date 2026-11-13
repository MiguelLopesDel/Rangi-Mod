package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.Crush;
import io.github.miguellopesdel.rangi.arms.HandShape;
import io.github.miguellopesdel.rangi.arms.Uproot;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * A mountain crushed: two hands as great as it, one at each of its two sides across the way its owner looks
 * at it, palms to it, pressing in; it squeezed between them, ever thinner (and a little taller, as what is
 * pressed bulges), until it bursts and is gone, and the hands open and fade.
 */
final class MountainCrush {
    private static final Contact.Solid NOTHING = (x, y, z) -> List.of();

    private MountainCrush() {
    }

    static boolean crushing(ClientUproot.Piece p) {
        return p.mountain != null && CrushHands.crushing(p);
    }

    /** How eased into the pressing it is (0 untouched, 1 as thin as it gets, just before it bursts). */
    private static double pressed(double t) {
        double k = Math.min(1, t / Uproot.MOUNTAIN_GONE);
        // slow to give at first, then all at once
        return k * k * (3 - 2 * k) * (0.35 + 0.65 * k);
    }

    /** How wide it still is across, as a share of how wide it was. */
    static double thinness(double t) {
        return 1 - 0.62 * pressed(t);
    }

    /** Whether it is gone (burst). */
    static boolean gone(double t) {
        return t >= Uproot.MOUNTAIN_GONE;
    }

    private static boolean alongX(ClientUproot.Piece p) {
        return Crush.axis(p.last.crush()) == 0;
    }

    /** Its middle, as it lies about its pivot (blocks). */
    private static Vec3 middle(ClientUproot.Piece p) {
        var m = p.mountain;
        var origin = m.origin();
        return new Vec3((m.minX + m.maxX) * 0.5 - origin.getX(), (m.top - m.base + 1) * 0.5, (m.minZ + m.maxZ) * 0.5 - origin.getZ());
    }

    /** The mountain's own blocks squeezed as the hands press, about its middle (before they are drawn). */
    static void squash(PoseStack pose, ClientUproot.Piece p, double t) {
        Vec3 c = middle(p);
        double thin = thinness(t), tall = 1 + 0.12 * (1 - thin);
        pose.translate(c.x, 0, c.z);
        if (alongX(p)) pose.scale((float) thin, (float) tall, 1);
        else pose.scale(1, (float) tall, (float) thin);
        pose.translate(-c.x, 0, -c.z);
    }

    /** Its two hands, pressing in on it from its two sides (opening and going once it has burst). */
    static void hands(ClientArms.Frame frame, ClientUproot.Piece p, ClientUproot.Pose at, double grow, double clock, Vec3 cam, long now) {
        double t = CrushHands.progress(p, now);
        var m = p.mountain;
        double wideX = (m.maxX - m.minX + 1) * 0.5, wideZ = (m.maxZ - m.minZ + 1) * 0.5, tall = m.top - m.base + 1;
        boolean alongX = alongX(p);
        double half = alongX ? wideX : wideZ;
        Vec3 across = alongX ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
        // (thumbs toward its owner, as a pair of hands clapping on something before one)
        int away = Crush.away(p.last.crush());
        Vec3 through = alongX ? new Vec3(0, 0, away) : new Vec3(away, 0, 0);
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 c = middle(p);
        double len = Math.max(tall, Math.max(wideX, wideZ) * 1.4) * 1.15;
        // coming in to it first, then pressing; once it bursts, opening and going
        double come = Math.min(1, t / 0.12);
        come = come * come * (3 - 2 * come);
        double after = gone(t) ? Math.min(1, (t - Uproot.MOUNTAIN_GONE) / (1 - Uproot.MOUNTAIN_GONE)) : 0;
        double gap = half * thinness(t) + (1 - come) * half * 0.8 + after * half * 0.6;
        double curl = gone(t) ? 0.12 * (1 - after) : 0.12 + 0.08 * pressed(t);
        double grown = grow * come * (1 - after * after);
        if (grown <= 0.01) return;
        for (int k = 0; k < 2; k++) {
            Vec3 outward = across.scale(k == 0 ? 1 : -1);
            Vec3 palm = new Vec3(c.x, c.y, c.z).add(outward.scale(gap + len * 0.04));
            HandShape.Pose hand = CrushHands.place(at, palm, up, outward, through.scale(-1), len, curl, 0.2);
            UprootHands.arm(frame, hand, grown, clock, k, cam, NOTHING, 0);
        }
    }
}
