package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The hands that tear up a piece of the world and hold it, the way a giant's would.
 *
 * <p>How it is taken goes by its shape. Anything thin enough (a block, a trunk, a post) is pinched
 * between thumb and index finger; anything wider is taken by pairs of hands against its two long
 * sides, palms flat on it and fingers hooked over its top edge, a pair to every hand's breadth of
 * its length.
 *
 * <p>Each hand has two poses, both worked out once in the piece's own space (so they ride with it
 * rigidly, and never drift or jump): one to tear it out with, reachable while the piece is still
 * in the ground (the pinch on its top edges; the hand flat on its top, fingertips dug in), and one
 * to hold it by (the pinch about its middle; the palm against its side). Where the holding pose is
 * already free, the hand takes it so from the start; otherwise it tears with the first and moves
 * over to the second as the piece comes up out of its hole. Every finger is closed until it
 * touches the piece and no further.
 *
 * <p>Against the rest of the world each frame: a finger that would go into something is bent away,
 * and if that is not enough the hand is made smaller about where it holds the piece (it holds on,
 * smaller); the arm goes round what is in its way. Nothing is hidden and nothing is refused.
 */
final class UprootHands {
    /** A hand of the legion, grown: the size every hand is, unless it must be smaller to fit. */
    static final double HAND = 0.3 * 26;
    /** How far a finger opens: a little past straight. */
    private static final double STRAIGHT = -0.25;

    /** How far a hand may press into the piece it holds (as the world sees the piece, while it is in it). */
    static final double PRESS = 0.06;
    /** How long the hands take to go over from tearing to holding, once the piece is out (ms). */
    private static final double OVER = 450;

    /** One hand's two poses in the piece's grid space (a block at local x,y,z fills x..x+1 and so on), and the point it holds by. */
    record Plan(HandShape.Pose pull, HandShape.Pose hold, Vec3 pullKeep, Vec3 keep, Style style, Vec3 axis, Vec3 pivot, double swing) {
        Plan(HandShape.Pose pull, HandShape.Pose hold, Vec3 pullKeep, Vec3 keep, Style style) {
            this(pull, hold, pullKeep, keep, style, null, null, 0);
        }
    }

    /**
     * How a piece is taken: pinched (between thumb and finger, by a hand as big as it needs); by pairs of
     * hands against its sides; by one great hand from above, as a claw takes things; or lying in one
     * great hand's palm (taken from above as by the claw, the hand going round under it as it comes up).
     */
    enum Style { PINCH, PAIRS, CLAW, PALM }

    /** The server's stages a piece goes through (as it numbers them) that take it down: carried and let down, raised and driven down. */
    static final int STAGE_CARRY = 4, STAGE_LOWER = 5, STAGE_RAISE = 9, STAGE_DROP = 10;

    /** How long a hand takes to go round a piece from above it to under it (ms): slower than going over, it goes further. */
    private static final double ROUND = 1000;

    private UprootHands() {
    }

    // ------------------------------------------------------------------ planning, once a piece

    /** The piece's own blocks, as solid, in its grid space. */
    static Contact.Solid own(ClientUproot.Piece p) {
        // (as a dense grid: it is asked about thousands of times over while the hands are worked out)
        return new Contact.Voxels(p.local);
    }

    /** How it is taken by default (with nothing about it in the way): the first of its ways. */
    static List<Plan> plan(ClientUproot.Piece p) {
        List<List<Plan>> first = new ArrayList<>();
        each(p, way -> first.add(way));
        return first.get(0);
    }

    /** Every way a piece can be taken, the likeliest first. */
    static List<List<Plan>> ways(ClientUproot.Piece p) {
        List<List<Plan>> all = new ArrayList<>();
        each(p, way -> {
            all.add(way);
            return false;
        });
        return all;
    }

    /**
     * The ways a piece can be taken, the likeliest first, each handed over as soon as it is worked out
     * (until it is told to stop: they are not all worked out unless they are all wanted): a pinch across
     * the way it is thin (or the other way, where both are thin enough), the hand coming in from either
     * end, the right hand or the left, at its full size and then smaller (a hand may be made smaller to
     * fit where a big one would not: worked out again at that size, so it still pinches it, rather than
     * squeezed smaller about it); each only if it really pinches this piece (both pads on it, nothing of
     * the hand in it). Then pairs of hands along its long sides, or its other two.
     */
    static void each(ClientUproot.Piece p, java.util.function.Predicate<List<Plan>> take) {
        Contact.Solid own = own(p);
        double ex = p.maxX - p.minX + 1, ez = p.maxZ - p.minZ + 1;
        double widest = widestPinch();
        boolean pinchable = Math.min(ex, ez) <= widest;
        if (p.local.size() == 1) {
            // a block: pinched (a hand made smaller if it must be), else pairs of hands
            if (pinches(p, own, take, new double[]{1, 0.8, 0.65, 0.52, 0.4})) return;
            pairs(p, own, take);
            return;
        }
        // more than a block (a set, a structure): by lot (the same for everyone who sees it, drawn from what
        // it is), pinched (by a hand as big as it needs), pairs of hands, or one great hand clawing it or
        // bearing it in its palm; the others after, in case the one drawn does not fit where it is
        List<Style> styles = new ArrayList<>(List.of(Style.PAIRS, Style.PINCH, Style.CLAW, Style.PALM));
        java.util.Collections.shuffle(styles, new java.util.Random(p.local.hashCode() * 31L + p.local.size()));
        for (Style style : styles) {
            boolean done = switch (style) {
                case PAIRS -> pairs(p, own, take);
                // a hand pinching it, of its own size if it can, else a great hand big enough to pinch it easily
                // (well within how wide it opens, where a pinch is clean); only up to some four times a hand's
                // size: beyond that it looks better clawing, bearing it, or as pairs
                case PINCH -> pinchable && pinches(p, own, take, new double[]{1, 0.8, 0.65, 0.52, 0.4})
                        || Math.min(ex, ez) / (widest * 0.6) <= 4 && greatPinch(p, own, take, Math.max(1.2, Math.min(ex, ez) / (widest * 0.6)));
                case CLAW -> great(p, own, take, false);
                case PALM -> great(p, own, take, true);
            };
            if (done) return;
        }
    }

