package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.Crush;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * A piece being crushed (see {@link Crush}), as it is drawn: broken up block by block as the server breaks
 * it (from where the hands bear on it inward, each block breaking where it is, as a block broken in the
 * world does), and the hands crushing it, each of its own size, bearing on what is left of it and going in
 * as it gives: two palms clapping on it from its left and right as its owner sees it; one hand under it
 * closing into a fist round it; a palm under it and a palm on it grinding it down; a palm under it and a fist
 * coming down on it from high above.
 */
final class CrushHands {
    /** The full length of a hand of the arms, and the most one is grown to. */
    private static final double HAND = 0.3 * 26, MOST = HAND * 32;
    /** How far through the crushing the hands that held it have let go, and the crushing hands have come. */
    static final double HANDOVER = 0.12;
    /** How quickly a hand goes in on what is left of it once the outside of it has broken (per second). */
    private static final double FOLLOW = 14;
    /** The most blocks shown breaking at once, each with its own burst (the rest just go). */
    private static final int BURSTS = 40;

    private CrushHands() {
    }

    /** Whether it is being crushed (or its hands are letting go after crushing it). */
    static boolean crushing(ClientUproot.Piece p) {
        return p.last != null && p.last.crush() >= 0;
    }

    /** How far through the crushing it is now, eased between what the server last said. */
    static double progress(ClientUproot.Piece p, long now) {
        if (p.prev == null || p.prev.crush() < 0) return p.last.crushed();
        double k = Math.min(1, (now - p.at) / 50.0);
        return p.prev.crushed() + (p.last.crushed() - p.prev.crushed()) * k;
    }

    /** The way it is crushed across (as the server worked it out from how its owner looked at it). */
    private static void settle(ClientUproot.Piece p) {
        int packed = p.last.crush();
        p.crushAxis = Crush.axis(packed);
        p.crushSide = Crush.side(packed);
        p.crushAway = Crush.away(packed);
        if (p.crushOrder == null) {
            int n = p.cells.length;
            int[] xs = new int[n], ys = new int[n], zs = new int[n];
            for (int i = 0; i < n; i++) {
                xs[i] = p.cells[i].getX();
                ys[i] = p.cells[i].getY();
                zs[i] = p.cells[i].getZ();
            }
            p.crushOrder = Crush.order(packed, xs, ys, zs);
            p.crushGone = new java.util.BitSet(n);
            p.crushShown = 0;
            p.crushTarget = null;
            p.crushContact = null;
            p.crushMeasured = -1;
        }
    }

    // ------------------------------------------------------------------ breaking it up

