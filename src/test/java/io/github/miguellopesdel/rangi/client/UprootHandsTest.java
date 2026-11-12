package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hands on pieces of every kind torn up: a block flush with the ground and one on it, a trunk,
 * a tree, a house, a buried lump, a wall, stairs, a big building. In the ground and lifted, turned
 * and tilted, they go into nothing, they go into the piece no further than a squeeze, and they
 * touch it (a pinch from both sides; a pair of hands on its two sides).
 */
class UprootHandsTest {
    /** Every failing case at once (the whole picture, not only the first). */
    private static final class Failures {
        final List<String> all = new ArrayList<>();
        void check(boolean ok, String what) { if (!ok) all.add(what); }
        void report() { assertTrue(all.isEmpty(), all.size() + " failing:\n  " + String.join("\n  ", all)); }
    }

    /** What a piece is (its blocks in the world) and whether the ground is about it. */
    private record Case(String name, List<BlockPos> blocks) { }

    private static List<Case> cases() {
        Map<String, Consumer<List<BlockPos>>> made = new LinkedHashMap<>();
        made.put("a block of the ground", b -> b.add(new BlockPos(0, 63, 0)));
        made.put("a block on the ground", b -> b.add(new BlockPos(0, 64, 0)));
        made.put("a trunk", b -> { for (int y = 64; y < 70; y++) b.add(new BlockPos(0, y, 0)); });
        made.put("a tree", b -> {
            for (int y = 64; y < 69; y++) b.add(new BlockPos(0, y, 0));
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 68; y < 70; y++) if (x != 0 || z != 0 || y == 69) b.add(new BlockPos(x, y, z));
        });
        made.put("a house", b -> {
            for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) for (int y = 64; y < 69; y++)
                if (x == 0 || x == 6 || z == 0 || z == 6 || y == 68) b.add(new BlockPos(x, y, z));
        });
        made.put("a lump of the ground", b -> {
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) for (int y = 57; y < 64; y++)
                if (x * x + z * z + (y - 63) * (y - 63) * 0.6 <= 17) b.add(new BlockPos(x, y, z));
        });
        made.put("a wall", b -> { for (int x = 0; x < 9; x++) for (int y = 64; y < 67; y++) b.add(new BlockPos(x, y, 0)); });
        made.put("stairs", b -> { for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) for (int y = 64; y < 64 + 4 - x; y++) b.add(new BlockPos(x, y, z)); });
        made.put("a big building", b -> {
            for (int x = 0; x < 21; x++) for (int z = 0; z < 13; z++) for (int y = 64; y < 72; y++)
                if (x == 0 || x == 20 || z == 0 || z == 12 || y == 64 || y == 71) b.add(new BlockPos(x, y, z));
        });
        // at the edges of how they are taken, and awkward ones
        made.put("a 2x2 column", b -> { for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) for (int y = 64; y < 67; y++) b.add(new BlockPos(x, y, z)); });
        made.put("a 2x2 tower", b -> { for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) for (int y = 64; y < 74; y++) b.add(new BlockPos(x, y, z)); });
        made.put("a low 3x3 slab", b -> { for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) b.add(new BlockPos(x, 64, z)); });
        made.put("an L", b -> { for (int x = 0; x < 6; x++) for (int y = 64; y < 66; y++) b.add(new BlockPos(x, y, 0));
            for (int z = 1; z < 6; z++) for (int y = 64; y < 66; y++) b.add(new BlockPos(0, y, z)); });
        made.put("a ring", b -> { for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) if (x == 0 || x == 6 || z == 0 || z == 6) b.add(new BlockPos(x, 64, z)); });
        made.put("a tall pillar", b -> { for (int y = 64; y < 84; y++) b.add(new BlockPos(0, y, 0)); });
        List<Case> out = new ArrayList<>();
        made.forEach((name, fill) -> { List<BlockPos> b = new ArrayList<>(); fill.accept(b); out.add(new Case(name, b)); });
        return out;
    }

    /** The piece as a client has it (laid out about its origin as the server lays it out). */
    private static ClientUproot.Piece piece(Case c) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : c.blocks()) {
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minY = Math.min(minY, p.getY()); minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }
        BlockPos origin = new BlockPos((minX + maxX) >> 1, minY, (minZ + maxZ) >> 1);
        ClientUproot.Piece p = new ClientUproot.Piece();
        p.origin = origin;
        p.minX = p.minZ = p.maxY = Integer.MAX_VALUE;
        p.maxX = p.maxZ = Integer.MIN_VALUE;
        p.maxY = Integer.MIN_VALUE;
        for (BlockPos b : c.blocks()) {
            BlockPos l = b.subtract(origin);
            p.local.add(l.asLong());
            p.blocks.add(b.asLong());
            p.minX = Math.min(p.minX, l.getX()); p.maxX = Math.max(p.maxX, l.getX());
            p.minZ = Math.min(p.minZ, l.getZ()); p.maxZ = Math.max(p.maxZ, l.getZ());
            p.maxY = Math.max(p.maxY, l.getY());
        }
        return p;
    }

    /**
     * Ground below 64, as the hands see it: while the piece is in it, its own blocks are there too (as
     * the game gives them, a little drawn in); once it is out, its hole is empty.
     */
    private static Contact.Solid ground(ClientUproot.Piece p, boolean inIt) {
        Contact.Solid earth = (x, y, z) -> y < 64 && !p.blocks.contains(BlockPos.asLong(x, y, z))
                ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();
        return inIt ? ClientUproot.without(earth, p.blocks) : earth;
    }

    /** Its hands, once they are worked out (that is done away from the drawing; here it is waited for). */
    private static List<HandShape.Pose> poses(ClientUproot.Piece p, ClientUproot.Pose at, Contact.Solid world, long now) {
        List<HandShape.Pose> hands = UprootHands.poses(p, at, world, now);
        if (hands.isEmpty() && p.planning != null) {
            p.planning.join();
            hands = UprootHands.poses(p, at, world, now);
        }
        return hands;
    }

    private static double clearance(Contact.Solid solid, HandShape.Pose hand) {
        return Contact.Shape.of(new HandShape.Pose[]{hand}).clearance(solid, Vec3.ZERO);
    }

    @Test
    void inTheGroundOrLiftedTheHandsGoIntoNothingAndHoldThePiece() {
        Failures f = new Failures();
        for (Case c : cases()) {
            for (int lifted = 0; lifted < 2; lifted++) {
                for (float yaw : lifted == 0 ? new float[]{0} : new float[]{0, 0.7F, (float) (Math.PI / 2), 2.9F}) {
                    ClientUproot.Piece p = piece(c);
                    p.tornAt = lifted == 0 ? -1 : 0;
                    Vec3 pos = Vec3.atBottomCenterOf(p.origin).add(0, lifted * 30, 0);
                    ClientUproot.Pose at = new ClientUproot.Pose(pos, yaw, lifted * 0.04F, lifted * -0.03F, 1);
                    Contact.Solid world = ground(p, lifted == 0);
                    List<HandShape.Pose> hands = poses(p, at, world, 100_000);
                    String what = c.name() + (lifted == 0 ? ", in the ground" : ", lifted, turned " + yaw);
                    f.check(!hands.isEmpty(), "no hand on " + what);
                    for (int i = 0; i < hands.size(); i++) {
                        double into = clearance(world, hands.get(i));
                        f.check(into >= -0.02, "hand " + i + " goes " + String.format("%.3f", -into) + " into the world, on " + what
                                + " (made " + String.format("%.2f", hands.get(i).len() / UprootHands.HAND) + " of its size)");
                        double inPiece = clearance(UprootHands.own(p), UprootHands.local(at, hands.get(i)));
                        f.check(inPiece >= -(UprootHands.PRESS + 0.03), "hand " + i + " goes " + String.format("%.3f", -inPiece) + " into the piece, on " + what);
                    }
                }
            }
        }
        f.report();
    }

    @Test
    void everyHandTouchesThePieceAndGoesNoFurtherInThanASqueeze() {
        Failures f = new Failures();
        for (Case c : cases()) {
            ClientUproot.Piece p = piece(c);
            Contact.Solid own = UprootHands.own(p);
            for (UprootHands.Plan plan : UprootHands.plan(p)) {
                for (HandShape.Pose pose : new HandShape.Pose[]{plan.pull(), plan.hold()}) {
                    double gap = clearance(own, pose);
                    String which = c.name() + (pose == plan.pull() ? " (tearing)" : " (holding)");
                    f.check(gap >= -0.04, "a hand goes " + String.format("%.3f", -gap) + " into " + which);
                    f.check(gap <= 0.12, "a hand stands " + String.format("%.3f", gap) + " off " + which);
                }
            }
        }
        f.report();
    }

    @Test
    void aThinPieceIsPinchedFromTwoSidesAndAWideOneHeldByPairsAlongItsSides() {
        for (Case c : cases()) {
            ClientUproot.Piece p = piece(c);
            List<UprootHands.Plan> plans = UprootHands.plan(p);
            double ex = p.maxX - p.minX + 1, ez = p.maxZ - p.minZ + 1;
            // a block alone is pinched; anything more is taken by lot (and a pinch only if it really holds it)
            if (c.blocks().size() == 1) assertTrue(plans.size() == 1 && plans.get(0).style() == UprootHands.Style.PINCH, c.name() + " not pinched by one hand");
            if (plans.get(0).style() == UprootHands.Style.PINCH) {
                // thumb and index tips on opposite sides of it, each against it
                HandShape.Pose hold = plans.get(0).hold();
                double[] pi = new double[39], ri = new double[13], pt = new double[39], rt = new double[13];
                HandShape.finger(hold, 0, pi, ri);
                HandShape.finger(hold, 4, pt, rt);
                Vec3 a = new Vec3(pi[36], pi[37], pi[38]), b = new Vec3(pt[36], pt[37], pt[38]), keep = plans.get(0).keep();
                assertTrue(a.subtract(keep).dot(b.subtract(keep)) < 0, c.name() + ": thumb and finger on one side");
                // each pressing on it with the pad of its tip (the last three points of it)
                Contact.Solid own = UprootHands.own(p);
                double finger = 9, thumb = 9;
                for (int k = 10; k < 13; k++) {
                    finger = Math.min(finger, Contact.clearance(own, pi[k * 3], pi[k * 3 + 1], pi[k * 3 + 2], ri[k]));
                    thumb = Math.min(thumb, Contact.clearance(own, pt[k * 3], pt[k * 3 + 1], pt[k * 3 + 2], rt[k]));
                }
                assertTrue(finger < 0.1, c.name() + ": the finger is " + finger + " off it");
                assertTrue(thumb < 0.1, c.name() + ": the thumb is " + thumb + " off it");
            } else if (plans.get(0).style() == UprootHands.Style.PAIRS) {
                assertTrue(plans.size() >= 2 && plans.size() % 2 == 0, c.name() + " not held by pairs");
                double length = Math.max(ex, ez);
                assertTrue(plans.size() / 2 >= Math.ceil(length / (UprootHands.HAND * 1.1)), c.name() + ": too few pairs for its length");
            }
        }
    }

    /** The ground, and a hill standing right against one side of the piece (x below 0, up to 70). */
    private static Contact.Solid hill(ClientUproot.Piece p, boolean inIt) {
        Contact.Solid earth = (x, y, z) -> (x < 0 && y < 70) || (y < 64 && !p.blocks.contains(BlockPos.asLong(x, y, z)))
                ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();
        return inIt ? ClientUproot.without(earth, p.blocks) : earth;
    }

    @Test
    void againstAHillTheHandsStillGoIntoNothingAndStillHoldOn() {
        Failures f = new Failures();
        for (String name : new String[]{"a house", "a trunk", "a block on the ground", "a wall"}) {
            Case c = cases().stream().filter(k -> k.name().equals(name)).findFirst().orElseThrow();
            // set so its lowest x is right against the hill
            int minX = c.blocks().stream().mapToInt(BlockPos::getX).min().orElse(0);
            List<BlockPos> moved = c.blocks().stream().map(b -> b.offset(-minX, 0, 0)).toList();
            ClientUproot.Piece p = piece(new Case(name, moved));
            Contact.Solid world = hill(p, true);
            ClientUproot.Pose at = new ClientUproot.Pose(Vec3.atBottomCenterOf(p.origin), 0, 0, 0, 1);
            List<HandShape.Pose> hands = poses(p, at, world, 100_000);
            Contact.Solid own = (x, y, z) -> p.blocks.contains(BlockPos.asLong(x, y, z)) ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();
            for (int i = 0; i < hands.size(); i++) {
                double into = clearance(world, hands.get(i)), off = clearance(own, hands.get(i));
                f.check(into >= -0.02, name + " against a hill: hand " + i + " goes " + String.format("%.3f", -into) + " into it");
                f.check(off <= 0.15, name + " against a hill: hand " + i + " stands " + String.format("%.3f", off) + " off the piece");
                f.check(off >= -(UprootHands.PRESS + 0.03), name + " against a hill: hand " + i + " goes " + String.format("%.3f", -off) + " into the piece");
            }
        }
        f.report();
    }

    @Test
    void tornOutAndLiftedTheHandsMoveSmoothlyFrameToFrame() {
        Failures f = new Failures();
        for (Case c : cases()) {
            ClientUproot.Piece p = piece(c);
            p.tornAt = 0;
            Vec3 start = Vec3.atBottomCenterOf(p.origin);
            List<HandShape.Pose> before = null;
            double worstWrist = 0, worstCurl = 0, worstSize = 0;
            // a frame at 60 a second for a second: the piece comes up out of its hole (4 blocks in 0.6 s) and turns a little
            for (int frame = 0; frame <= 60; frame++) {
                long now = frame * 1000L / 60;
                double t = Math.min(1, now / 600.0), rise = 4 * t * t * (3 - 2 * t);
                ClientUproot.Pose at = new ClientUproot.Pose(start.add(0, rise, 0), (float) (0.3 * t), 0, 0, 1);
                // the ground about it, with its hole (its blocks are gone from it now)
                Contact.Solid world = ground(p, false);
                List<HandShape.Pose> hands = poses(p, at, world, now);
                if (before != null && before.size() == hands.size()) {
                    for (int i = 0; i < hands.size(); i++) {
                        HandShape.Pose a = before.get(i), b = hands.get(i);
                        // a jump is moving far for the size of the hand (a great hand going round moves far, smoothly)
                        worstWrist = Math.max(worstWrist, a.wrist().distanceTo(b.wrist()) / Math.max(1, a.len() / 15));
                        worstSize = Math.max(worstSize, Math.abs(a.len() - b.len()) / a.len());
                        for (int k = 0; k < 5; k++) worstCurl = Math.max(worstCurl, Math.abs(a.curl()[k] - b.curl()[k]));
                    }
                }
                before = hands;
            }
            // the piece itself moves up to about a tenth of a block a frame: a hand may move a few times that, no more
            f.check(worstWrist < 0.6, c.name() + ": a wrist jumps " + String.format("%.2f", worstWrist) + " in a frame");
            f.check(worstCurl < 0.25, c.name() + ": a finger snaps " + String.format("%.2f", worstCurl) + " in a frame");
            f.check(worstSize < 0.12, c.name() + ": a hand changes size by " + String.format("%.0f%%", worstSize * 100) + " in a frame");
        }
        f.report();
    }

    @Test
    void workingOutHowToTakeEvenABigPieceIsQuick() {
        for (Case c : cases()) {
            ClientUproot.Piece p = piece(c);
            long t0 = System.nanoTime();
            UprootHands.plan(p);
            double ms = (System.nanoTime() - t0) / 1e6;
            assertTrue(ms < 400, c.name() + " took " + ms + " ms to plan");
        }
    }

    @Test
    void inTheWorldABlockIsStillPinchedNotTakenByPairs() {
        for (String name : new String[]{"a block of the ground", "a block on the ground"}) {
            Case c = cases().stream().filter(k -> k.name().equals(name)).findFirst().orElseThrow();
            for (boolean byHill : new boolean[]{false, true}) {
                int minX = c.blocks().stream().mapToInt(BlockPos::getX).min().orElse(0);
                ClientUproot.Piece p = piece(byHill ? new Case(name, c.blocks().stream().map(b -> b.offset(-minX, 0, 0)).toList()) : c);
                Contact.Solid world = byHill ? hill(p, true) : ground(p, true);
                ClientUproot.Pose at = new ClientUproot.Pose(Vec3.atBottomCenterOf(p.origin), 0, 0, 0, 1);
                assertTrue(poses(p, at, world, 0).size() == 1, name + (byHill ? " against a hill" : "") + " is not pinched");
            }
        }
    }

    @Test
    void setDownTheHandsGoIntoNothingAndMoveSmoothly() {
        Failures f = new Failures();
        for (Case c : cases()) {
            ClientUproot.Piece p = piece(c);
            p.tornAt = 0;
            // carried over somewhere else and let down on level ground there, square on (as it is set down)
            Vec3 there = new Vec3(40.5, 64, 40.5);
            Contact.Solid world = (x, y, z) -> y < 64 ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();
            // (carried there first, as the server says: a hand under it goes back round on top meanwhile)
            p.last = new io.github.miguellopesdel.rangi.network.UprootMovePacket(0, there, 0, 0, 0, 1, 0, -1, UprootHands.STAGE_CARRY, 1, false, -1, 0);
            poses(p, new ClientUproot.Pose(there.add(0, 6, 0), 0, 0, 0, 1), world, 5_000);
            poses(p, new ClientUproot.Pose(there.add(0, 6, 0), 0, 0, 0, 1), world, 9_000);
            p.last = new io.github.miguellopesdel.rangi.network.UprootMovePacket(0, there, 0, 0, 0, 1, 0, -1, UprootHands.STAGE_LOWER, 1, false, -1, 0);
            List<HandShape.Pose> before = null;
            double worstInto = 0, worstWrist = 0, worstSize = 0;
            // (a jump is moving far for the size of the hand: a great hand going round moves far, smoothly)
            for (int frame = 0; frame <= 60; frame++) {
                double t = frame / 60.0;
                ClientUproot.Pose at = new ClientUproot.Pose(there.add(0, 3 * (1 - t), 0), 0, 0, 0, 1);
                List<HandShape.Pose> hands = poses(p, at, world, 10_000 + frame * 16L);
                for (HandShape.Pose hand : hands) worstInto = Math.min(worstInto, clearance(world, hand));
                if (before != null && before.size() == hands.size())
                    for (int i = 0; i < hands.size(); i++) {
                        worstWrist = Math.max(worstWrist, before.get(i).wrist().distanceTo(hands.get(i).wrist()) / Math.max(1, before.get(i).len() / 15));
                        worstSize = Math.max(worstSize, Math.abs(before.get(i).len() - hands.get(i).len()) / before.get(i).len());
                    }
                before = hands;
            }
            f.check(worstInto >= -0.02, c.name() + " set down: a hand goes " + String.format("%.3f", -worstInto) + " into the ground");
            f.check(worstWrist < 0.6, c.name() + " set down: a wrist jumps " + String.format("%.2f", worstWrist) + " in a frame");
            f.check(worstSize < 0.12, c.name() + " set down: a hand changes size by " + String.format("%.0f%%", worstSize * 100) + " in a frame");
        }
        f.report();
    }

    @Test
    void aBigPieceIsTakenByLotTheSameForEveryoneAndEveryWayComesUp() {
        java.util.Set<UprootHands.Style> seen = java.util.EnumSet.noneOf(UprootHands.Style.class);
        for (int w = 3; w <= 14; w++)
            for (int d = 3; d <= 9; d += 3) {
                List<BlockPos> blocks = new ArrayList<>();
                for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) for (int y = 64; y < 67; y++) blocks.add(new BlockPos(x, y, z));
                Case box = new Case(w + "x3x" + d, blocks);
                UprootHands.Style first = UprootHands.plan(piece(box)).get(0).style();
                // drawn from what it is: the same piece, the same way, wherever it is worked out
                assertTrue(UprootHands.plan(piece(box)).get(0).style() == first, box.name() + " drawn differently twice");
                seen.add(first);
            }
        assertTrue(seen.size() == UprootHands.Style.values().length, "only " + seen + " came up");
    }

    @Test
    void theStagesTheHandsGoByAreTheServersOwn() throws Exception {
        Object[] stages = Class.forName("io.github.miguellopesdel.rangi.arms.Uproot$Stage").getEnumConstants();
        assertTrue(stages[UprootHands.STAGE_CARRY].toString().equals("CARRY") && stages[UprootHands.STAGE_LOWER].toString().equals("LOWER")
                && stages[UprootHands.STAGE_RAISE].toString().equals("RAISE") && stages[UprootHands.STAGE_DROP].toString().equals("DROP"),
                "the stages are numbered otherwise on the server");
    }

    @Test
    void inTheWorldTheWayTakenHoldsItNearlyAsWellAsTheBest() {
        // boxes of all sizes, standing on the ground and buried in it: what is taken holds it (nearly) as well as
        // the best way there is, and not always the same way
        int good = 0, total = 0;
        java.util.Set<UprootHands.Style> used = java.util.EnumSet.noneOf(UprootHands.Style.class);
        for (int w = 2; w <= 12; w += 2)
            for (int d = 2; d <= 8; d += 3)
                for (int h = 1; h <= 6; h += 2)
                    for (int buried = 0; buried < 2; buried++) {
                        List<BlockPos> blocks = new ArrayList<>();
                        int base = buried == 1 ? 64 - h : 64;
                        for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) for (int y = 0; y < h; y++) blocks.add(new BlockPos(x, base + y, z));
                        ClientUproot.Piece p = piece(new Case(w + "x" + h + "x" + d, blocks));
                        Contact.Solid own = UprootHands.own(p);
                        GripQuality.Mass mass = GripQuality.Mass.of(p);
                        double best = 0;
                        for (List<UprootHands.Plan> way : UprootHands.ways(p)) best = Math.max(best, worth(p, own, mass, way));
                        ClientUproot.Pose at = new ClientUproot.Pose(Vec3.atBottomCenterOf(p.origin), 0, 0, 0, 1);
                        poses(p, at, ground(p, true), 0);
                        used.add(p.plans.get(0).style());
                        total++;
                        if (worth(p, own, mass, p.plans) >= best * 0.85) good++;
                    }
        assertTrue(good >= total * 0.9, "taken well in only " + good + " of " + total);
        assertTrue(used.size() >= 3, "only " + used + " taken");
    }

    private static double worth(ClientUproot.Piece p, Contact.Solid own, GripQuality.Mass mass, List<UprootHands.Plan> way) {
        List<HandShape.Pose> holding = new ArrayList<>();
        for (UprootHands.Plan plan : way) holding.add(plan.hold());
        return GripQuality.of(p, own, mass, holding).total();
    }

    /** A path a block wide and twenty long, laid on the diagonal (a stair of blocks), and a wide slab a block thick. */
    private static List<Case> flats() {
        List<BlockPos> path = new ArrayList<>(), slab = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            path.add(new BlockPos(i, 64, i));
            path.add(new BlockPos(i + 1, 64, i));
        }
        for (int x = 0; x < 12; x++) for (int z = 0; z < 9; z++) slab.add(new BlockPos(x, 64, z));
        return List.of(new Case("a path on the diagonal", path), new Case("a wide slab", slab));
    }

    @Test
    void aLongThinThingIsSeenAlongItselfAndHeldByAHandItsWidthNotItsLength() {
        Case path = flats().get(0);
        UprootHands.Frame frame = UprootHands.frame(piece(path));
        // its own way, the diagonal, not the world's
        assertTrue(Math.abs(Math.abs(frame.along().x) - Math.abs(frame.along().z)) < 0.1, "not seen along the diagonal: " + frame.along());
        assertTrue(frame.width() < 3 && frame.length() > 25, "measured " + frame.length() + " by " + frame.width());
        for (Case c : flats()) {
            ClientUproot.Piece p = piece(c);
            Contact.Solid own = UprootHands.own(p);
            for (List<UprootHands.Plan> way : UprootHands.ways(p)) {
                UprootHands.Plan plan = way.get(0);
                if (plan.style() != UprootHands.Style.CLAW && plan.style() != UprootHands.Style.PALM) continue;
                HandShape.Pose hold = plan.hold();
                double reach = UprootHands.frame(p).width();
                java.util.Set<Long> columns = new java.util.HashSet<>();
                for (long b : p.local) columns.add(BlockPos.asLong(BlockPos.getX(b), 0, BlockPos.getZ(b)));
                // a hand as big as it must be to reach across it, or to match how much ground it covers; not
                // one sized by how long it is
                double size = Math.max(Math.max(UprootHands.HAND, reach / 0.41), 1.3 * Math.sqrt(columns.size()));
                assertTrue(hold.len() <= size * 1.05, c.name() + ": a hand " + hold.len() + " long");
                // and its palm on it (under it, bearing it; or on top of it): not standing off it
                double palm = UprootHands.palmClearance(own, plan.style() == UprootHands.Style.PALM ? hold : plan.pull());
                assertTrue(palm <= 0.1 && palm >= -(UprootHands.PRESS + 0.03), c.name() + " (" + plan.style() + "): the palm is " + palm + " from it");
            }
        }
    }
}