    /** Pinches of it at those sizes (as a share of a hand's): across either way it is thin enough, from either end, either hand. */
    private static boolean pinches(ClientUproot.Piece p, Contact.Solid own, java.util.function.Predicate<List<Plan>> take, double[] sizes) {
        double x0 = p.minX, x1 = p.maxX + 1, z0 = p.minZ, z1 = p.maxZ + 1, h = p.maxY + 1;
        double ex = x1 - x0, ez = z1 - z0, cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
        Vec3 xAxis = new Vec3(1, 0, 0), zAxis = new Vec3(0, 0, 1);
        boolean thinX = ex <= ez;
        double widest = widestPinch();
        for (double size : sizes)
            for (int k = 0; k < 2; k++) {
                boolean acrossX = k == 0 ? thinX : !thinX;
                double t = acrossX ? ex : ez, length = acrossX ? ez : ex;
                if (t > widest * size) continue;
                Vec3 thin = acrossX ? xAxis : zAxis, along = acrossX ? zAxis : xAxis;
                for (int sign = 1; sign >= -1; sign -= 2)
                    for (int side = 1; side >= -1; side -= 2) { // the right hand or the left (only if the right one pinches it at all)
                        Plan plan = pinch(own, cx, cz, h, t, thin, along.scale(sign), h > Math.max(1.5, length * 1.2), side, size);
                        if (pinchers(own, plan.hold()) >= -0.02 && pads(own, plan.hold()) <= 0.1) {
                            if (take.test(List.of(plan))) return true;
                        } else if (side == 1) break;
                    }
            }
        return false;
    }