    /**
     * As much of it broken as has given by now: those blocks no longer drawn (its mesh made again without
     * them), each breaking where it is (a few of them, if very many go at once), and what is left of it
     * measured again for its hands to bear on.
     */
    static void crumble(ClientUproot.Piece p, ClientUproot.Pose at, double t, net.minecraft.client.multiplayer.ClientLevel level) {
        settle(p);
        int n = p.crushOrder.length;
        int due = (int) Math.ceil(Crush.broken(Crush.style(p.last.crush()), t) * n);
        if (due > p.crushShown) {
            int from = p.crushShown, many = due - from, style = Crush.style(p.last.crush());
            var particles = net.minecraft.client.Minecraft.getInstance().particleEngine;
            double[] c = p.crushContact != null ? p.crushContact : what(p);
            Vec3 middle = new Vec3(c[CX], c[CY], c[CZ]), across = across(p), through = through(p), up = new Vec3(0, 1, 0);
            double size = Math.max(p.maxX - p.minX, Math.max(p.maxZ - p.minZ, p.maxY - p.minY)) + 1;
            var random = CrushDebris.random();
            double sx = 0, sy = 0, sz = 0;
            for (int k = from; k < due; k++) {
                int i = p.crushOrder[k];
                p.crushGone.set(i);
                Vec3 local = new Vec3(p.cells[i].getX(), p.cells[i].getY() + 0.5, p.cells[i].getZ());
                sx += local.x;
                sy += local.y;
                sz += local.z;
                // (spread over the whole of those breaking, if there are more than are shown bursting)
                if (level == null || many > BURSTS && (k - from) % Math.max(1, many / BURSTS) != 0) continue;
                Vec3 centre = at.world(local);
                particles.destroy(BlockPos.containing(centre), p.states[i]);
                // a lump or two of it squeezed out the way it is not pressed from: out of a clap's two sides (to
                // its front and back, and up), out from under a fist all round, out from under a palm or a fist
                // pressing down, sideways all round
                for (int lump = 0; lump < 2; lump++) {
                    Vec3 out = switch (style) {
                        case Crush.CLAP -> through.scale(random.nextBoolean() ? 1 : -1).add(up.scale(0.3 + random.nextDouble()))
                                .add(across.scale((random.nextDouble() - 0.5) * 0.6));
                        case Crush.FIST -> local.subtract(middle).normalize().add(up.scale(0.4));
                        default -> new Vec3(local.x - middle.x, 0, local.z - middle.z).normalize().add(up.scale(0.2 + 0.6 * random.nextDouble()));
                    };
                    out = out.add((random.nextDouble() - 0.5) * 0.5, (random.nextDouble() - 0.5) * 0.3, (random.nextDouble() - 0.5) * 0.5);
                    if (out.lengthSqr() < 1e-6) out = up;
                    double speed = 4 + random.nextDouble() * 5 + Math.sqrt(size) * 0.6;
                    CrushDebris.throwOff(p.states[i], centre, at.turn(out.normalize().scale(speed)), 0.2F + random.nextFloat() * 0.28F);
                }
            }
            // a puff of its dust where it gave
            if (level != null && many > 0) {
                Vec3 burst = at.world(new Vec3(sx / many, sy / many, sz / many));
                int puffs = Math.min(24, 4 + many / 3);
                for (int k = 0; k < puffs; k++)
                    level.addParticle(net.minecraft.core.particles.ParticleTypes.POOF, burst.x + (random.nextDouble() - 0.5) * 2, burst.y + (random.nextDouble() - 0.5) * 2,
                            burst.z + (random.nextDouble() - 0.5) * 2, (random.nextDouble() - 0.5) * 0.4, random.nextDouble() * 0.25, (random.nextDouble() - 0.5) * 0.4);
            }
            p.crushShown = due;
            ClientUproot.remesh(p);
        }
        measure(p, false);
    }