    /** One great hand pinching it across the way it is thin, from either end (the right hand, else the left). */
    private static boolean greatPinch(ClientUproot.Piece p, Contact.Solid own, java.util.function.Predicate<List<Plan>> take, double size) {
        double x0 = p.minX, x1 = p.maxX + 1, z0 = p.minZ, z1 = p.maxZ + 1, h = p.maxY + 1;
        double ex = x1 - x0, ez = z1 - z0, cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
        boolean thinX = ex <= ez;
        Vec3 thin = thinX ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1), along = thinX ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
        double t = Math.min(ex, ez), length = Math.max(ex, ez);
        for (int sign = 1; sign >= -1; sign -= 2) {
            Plan plan = pinch(own, cx, cz, h, t, thin, along.scale(sign), h > Math.max(1.5, length * 1.2), sign, size);
            if (pinchers(own, plan.hold()) >= -0.02 && pads(own, plan.hold()) <= 0.1 && take.test(List.of(plan))) return true;
        }
        return false;
    }

    /** Pairs of hands along its long sides, or its other two. */
    private static boolean pairs(ClientUproot.Piece p, Contact.Solid own, java.util.function.Predicate<List<Plan>> take) {
        double x0 = p.minX, x1 = p.maxX + 1, z0 = p.minZ, z1 = p.maxZ + 1, h = p.maxY + 1;
        double ex = x1 - x0, ez = z1 - z0, cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
        Vec3 xAxis = new Vec3(1, 0, 0), zAxis = new Vec3(0, 0, 1);
        boolean thinX = ex <= ez;
        for (int k = 0; k < 2; k++) {
            boolean acrossX = k == 0 ? thinX : !thinX;
            double length = acrossX ? ez : ex;
            Vec3 thin = acrossX ? xAxis : zAxis, along = acrossX ? zAxis : xAxis;
            double len = Math.max(2.5, Math.min(HAND, Math.max(h * 1.5, 2.5)));
            int pairs = Math.max(1, (int) Math.ceil(length / (len * 1.1)));
            List<Plan> plans = new ArrayList<>();
            for (int i = 0; i < pairs; i++) {
                double offset = ((i + 0.5) / pairs - 0.5) * length;
                Vec3 slice = new Vec3(cx, 0, cz).add(along.scale(offset));
                // where the piece really is in that slice of it (an L, a ring: not its bounds)
                double[] reach = extent(p, thin, along, slice, len * 0.3);
                if (reach == null) continue;
                Vec3 middle = slice.add(thin.scale((reach[0] + reach[1]) / 2 - slice.dot(thin)));
                double width = reach[1] - reach[0];
                for (int s = -1; s <= 1; s += 2) plans.add(side(own, middle, thin.scale(s), s, width, h, len));
            }
            if (!plans.isEmpty() && take.test(plans)) return true;
        }
        return false;
    }

    /**
     * One great hand, from above along either way of it, from either end: as a claw, its palm flat on the
     * top and its fingers spread and closed down over the far side, the thumb over the near one; or (in
     * its palm) the same hand gone round under it, palm up, the fingers closed up round it.
     */
    private static boolean great(ClientUproot.Piece p, Contact.Solid own, java.util.function.Predicate<List<Plan>> take, boolean palm) {
        double x0 = p.minX, x1 = p.maxX + 1, z0 = p.minZ, z1 = p.maxZ + 1, h = p.maxY + 1;
        double ex = x1 - x0, ez = z1 - z0, cx = (x0 + x1) / 2, cz = (z0 + z1) / 2;
        Vec3 up = new Vec3(0, 1, 0);
        for (int k = 0; k < 2; k++) {
            boolean longX = k == 0 ? ex >= ez : ex < ez;
            Vec3 along = longX ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
            double length = longX ? ex : ez, across = longX ? ez : ex;
            // big enough for its palm and knuckles to span it, and for its fingers to spread across it
            double len = Math.max(length / 0.43, across / 0.4);
            for (int sign = 1; sign >= -1; sign -= 2) {
                Vec3 a = along.scale(sign), centre = new Vec3(cx, 0, cz);
                Vec3 wrist = centre.subtract(a.scale(length / 2)).add(0, h + 0.042 * len + 0.01, 0);
                HandShape.Pose claw = settle(own, new HandShape.Pose(wrist, a, up, sign, len, new double[]{0.2, 0.2, 0.2, 0.2, 0.3}, 0.3), up);
                Vec3 top = centre.add(0, h, 0);
                Plan plan;
                if (!palm) plan = new Plan(claw, claw, top, top, Style.CLAW);
                else {
                    // round under it, about the line along it through its middle: palm up below it
                    Vec3 pivot = centre.add(0, h / 2, 0);
                    HandShape.Pose under = turned(claw, a, pivot, Math.PI);
                    // up under it until it bears it (under something not flat, as a tree, what is lowest there)
                    // (raised a little at a time to the first touch: raised the whole way, it would go up through it)
                    for (double rise = 0; rise <= h + 2; rise += 0.05) {
                        HandShape.Pose raised = under.moved(up.scale(rise));
                        if (Contact.Shape.of(new HandShape.Pose[]{raised}).clearance(own, Vec3.ZERO) <= 0.02) {
                            under = raised;
                            break;
                        }
                    }
                    under = settle(own, under, up.scale(-1));
                    plan = new Plan(claw, under, top, centre, Style.PALM, a, pivot, Math.PI);
                }
                if (take.test(List.of(plan))) return true;
            }
        }
        return false;
    }

    /** A pose turned so far about a line (`axis`, through `pivot`), rigidly: the hand going round. */
    static HandShape.Pose turned(HandShape.Pose pose, Vec3 axis, Vec3 pivot, double angle) {
        return new HandShape.Pose(pivot.add(turn(pose.wrist().subtract(pivot), axis, angle)), turn(pose.forward(), axis, angle).normalize(),
                turn(pose.back(), axis, angle).normalize(), pose.side(), pose.len(), pose.curl(), pose.spread());
    }

    private static Vec3 turn(Vec3 v, Vec3 axis, double angle) {
        Vec3 k = axis.normalize();
        double c = Math.cos(angle), s = Math.sin(angle);
        return v.scale(c).add(k.cross(v).scale(s)).add(k.scale(k.dot(v) * (1 - c)));
    }

    /** Across the piece (along `thin`), where its blocks begin and end in the slice of it within so far of a point along it; null if none are. */
    private static double[] extent(ClientUproot.Piece p, Vec3 thin, Vec3 along, Vec3 at, double within) {
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE, a = at.dot(along);
        for (long packed : p.local) {
            net.minecraft.core.BlockPos b = net.minecraft.core.BlockPos.of(packed);
            Vec3 c = new Vec3(b.getX() + 0.5, 0, b.getZ() + 0.5);
            if (Math.abs(c.dot(along) - a) > within + 0.5) continue;
            double across = c.dot(thin);
            lo = Math.min(lo, across - 0.5);
            hi = Math.max(hi, across + 0.5);
        }
        return lo > hi ? null : new double[]{lo, hi};
    }

    private static volatile boolean warming;

    /** The ways of pinching worked out ahead (away from the drawing), so the first piece taken does not wait for them. */
    static void warm() {
        if (warming) return;
        warming = true;
        java.util.concurrent.CompletableFuture.runAsync(UprootHands::widestPinch, net.minecraft.Util.backgroundExecutor());
    }

    /** The widest a hand pinches cleanly (measured, once): anything thicker is taken by pairs of hands. */
    private static volatile double widest = -1;

    static double widestPinch() {
        if (widest >= 0) return widest;
        // a piece so thick, a block high and a block long, pinched as any piece is: the thickest whose
        // pinch has both pads on it and nothing of the hand in it
        double best = 0.5;
        for (double t = 0.5; t <= 3.0; t += 0.25) {
            final double thick = t;
            // (made by hand: a box's intersect with one it does not touch is still a box)
            Contact.Solid slab = (x, y, z) -> {
                double x0 = Math.max(0, x), x1 = Math.min(thick, x + 1);
                return y == 0 && z == 0 && x1 - x0 > 1e-9 ? List.of(new AABB(x0, 0, 0, x1, 1, 1)) : List.of();
            };
            Plan plan = pinch(slab, t / 2, 0.5, 1, t, new Vec3(1, 0, 0), new Vec3(0, 0, 1), false, 1, 1);
            if (pinchers(slab, plan.hold()) >= -0.02 && pads(slab, plan.hold()) <= 0.1) best = t;
            else if (t >= 1) break;
        }
        widest = best + 0.01;
        return widest;
    }

    /**
     * A pinch: holding about its middle (or higher, where the hand would otherwise run into it), and
     * to tear it out with, the fingertips on its top just inside its edges.
     */
    private static Plan pinch(Contact.Solid own, double cx, double cz, double h, double t, Vec3 thin, Vec3 along, boolean tall, int side, double size) {
        Vec3 up = new Vec3(0, 1, 0);
        // of the heights and the ways in it can be taken by, the one its pads press best from (none of it in the piece)
        HandShape.Pose hold = null;
        Vec3 keep = null;
        double best = Double.MAX_VALUE;
        Vec3[] ways = tall
                ? new Vec3[]{along.add(0, 0.35, 0).normalize(), along.add(0, 0.8, 0).normalize()}
                : new Vec3[]{new Vec3(0, 1, 0), along.scale(0.35).add(0, 1, 0).normalize(), along.add(0, 0.6, 0).normalize(), along.add(0, 0.2, 0).normalize()};
        // the heights to pinch it at: about its middle and higher; a great hand first just under its top (a
        // pinch closes above its pads, so a great one pinching the middle of something would cross its top edge)
        double pad = 0.026 * HAND * size;
        double[] heights = size > 1.05
                ? new double[]{h - pad * 1.3, h - pad * 2, h * 0.85, h * 0.7, h * 0.5}
                : new double[]{h * 0.5, h * 0.7, h * 0.85};
        search:
        for (double at : heights) {
            double y = h <= 1.5 && size <= 1.05 ? h * 0.5 : Math.max(Math.min(0.5, h * 0.5), Math.min(h - Math.min(0.5, pad), at));
            Vec3 middle = new Vec3(cx, y, cz);
            for (Vec3 way : ways) {
                HandShape.Pose pose = pinchClear(own, middle, thin, way, t * 0.97, side, size);
                double off = clear(own, pose, -0.03) ? pads(own, pose) : 10 - Contact.Shape.of(new HandShape.Pose[]{pose}).clearance(own, Vec3.ZERO);
                if (off < best) {
                    best = off;
                    hold = pose;
                    keep = middle;
                }
                if (best < 0.03) break search; // (good enough: its pads press on it, nothing of it in it)
            }
        }
        // on its top: the pads resting on it well in from its two edges (nothing of them over where the
        // ground is), raised until clear of it
        Vec3 top = new Vec3(cx, h + 0.03 * HAND * size, cz);
        Vec3 above = along.scale(0.35).add(0, 1, 0).normalize();
        double inside = Math.max(0.05, t - 0.7);
        HandShape.Pose pull = pinchPose(top, thin, above, inside, side, size);
        for (int k = 0; k < 20 && pinchers(own, pull) < -0.01; k++) {
            top = top.add(up.scale(0.04));
            pull = pinchPose(top, thin, above, inside, side, size);
        }
        pull = others(own, pull);
        return new Plan(pull, hold, top, keep, Style.PINCH);
    }

    /**
     * One way a hand can pinch: how far the index finger and the thumb bend; how far apart that leaves
     * their pads; the way from the thumb's pad to the finger's, the middle between the pads' surfaces,
     * and the way from there to the palm (all in a hand along +z, its back up, its wrist at the
     * origin, of the full size).
     */
    private record Fit(double index, double thumb, double apart, Vec3 across, Vec3 middle, Vec3 body) { }

    /** Every way a hand can pinch, worked out once. */
    private static volatile List<Fit> fits;

    private static List<Fit> fits() {
        if (fits != null) return fits;
        List<Fit> all = new ArrayList<>();
        double[] pi = new double[HandShape.FINGER_POINTS * 3], ri = new double[HandShape.FINGER_POINTS];
        double[] pt = new double[HandShape.FINGER_POINTS * 3], rt = new double[HandShape.FINGER_POINTS];
        // the pads, just short of the tips: what presses on it
        int pad = HandShape.FINGER_POINTS - 2, end = pad * 3;
        for (double ci = 0.1; ci <= 1.5; ci += 0.025)
            for (double ct = 0; ct <= 1.6; ct += 0.025) {
                HandShape.Pose hand = new HandShape.Pose(Vec3.ZERO, new Vec3(0, 0, 1), new Vec3(0, 1, 0), 1, HAND,
                        new double[]{ci, 1.0, 1.0, 1.15, ct}, 0.05);
                HandShape.finger(hand, 0, pi, ri);
                HandShape.finger(hand, 4, pt, rt);
                Vec3 a = new Vec3(pi[end], pi[end + 1], pi[end + 2]), b = new Vec3(pt[end], pt[end + 1], pt[end + 2]);
                if (a.distanceTo(b) < 1e-3) continue;
                Vec3 across = a.subtract(b).normalize();
                // the middle between the pads' surfaces (the thumb's pad is the fuller)
                Vec3 middle = a.add(b).scale(0.5).add(across.scale((rt[pad] - ri[pad]) / 2));
                Vec3 body = HandShape.palm(hand).centre().subtract(middle);
                body = body.subtract(across.scale(body.dot(across)));
                // a pinch is made out before the palm, not under it
                if (body.lengthSqr() < 1e-4 || middle.z < HAND * 0.15) continue;
                all.add(new Fit(ci, ct, a.distanceTo(b) - ri[pad] - rt[pad], across, middle, body.normalize()));
            }
        all.sort(java.util.Comparator.comparingDouble(Fit::apart));
        fits = all;
        return all;
    }

    /** The pinching hand one way of pinching makes: the line between its pads across the piece, the hand on the side `from`, the pinch's middle there. */
    private static HandShape.Pose placed(Fit fit, Vec3 middle, Vec3 across, Vec3 from, int side, double size) {
        // the other hand is this one in a mirror (across its own width)
        java.util.function.UnaryOperator<Vec3> mirror = v -> side > 0 ? v : new Vec3(-v.x, v.y, v.z);
        Vec3 w1 = across.normalize(), w2 = from.subtract(w1.scale(from.dot(w1))).normalize(), w3 = w1.cross(w2);
        Vec3 e1 = mirror.apply(fit.across()), e2 = mirror.apply(fit.body()), e3 = e1.cross(e2);
        java.util.function.UnaryOperator<Vec3> turn = v -> w1.scale(v.dot(e1)).add(w2.scale(v.dot(e2))).add(w3.scale(v.dot(e3)));
        // (a hand is the same shape at any size: the whole of it scales)
        Vec3 wrist = middle.subtract(turn.apply(mirror.apply(fit.middle())).scale(size));
        return new HandShape.Pose(wrist, turn.apply(new Vec3(0, 0, 1)).normalize(), turn.apply(new Vec3(0, 1, 0)).normalize(), side, HAND * size,
                new double[]{fit.index(), 1.0, 1.0, 1.15, fit.thumb()}, 0.05);
    }

    /**
     * The best pinch of a piece so thick about a point: of the ways of pinching that leave the pads as
     * far apart as it is thick (opened a little more only if none will do), placed on it, the one whose
     * pads press on it best with nothing of the thumb, the finger or the palm in it.
     */
    private static HandShape.Pose pinchClear(Contact.Solid own, Vec3 middle, Vec3 across, Vec3 from, double gap, int side, double size) {
        HandShape.Pose best = null;
        for (double open = 0; open <= 0.4 && best == null; open += 0.1) {
            double want = (gap + open) / size, bestScore = Double.MAX_VALUE;
            List<Fit> table = fits(), near = new ArrayList<>();
            for (int i = from(table, want - 0.03); i < table.size() && table.get(i).apart() <= want + 0.03; i++) near.add(table.get(i));
            // the nearest so wide first
            final double aim = want;
            near.sort(java.util.Comparator.comparingDouble(f -> Math.abs(f.apart() - aim)));
            for (Fit fit : near) {
                HandShape.Pose pose = placed(fit, middle, across, from, side, size);
                if (pinchers(own, pose) < -0.02) continue;
                double pressed = pads(own, pose), score = pressed + Math.abs(fit.index() - 0.7) * 0.02;
                if (score < bestScore) {
                    bestScore = score;
                    best = pose;
                }
                // (nearest first: the first whose pads both press on it, with nothing in it, will do)
                if (pressed <= 0.04) break;
            }
        }
        if (best == null) best = pinchPose(middle, across, from, gap + 0.4, side, size);
        return others(own, best);
    }

    /** The first of the ways of pinching (by how far apart they leave the pads) that leaves them at least so far apart. */
    private static int from(List<Fit> table, double apart) {
        int lo = 0, hi = table.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (table.get(mid).apart() < apart) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** A pinch so wide, wherever its thumb and finger may go (for resting on a top, where nothing is in the way of them). */
    private static HandShape.Pose pinchPose(Vec3 middle, Vec3 across, Vec3 from, double gap, int side, double size) {
        gap /= size;
        // of those near enough that wide, the least bent: a finger bent far arcs out far in front of the pinch
        Fit best = null;
        List<Fit> table = fits();
        for (int i = from(table, gap - 0.05); i < table.size() && table.get(i).apart() <= gap + 0.05; i++) {
            Fit fit = table.get(i);
            if (best == null || fit.index() + fit.thumb() < best.index() + best.thumb()) best = fit;
        }
        if (best == null) for (Fit fit : table) if (best == null || Math.abs(fit.apart() - gap) < Math.abs(best.apart() - gap)) best = fit;
        return placed(best, middle, across, from, side, size);
    }

    /** The other three fingers out of the way of the piece: opened if they are in it, then let rest on it. */
    private static HandShape.Pose others(Contact.Solid own, HandShape.Pose pose) {
        double[] curls = pose.curl().clone();
        for (int f = 1; f < 4; f++) {
            while (curls[f] > 0 && Contact.clearance(own, with(pose, curls), f) < 0) curls[f] = Math.max(0, curls[f] - 0.05);
            while (curls[f] < 1.55) {
                curls[f] += 0.04;
                if (Contact.clearance(own, with(pose, curls), f) < 0) {
                    curls[f] -= 0.04;
                    break;
                }
            }
        }
        return with(pose, curls);
    }

    /** How far the farther of the two pinching pads (the last three points of thumb and finger) is from the piece. */
    private static double pads(Contact.Solid own, HandShape.Pose pose) {
        double[] p = new double[HandShape.FINGER_POINTS * 3], r = new double[HandShape.FINGER_POINTS];
        double worst = 0;
        for (int f : new int[]{0, 4}) {
            HandShape.finger(pose, f, p, r);
            double least = Double.MAX_VALUE;
            for (int k = HandShape.FINGER_POINTS - 3; k < HandShape.FINGER_POINTS; k++)
                least = Math.min(least, Contact.clearance(own, p[k * 3], p[k * 3 + 1], p[k * 3 + 2], r[k]));
            worst = Math.max(worst, least);
        }
        return worst;
    }

    /** How far the pinching thumb and finger, and the palm, are from the piece (below nothing: into it). */
    private static double pinchers(Contact.Solid own, HandShape.Pose pose) {
        double least = Math.min(Contact.clearance(own, pose, 0), Contact.clearance(own, pose, 4));
        if (least < -0.02) return least; // (the palm, looked at only for those whose thumb and finger are clear: the most of the work)
        double[] pts = HandShape.palmPoints(HandShape.palm(pose), false);
        for (int i = 0; i < pts.length; i += 3) least = Math.min(least, Contact.clearance(own, pts[i], pts[i + 1], pts[i + 2], 0));
        return least;
    }

    /**
     * One of a pair against a long side (`out` from the piece): holding, the palm flat on the side,
     * fingers up and closed over its top edge until they touch; tearing, the hand flat on the top
     * by that edge, fingertips closed down onto it.
     */
    private static Plan side(Contact.Solid own, Vec3 middle, Vec3 out, int s, double t, double h, double len) {
        Vec3 up = new Vec3(0, 1, 0);
        double face = t / 2 + 0.042 * len + 0.01;
        // how high the piece is on this side, where the hand is (stairs are low on one side and high on the other)
        h = top(own, middle.add(out.scale(t / 2 - 0.5)), len * 0.3, h);
        Vec3 wrist = middle.add(out.scale(face)).add(0, h - 0.41 * len, 0);
        HandShape.Pose hold = settle(own, new HandShape.Pose(wrist, up, out, s, len, new double[]{0.1, 0.1, 0.1, 0.1, 0.35}, 0.05), out);
        // on the top, the wrist just in from the edge (the whole hand over the piece, none of it over the ground)
        Vec3 onTop = middle.add(out.scale(t / 2 - 0.04 * len)).add(0, h + 0.042 * len + 0.01, 0);
        HandShape.Pose pull = settle(own, new HandShape.Pose(onTop, out.scale(-1), up, s, len, new double[]{0.1, 0.1, 0.1, 0.1, 0.35}, 0.05), up);
        return new Plan(pull, hold, middle.add(out.scale(t / 2 - 0.3)).add(0, h, 0), middle.add(out.scale(t / 2)).add(0, h, 0), Style.PAIRS);
    }

    /** The top of the piece's blocks in the column nearest a point, within so far of it (as high as it is at most). */
    private static double top(Contact.Solid own, Vec3 at, double within, double most) {
        double best = 0;
        int r = (int) Math.ceil(within);
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++)
                for (int y = (int) most - 1; y >= 0; y--) {
                    if (own.boxes((int) Math.floor(at.x) + dx, y, (int) Math.floor(at.z) + dz).isEmpty()) continue;
                    best = Math.max(best, y + 1);
                    break;
                }
        return best == 0 ? most : best;
    }

    /**
     * A hand laid on the piece for good: every finger (the thumb too) opened if it is in the piece and
     * then closed until it touches it; whatever is still in it (the palm's own fullness) taken out by
     * moving the hand straight off the piece (`off`, the way out of the surface it lies on).
     */
    private static HandShape.Pose settle(Contact.Solid own, HandShape.Pose pose, Vec3 off) {
        // over again until it holds: a hand moved off the piece may find a finger closed into it that was not before
        for (int round = 0; round < 4; round++) {
            double[] curls = pose.curl().clone();
            for (int f = 0; f < 5; f++) {
                HandShape.Pose now = with(pose, curls);
                // opened as far as a finger opens: a little past straight (laid flat, a finger straightens out
                // of the bend it has at rest, and the little ones bend most at rest)
                while (curls[f] > STRAIGHT && Contact.clearance(own, now, f) < 0) {
                    curls[f] = Math.max(STRAIGHT, curls[f] - 0.05);
                    now = with(pose, curls);
                }
            }
            pose = closed(own, with(pose, curls));
            double into = Contact.Shape.of(new HandShape.Pose[]{pose}).clearance(own, Vec3.ZERO);
            if (into >= -0.005) break;
            pose = pose.moved(off.scale(-into + 0.01));
        }
        return pose;
    }

    private static HandShape.Pose with(HandShape.Pose pose, double[] curls) {
        return new HandShape.Pose(pose.wrist(), pose.forward(), pose.back(), pose.side(), pose.len(), curls.clone(), pose.spread());
    }

    /**
     * Each finger closed toward the palm until it would go into the piece, and left just short of that; or,
     * if it finds nothing to close on, as far as a hand hooks over an edge (a little past square), not
     * curled right round under what it holds.
     */
    private static HandShape.Pose closed(Contact.Solid own, HandShape.Pose pose) {
        double[] curls = pose.curl().clone();
        for (int f = 0; f < 5; f++) {
            double most = f == 4 ? 0.6 : 0.75;
            while (curls[f] < most) {
                curls[f] += 0.04;
                HandShape.Pose next = new HandShape.Pose(pose.wrist(), pose.forward(), pose.back(), pose.side(), pose.len(), curls, pose.spread());
                if (Contact.clearance(own, next, f) < 0) {
                    curls[f] -= 0.04;
                    break;
                }
            }
        }
        return new HandShape.Pose(pose.wrist(), pose.forward(), pose.back(), pose.side(), pose.len(), curls, pose.spread());
    }

    private static boolean clear(Contact.Solid solid, HandShape.Pose pose, double allowed) {
        return Contact.Shape.of(new HandShape.Pose[]{pose}).clearance(solid, Vec3.ZERO) >= allowed;
    }

    // ------------------------------------------------------------------ every frame

    /** A pose in the piece's grid space, where it is in the world now. */
    static HandShape.Pose placed(ClientUproot.Pose at, HandShape.Pose local) {
        Vec3 wrist = at.world(local.wrist().subtract(0.5, 0, 0.5));
        return new HandShape.Pose(wrist, at.turn(local.forward()).normalize(), at.turn(local.back()).normalize(), local.side(),
                local.len() * at.scale(), local.curl(), local.spread());
    }

    /** Between two poses of one hand (the way it points turned between theirs, square again). */
    static HandShape.Pose blend(HandShape.Pose a, HandShape.Pose b, double k) {
        if (k <= 0) return a;
        if (k >= 1) return b;
        Vec3 forward = a.forward().lerp(b.forward(), k);
        if (forward.lengthSqr() < 1e-6) forward = k < 0.5 ? a.forward() : b.forward();
        forward = forward.normalize();
        Vec3 back = a.back().lerp(b.back(), k);
        back = back.subtract(forward.scale(back.dot(forward)));
        if (back.lengthSqr() < 1e-6) back = (k < 0.5 ? a.back() : b.back()).subtract(forward.scale((k < 0.5 ? a.back() : b.back()).dot(forward)));
        back = back.normalize();
        double[] curls = new double[5];
        for (int f = 0; f < 5; f++) curls[f] = a.curl()[f] + (b.curl()[f] - a.curl()[f]) * k;
        return new HandShape.Pose(a.wrist().lerp(b.wrist(), k), forward, back, k < 0.5 ? a.side() : b.side(),
                a.len() + (b.len() - a.len()) * k, curls, a.spread() + (b.spread() - a.spread()) * k);
    }

    /** Where its hands are now, as they are drawn: between tearing and holding, kept out of the world. */
    static List<HandShape.Pose> poses(ClientUproot.Piece p, ClientUproot.Pose at, Contact.Solid world, long now) {
        List<HandShape.Pose> out = new ArrayList<>();
        if (p.local.isEmpty()) return out;
        if (p.plans == null) {
            // worked out away from the drawing (it takes a moment), while the arms are still coming out of the
            // air: with a world of its own to look at (what the drawing looks things up in is not for two at once)
            if (p.planning == null) {
                ClientUproot.Piece copy = copy(p);
                java.util.function.Supplier<Contact.Solid> look = lookAround;
                Contact.Solid there = look == null ? world : look.get();
                p.planning = java.util.concurrent.CompletableFuture.supplyAsync(() -> choose(copy, at, there), net.minecraft.Util.backgroundExecutor());
            }
            if (!p.planning.isDone()) return out;
            try {
                p.plans = p.planning.getNow(null);
            } catch (RuntimeException failed) {
                p.plans = null;
            }
            // nothing worked out (or it failed): pairs of hands, which there always are
            if (p.plans == null || p.plans.isEmpty()) {
                List<List<Plan>> fallback = new ArrayList<>();
                pairs(p, own(p), way -> fallback.add(way));
                p.plans = fallback.isEmpty() ? List.of() : fallback.get(0);
            }
            if (p.plans.isEmpty()) return out;
        }
        // already free to be held as it is (a house standing on the ground): held so from the start
        if (p.holdFree == null) {
            boolean free = true;
            for (Plan plan : p.plans) free &= clear(world, placed(at, plan.hold()), -0.02);
            p.holdFree = free;
        }
        // over to holding it once it is out far enough for that to be free (never while it would still go into the ground)
        if (!p.holdFree && p.tornAt >= 0 && p.holdFrom < 0) {
            boolean free = true;
            for (Plan plan : p.plans) free &= clear(world, placed(at, plan.hold()), -0.02);
            if (free || now - p.tornAt > 1500) p.holdFrom = now;
        }
        double over = p.holdFree ? 1 : p.holdFrom < 0 ? 0 : Math.min(1, (now - p.holdFrom) / OVER);
        // carried to be set down, or raised to be driven down: every hand back on top of it first (holding it
        // from under or from its sides, a hand would be between it and the ground)
        int stage = p.last == null ? -1 : p.last.stage();
        boolean down = stage == STAGE_CARRY || stage == STAGE_LOWER || stage == STAGE_RAISE || stage == STAGE_DROP;
        if (down && p.backFrom < 0) p.backFrom = now;
        if (!down) p.backFrom = -1;
        double back = p.backFrom < 0 ? 1 : Math.max(0, 1 - (now - p.backFrom) / ROUND);
        over = Math.min(over, back);
        over = over * over * (3 - 2 * over);
        for (Plan plan : p.plans) {
            HandShape.Pose hand;
            Vec3 keep;
            if (plan.swing() != 0) {
                // going round the piece (never through it): turned about it as far as it has got, its fingers
                // closing as they will be at the end
                double round = p.holdFree ? 1 : p.holdFrom < 0 ? 0 : Math.min(1, (now - p.holdFrom) / ROUND);
                round = Math.min(round, back); // (back round on top, to be set down)
                round = round * round * (3 - 2 * round);
                HandShape.Pose going = turned(plan.pull(), plan.axis(), plan.pivot(), plan.swing() * round);
                double[] curls = new double[5];
                for (int f = 0; f < 5; f++) curls[f] = plan.pull().curl()[f] + (plan.hold().curl()[f] - plan.pull().curl()[f]) * round;
                // (and settled onto it as it is at the end, little by little on the way)
                Vec3 shift = plan.hold().wrist().subtract(turned(plan.pull(), plan.axis(), plan.pivot(), plan.swing()).wrist()).scale(round);
                hand = placed(at, with(going.moved(shift), curls));
                keep = plan.pullKeep().lerp(plan.keep(), round);
            } else {
                hand = blend(placed(at, plan.pull()), placed(at, plan.hold()), over);
                keep = plan.pullKeep().lerp(plan.keep(), over);
            }
            // against the world: a finger that would go into something opens (as a hand setting something down
            // lets go), and only if that is not enough is the hand kept out otherwise
            hand = Contact.keepOut(world, open(world, hand), at.world(keep.subtract(0.5, 0, 0.5)));
            out.add(steady(p, out.size(), hand));
        }
        return out;
    }

    /**
     * Where a planning, away from the drawing, looks at the world (each one its own; null: at the world it
     * is drawn against, which must then be safe to share, as a test's is).
     */
    static java.util.function.Supplier<Contact.Solid> lookAround;

    /** Each finger that would go into something opened, as far as a finger opens, until it would not. */
    private static HandShape.Pose open(Contact.Solid world, HandShape.Pose hand) {
        double[] curls = hand.curl().clone();
        boolean changed = false;
        for (int f = 0; f < 5; f++) {
            while (curls[f] > STRAIGHT && Contact.clearance(world, with(hand, curls), f) < 0) {
                curls[f] = Math.max(STRAIGHT, curls[f] - 0.05);
                changed = true;
            }
        }
        return changed ? with(hand, curls) : hand;
    }

    /**
     * A hand as drawn, steadied from one drawing to the next: its fingers close, and it grows, so much at
     * most at a time (what keeps it out of the world changes by steps; drawn so, its fingers would snap);
     * opening and shrinking out of the way of something are not held back.
     */
    private static HandShape.Pose steady(ClientUproot.Piece p, int index, HandShape.Pose hand) {
        if (p.drawn == null || p.drawn.length != p.plans.size()) p.drawn = new HandShape.Pose[p.plans.size()];
        HandShape.Pose last = p.drawn[index];
        if (last != null) {
            double[] curls = hand.curl().clone();
            // (closing and growing gently; opening and shrinking, to get out of the way of something, at once)
            for (int f = 0; f < 5; f++) curls[f] = last.curl()[f] + Math.min(0.08, curls[f] - last.curl()[f]);
            double len = last.len() + Math.max(-0.2 * last.len(), Math.min(0.04 * last.len(), hand.len() - last.len()));
            // (smaller or larger about where it holds on: the wrist moves with the size by as much as it changed)
            Vec3 wrist = hand.wrist().add(hand.forward().scale((hand.len() - len) * 0.3));
            hand = new HandShape.Pose(wrist, hand.forward(), hand.back(), hand.side(), len, curls, hand.spread());
        }
        p.drawn[index] = hand;
        return hand;
    }

    /** What planning needs of a piece, apart from it (the piece itself may change while it is worked out). */
    private static ClientUproot.Piece copy(ClientUproot.Piece p) {
        ClientUproot.Piece c = new ClientUproot.Piece();
        c.local.addAll(p.local);
        c.minX = p.minX;
        c.maxX = p.maxX;
        c.minZ = p.minZ;
        c.maxZ = p.maxZ;
        c.maxY = p.maxY;
        return c;
    }

    /** A pose in the world, back in the piece's grid space (where it is as the piece is now). */
    static HandShape.Pose local(ClientUproot.Pose at, HandShape.Pose world) {
        return new HandShape.Pose(at.local(world.wrist()).add(0.5, 0, 0.5), at.unturn(world.forward()).normalize(), at.unturn(world.back()).normalize(),
                world.side(), world.len() / at.scale(), world.curl(), world.spread());
    }

    /**
     * Of the ways to take it, the likeliest that works where it is: the hands, as they will be drawn
     * (kept out of the world), go into nothing, are not made much smaller to do so, and still lie on
     * the piece and not in it. If none does, the one that comes nearest.
     */
    private static List<Plan> choose(ClientUproot.Piece p, ClientUproot.Pose at, Contact.Solid world) {
        Contact.Solid own = own(p);
        Object[] best = {null, -Double.MAX_VALUE};
        each(p, way -> {
            double worst = Double.MAX_VALUE;
            List<Plan> fitted = new ArrayList<>(way.size());
            for (Plan plan : way) {
                // what it tears it out with, laid where the piece is now, in the world about it (the piece in it):
                // each finger closed until it touches the piece or the ground, whichever first, and stopped there
                HandShape.Pose pose = placed(at, plan.pull());
                // (a pinch only opens what would go into something; the others then close again until they touch;
                // none is moved off what it holds)
                HandShape.Pose laid = open(world, pose);
                if (plan.style() != Style.PINCH) laid = closed(world, laid);
                HandShape.Pose kept = Contact.keepOut(world, laid, at.world(plan.pullKeep().subtract(0.5, 0, 0.5)));
                double free = Contact.Shape.of(new HandShape.Pose[]{kept}).clearance(world, Vec3.ZERO);
                double onIt = Contact.Shape.of(new HandShape.Pose[]{local(at, kept)}).clearance(own, Vec3.ZERO);
                double small = kept.len() / pose.len();
                // how far it is from working: into the world, made smaller, off the piece, into it (beyond pressing it)
                double score = Math.min(free + 0.02, 0) + Math.min(small - 0.75, 0) - Math.max(onIt - 0.15, 0) + Math.min(onIt + PRESS + 0.03, 0);
                worst = Math.min(worst, score);
                fitted.add(new Plan(local(at, kept), plan.hold(), plan.pullKeep(), plan.keep(), plan.style(), plan.axis(), plan.pivot(), plan.swing()));
            }
            if (best[0] == null || worst > (double) best[1]) {
                best[0] = fitted;
                best[1] = worst;
            }
            return worst >= 0; // the first that works is the one
        });
        @SuppressWarnings("unchecked") List<Plan> chosen = (List<Plan>) best[0];
        return chosen;
    }

    static void append(ClientArms.Frame frame, ClientUproot.Piece p, ClientUproot.Pose at, double grown, double clock, Vec3 cam,
                       Contact.Solid world, long now) {
        int index = 0;
        for (HandShape.Pose hand : poses(p, at, world, now)) arm(frame, hand, grown, clock, index++, cam, world);
    }

    /** Its arm, out of the air above and behind it, coming into the wrist along the hand, round whatever is in the way. */
    private static void arm(ClientArms.Frame frame, HandShape.Pose hand, double grown, double clock, int index, Vec3 cam, Contact.Solid world) {
        double len = hand.len();
        Vec3 wrist = hand.wrist(), forward = hand.forward(), back = hand.back();
        Vec3 root = wrist.add(back.scale(len * 0.9)).add(0, len * 0.9, 0).subtract(forward.scale(len * 0.3));
        Vec3 c = wrist.subtract(forward.scale(len * 0.35));
        Vec3 b = root.lerp(c, 0.5).add(0, len * 0.2, 0);
        Vec3[] way = Contact.clearArm(world, root, b, c, wrist, 0.03 * len, 0.85);
        ClientArms.arm(frame, way[0], way[1], way[2], wrist, len / 0.3, clock, index * 1.7, grown, cam);
        ClientArms.hand(frame, hand, grown, way[0], cam);
        frame.puffs.add(new ClientArms.Puff(way[0].subtract(cam), 0.18 * len * grown, (float) (0.4 * grown)));
    }
}