    /**
     * What a blow bears on, cracking as it is borne on (as a block being mined cracks, the cracks spreading as
     * it nears giving): the blocks that give next, drawn over with the cracks of how far along it is. Drawn in
     * its own space (the pose as its blocks are drawn).
     */
    static void cracks(PoseStack pose, ClientUproot.Piece p, double t) {
        if (p.crushOrder == null || p.cells.length == 0) return;
        int style = Crush.style(p.last.crush());
        double press = Crush.pressing(style, t);
        if (press < 0) return;
        int n = p.crushOrder.length, from = p.crushShown;
        int to = Math.min(Math.min(n, from + 600), (int) Math.ceil(Crush.broken(style, Crush.nextBreak(style, t)) * n));
        if (to <= from) return;
        int stage = Math.min(9, (int) (press * 10));
        var mc = net.minecraft.client.Minecraft.getInstance();
        var buffers = mc.renderBuffers().crumblingBufferSource();
        var dispatcher = mc.getBlockRenderer();
        var type = net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(stage);
        var alone = ClientUproot.alone(p.origin);
        for (int k = from; k < to; k++) {
            int i = p.crushOrder[k];
            if (p.crushGone.get(i)) continue;
            pose.pushPose();
            pose.translate(p.cells[i].getX(), p.cells[i].getY(), p.cells[i].getZ());
            var last = pose.last();
            var cracking = new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(buffers.getBuffer(type), last.pose(), last.normal(), 1.0F);
            try {
                dispatcher.renderBreakingTexture(p.states[i], p.cells[i], alone, pose, cracking, net.minecraftforge.client.model.data.ModelData.EMPTY);
            } catch (RuntimeException odd) {
                // (a block whose cracks will not be drawn so)
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** Marks it broken as far as by then, all at once and unseen (for working out where the hands go). */
    static void breakTo(ClientUproot.Piece p, double t) {
        settle(p);
        int due = (int) Math.ceil(Crush.broken(Crush.style(p.last.crush()), t) * p.crushOrder.length);
        for (int k = p.crushShown; k < due; k++) p.crushGone.set(p.crushOrder[k]);
        p.crushShown = Math.max(p.crushShown, due);
        measure(p, true);
    }

    // ------------------------------------------------------------------ what is left of it

    /** Its middle as it came (about its pivot, before it is turned) and its half sizes along across, up and through. */
    private static Vec3 middle(ClientUproot.Piece p) {
        return new Vec3((p.minX + p.maxX) * 0.5, (p.minY + p.maxY + 1) * 0.5, (p.minZ + p.maxZ) * 0.5);
    }

    private static double[] half(ClientUproot.Piece p) {
        double hx = (p.maxX - p.minX + 1) * 0.5, hy = (p.maxY + 1 - p.minY) * 0.5, hz = (p.maxZ - p.minZ + 1) * 0.5;
        return p.crushAxis == 0 ? new double[]{hx, hy, hz} : new double[]{hz, hy, hx};
    }

    private static Vec3 across(ClientUproot.Piece p) {
        return p.crushAxis == 0 ? new Vec3(p.crushSide, 0, 0) : new Vec3(0, 0, p.crushSide);
    }

    private static Vec3 through(ClientUproot.Piece p) {
        return p.crushAxis == 0 ? new Vec3(0, 0, p.crushAway) : new Vec3(p.crushAway, 0, 0);
    }

    /** What is measured of what is left of it. */
    private static final int FAR = 0, NEAR = 1, TOP = 2, BOTTOM = 3, CX = 4, CY = 5, CZ = 6, RADIUS = 7, SIZE = 8;

    /**
     * What is left of it, as its hands bear on it: how far it goes either way across (along its owner's right,
     * and the other way), its top and its bottom, its middle (the middle of what is left), and how far from that
     * it reaches. Its hands go in on it as it breaks, quickly but not at once (snapped there if asked).
     */
    static void measure(ClientUproot.Piece p, boolean snap) {
        double[] target = p.crushMeasured == p.crushShown && p.crushTarget != null ? p.crushTarget : what(p);
        p.crushMeasured = p.crushShown;
        long now = net.minecraft.Util.getMillis();
        if (snap || p.crushContact == null) {
            p.crushContact = target.clone();
        } else {
            double k = 1 - Math.exp(-FOLLOW * Math.min(0.25, (now - p.crushContactAt) / 1000.0));
            // (it only ever gets smaller: a hand going in after it lags behind it, never ahead of it, into it)
            for (int i = 0; i < SIZE; i++) p.crushContact[i] += (target[i] - p.crushContact[i]) * k;
        }
        p.crushTarget = target;
        p.crushContactAt = now;
    }

    /** What is left of it, measured (see {@link #measure}). */
    private static double[] what(ClientUproot.Piece p) {
        Vec3 a = across(p);
        double far = -1e9, near = 1e9, top = -1e9, bottom = 1e9, sx = 0, sy = 0, sz = 0;
        int count = 0;
        for (int i = 0; i < p.cells.length; i++) {
            if (p.crushGone.get(i)) continue;
            BlockPos b = p.cells[i];
            double along = b.getX() * a.x + b.getZ() * a.z;
            far = Math.max(far, along + 0.5);
            near = Math.min(near, along - 0.5);
            top = Math.max(top, b.getY() + 1);
            bottom = Math.min(bottom, b.getY());
            sx += b.getX();
            sy += b.getY() + 0.5;
            sz += b.getZ();
            count++;
        }
        double[] target = new double[SIZE];
        if (count == 0) {
            // nothing left: the hands close on where the last of it was
            double[] last = p.crushTarget != null ? p.crushTarget : null;
            Vec3 m = last != null ? new Vec3(last[CX], last[CY], last[CZ]) : middle(p);
            double mid = m.x * a.x + m.z * a.z;
            target[FAR] = target[NEAR] = mid;
            target[TOP] = target[BOTTOM] = last != null ? last[BOTTOM] : p.minY;
            target[CX] = m.x;
            target[CY] = m.y;
            target[CZ] = m.z;
            target[RADIUS] = 0;
        } else {
            target[FAR] = far;
            target[NEAR] = near;
            target[TOP] = top;
            target[BOTTOM] = bottom;
            target[CX] = sx / count;
            target[CY] = sy / count;
            target[CZ] = sz / count;
            double r = 0;
            for (int i = 0; i < p.cells.length; i++) {
                if (p.crushGone.get(i)) continue;
                BlockPos b = p.cells[i];
                double dx = b.getX() - target[CX], dy = b.getY() + 0.5 - target[CY], dz = b.getZ() - target[CZ];
                r = Math.max(r, Math.sqrt(dx * dx + dy * dy + dz * dz) + 0.7);
            }
            target[RADIUS] = r;
        }
        return target;
    }

    /** Turned as a grinding turns it, about the middle of what is left of it. */
    static void twist(PoseStack pose, ClientUproot.Piece p, double t) {
        if (Crush.style(p.last.crush()) != Crush.GRIND || p.crushContact == null) return;
        double[] c = p.crushContact;
        pose.translate(c[CX], 0, c[CZ]);
        pose.mulPose(Axis.YP.rotation((float) (Crush.twist(t) * 0.6)));
        pose.translate(-c[CX], 0, -c[CZ]);
    }

    // ------------------------------------------------------------------ its hands

    static void append(ClientArms.Frame frame, ClientUproot.Piece p, ClientUproot.Pose at, double grown, double clock, Vec3 cam,
                       Contact.Solid world, long now) {
        double t = progress(p, now);
        if (p.crushContact == null) {
            settle(p);
            measure(p, true);
        }
        double come = Math.min(1, t / (HANDOVER * 0.8));
        come = come * come * (3 - 2 * come);
        int index = 0;
        for (HandShape.Pose hand : hands(p, at, t)) UprootHands.arm(frame, hand, grown * come, clock, index++, cam, world, 0);
    }

    /** The hands, in the world, so far through its crushing, bearing on what is left of it. */
    static HandShape.Pose[] hands(ClientUproot.Piece p, ClientUproot.Pose at, double t) {
        int style = Crush.style(p.last.crush());
        double[] h = half(p), c = p.crushContact;
        Vec3 a = across(p), d = through(p), up = new Vec3(0, 1, 0);
        Vec3 middle = new Vec3(c[CX], c[CY], c[CZ]);
        double wide = Math.max(h[0], h[2]);
        return switch (style) {
            case Crush.CLAP -> {
                // palms flat to its two sides, fingers up, thumbs toward its owner, level with the middle of what
                // is left; slammed together on it, going in as it breaks, meeting where the last of it was
                double len = grown(Math.max(h[1] * 2 * 1.05, h[2] * 2 * 1.4));
                double gap = Crush.clapGap(t) * len, curl = 0.12 + 0.2 * (1 - (c[FAR] - c[NEAR]) / Math.max(1, 2 * h[0]));
                Vec3 level = middle.subtract(a.scale(middle.dot(a)));
                HandShape.Pose[] out = new HandShape.Pose[2];
                for (int k = 0; k < 2; k++) {
                    Vec3 outward = a.scale(k == 0 ? 1 : -1);
                    double face = k == 0 ? c[FAR] : -c[NEAR];
                    Vec3 palm = level.add(outward.scale(face + gap + len * 0.042 + 0.02));
                    out[k] = place(at, palm, up, outward, d.scale(-1), len, curl, 0.15);
                }
                yield out;
            }
            case Crush.FIST -> {
                // under what is left, palm up, reaching in from its owner's right; the fingers closing round it,
                // tighter as it breaks, into a fist on nothing
                double len = grown(Math.max(h[0], Math.max(h[1], h[2])) * 2 * 2.2);
                double shut = Crush.fistClose(t), r0 = Math.max(1, Math.sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2]));
                double curl = 0.1 + shut * (0.6 + 0.7 * (1 - Math.min(1, c[RADIUS] / r0)));
                Vec3 palm = new Vec3(c[CX], c[BOTTOM] - len * 0.042 - 0.02, c[CZ]);
                yield new HandShape.Pose[]{place(at, palm, a.scale(-1), up.scale(-1), d.scale(-1), len, curl, 0.2 * (1 - shut))};
            }
            case Crush.GRIND -> {
                // a palm under it and a palm on what is left of it, the upper one turning back and forth as it bears down
                double len = grown(wide * 2 * 1.3), bottom = p.minY;
                HandShape.Pose under = place(at, new Vec3(c[CX], bottom - len * 0.042 - 0.02, c[CZ]), d, up.scale(-1), a, len,
                        t > Crush.GONE ? 0.5 : 0.12, 0.25);
                double turn = Crush.twist(t);
                Vec3 fwd = turn(d, turn), side = turn(a, turn);
                double top = Math.max(bottom, c[TOP]) + Crush.grindLift(t) * len;
                HandShape.Pose over = place(at, new Vec3(c[CX], top + len * 0.042 + 0.02, c[CZ]), fwd, up, side.scale(-1), len, 0.12, 0.25);
                yield new HandShape.Pose[]{under, over};
            }
            default -> {
                // on an open palm, and a fist brought down on what is left of it from high above, blow after blow
                double len = grown(wide * 2 * 1.3), bottom = p.minY;
                HandShape.Pose under = place(at, new Vec3(c[CX], bottom - len * 0.042 - 0.02, c[CZ]), d, up.scale(-1), a, len,
                        t > Crush.GONE ? 0.5 : 0.12, 0.25);
                double fistLen = grown(wide * 2 * 1.1);
                double top = Math.max(bottom, c[TOP]) + Crush.poundLift(t) * fistLen * 1.2;
                // knuckles down: the fist's lowest point (half its length below the wrist) on the top of what is left
                Vec3 wrist = new Vec3(c[CX], top + fistLen * 0.5, c[CZ]);
                HandShape.Pose fist = new HandShape.Pose(at.world(wrist), at.turn(up.scale(-1)), at.turn(d.scale(-1)), handed(up.scale(-1), d.scale(-1), a),
                        fistLen, new double[]{1.25, 1.25, 1.25, 1.25, HandShape.thumbCurl(1.25)}, 0);
                yield new HandShape.Pose[]{under, fist};
            }
        };
    }

    /** A hand of a size to crush something so big (never smaller than a hand of the arms). */
    private static double grown(double needed) {
        return Math.max(HAND, Math.min(MOST, needed));
    }

    /**
     * A hand whose palm's middle is at `palm` (in the piece's own space), fingers along `forward`, the back
     * of the hand toward `back`, the thumb toward `thumb`; in the world, as the piece is now.
     */
    private static HandShape.Pose place(ClientUproot.Pose at, Vec3 palm, Vec3 forward, Vec3 back, Vec3 thumb, double len, double curl, double spread) {
        Vec3 wrist = palm.subtract(forward.scale(len * 0.22));
        int side = handed(forward, back, thumb);
        return new HandShape.Pose(at.world(wrist), at.turn(forward), at.turn(back), side, len,
                new double[]{curl, curl, curl, curl, HandShape.thumbCurl(curl)}, spread);
    }

    /** Which hand it is, for its thumb to be toward `thumb` (a hand's thumb is across its palm from its back). */
    private static int handed(Vec3 forward, Vec3 back, Vec3 thumb) {
        // (across = forward x back, turned by -side)
        return forward.cross(back).dot(thumb) > 0 ? -1 : 1;
    }

    private static Vec3 turn(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }
}
