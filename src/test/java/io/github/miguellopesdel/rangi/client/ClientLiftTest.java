package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.BorneHands;
import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientLiftTest {
    /** One pixel of a skin: what can be seen. */
    private static final double PIXEL = 1.0 / 16;

    @Test
    void theRiderStandsOnTheHandsNotOnAir() {
        Vec3 at = new Vec3(3.2, 70, -8.6);
        for (float yaw : new float[]{0, 37, 90, 145, 200, 311}) {
            for (double clock : new double[]{0, 13.5, 47}) {
                HandShape.Pose[] hands = ClientLift.hands(at, yaw, 1, clock);
                // measured again on the hands as they are drawn: the soles rest on them
                Contact.Rest rest = Contact.rest(Contact.Shape.of(hands), ClientLift.soles(at, yaw), at.y + BorneHands.PALMS);
                String where = "yaw " + yaw + ", clock " + clock;
                assertEquals(0, rest.bare(), "points of the sole over nothing: " + where);
                assertEquals(0, rest.lift(), 1.0E-6, "not resting: " + where);
                assertTrue(rest.gap() <= PIXEL, "a gap of " + rest.gap() + " under the sole: " + where);
                assertTrue(rest.into() <= PIXEL, "the hands " + rest.into() + " up into the sole: " + where);
            }
        }
    }

    @Test
    void flyingLowTheArmsComeOutOfTheAirAndGoThroughNoGround() {
        // flying a block over flat ground: the tears would be under it, and the arms under the hands in it
        Vec3 at = new Vec3(0.5, 64, 0.5);
        Contact.Solid ground = (x, y, z) -> y < 63 ? java.util.List.of(new net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 1, z + 1)) : java.util.List.of();
        for (float yaw : new float[]{0, 90, 213}) {
            HandShape.Pose[] hands = ClientLift.hands(at, yaw, 1, 0);
            for (int i = 0; i < 2; i++) {
                // left alone, this arm would come out of the ground (the case is a real one)
                Vec3[] raw = ClientLift.armPath(at, yaw, i, hands[i], null);
                assertTrue(Contact.clearance(ground, raw[0].x, raw[0].y, raw[0].z, ClientLift.ARM_RADIUS) < 0
                        || !Contact.clearCurveAt(ground, raw[0], raw[1], raw[2], raw[3], ClientLift.ARM_RADIUS, 0.85), "nothing to clear here");
                Vec3[] way = ClientLift.armPath(at, yaw, i, hands[i], ground);
                assertTrue(Contact.clearance(ground, way[0].x, way[0].y, way[0].z, ClientLift.ARM_RADIUS) >= 0, "a tear in the ground: " + way[0]);
                assertTrue(Contact.clearCurveAt(ground, way[0], way[1], way[2], way[3], ClientLift.ARM_RADIUS, 0.85),
                        "arm " + i + " goes through the ground at yaw " + yaw);
            }
        }
    }

    /** Blocks, as a test lays them out: everything below a floor, and some single blocks besides. */
    private static Contact.Solid world(int floor, int[]... blocks) {
        return (x, y, z) -> {
            boolean solid = y < floor;
            for (int[] b : blocks) solid |= b[0] == x && b[1] == y && b[2] == z;
            return solid ? java.util.List.of(new net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 1, z + 1)) : java.util.List.of();
        };
    }

    @Test
    void theHandsGoIntoNoBlockAroundThem() {
        // resting on flat ground (the hands' own feet on it); a step up just ahead; a wall beside
        Vec3 at = new Vec3(0.5, 64, 0.5);
        int[][] step = new int[9][], wall = new int[12][];
        for (int i = 0; i < 9; i++) step[i] = new int[]{i - 4, 64, 2};
        for (int i = 0; i < 12; i++) wall[i] = new int[]{2, 64 + i / 4, i % 4 - 1};
        // a narrow way: snow either side, a roof three over the feet, and its end just ahead
        java.util.List<int[]> narrow = new java.util.ArrayList<>();
        for (int y = 64; y < 68; y++)
            for (int z = -3; z <= 4; z++) {
                narrow.add(new int[]{-1, y, z});
                narrow.add(new int[]{2, y, z});
            }
        for (int x = -1; x <= 2; x++)
            for (int z = -3; z <= 4; z++) narrow.add(new int[]{x, 67, z});
        for (int x = -1; x <= 2; x++) for (int y = 64; y < 67; y++) narrow.add(new int[]{x, y, 3});
        Contact.Solid[] worlds = {world(64), world(64, step), world(64, wall), world(64, narrow.toArray(new int[0][]))};
        String[] names = {"flat ground", "a step ahead", "a wall beside", "a narrow way"};
        for (int w = 0; w < worlds.length; w++) {
            // left alone, the hands would go into the step and the wall (the cases are real ones)
            boolean wouldGoIn = false;
            for (float yaw : new float[]{0, 90, 180, 270}) {
                wouldGoIn |= Contact.Shape.of(ClientLift.hands(at, yaw, 1, 0)).clearance(worlds[w], Vec3.ZERO) < 0;
            }
            if (w > 0) assertTrue(wouldGoIn, "nothing to keep out of in " + names[w]);
            // (in the narrow way, facing along it, toward its end)
            for (float yaw : w == 3 ? new float[]{0} : new float[]{0, 90, 180, 270}) {
                HandShape.Pose[] hands = ClientLift.hands(at, yaw, 1, 0, worlds[w]);
                double clear = Contact.Shape.of(hands).clearance(worlds[w], Vec3.ZERO);
                assertTrue(clear >= -1.0E-6, "the hands go " + -clear + " into " + names[w] + " at yaw " + yaw);
                // and the rider still stands on them (no point of the soles over nothing)
                Contact.Rest rest = Contact.rest(Contact.Shape.of(hands), ClientLift.soles(at, yaw), at.y + BorneHands.PALMS);
                assertEquals(0, rest.bare(), "the rider stands on air on " + names[w] + " at yaw " + yaw);
            }
        }
    }

    /** A rough place about the rider's feet: ground up and down a block or two, pillars, walls, a roof here and there (the rider's own block as it is). */
    private static Contact.Solid rough(long seed) {
        java.util.Random r = new java.util.Random(seed);
        java.util.Map<Long, Integer> top = new java.util.HashMap<>();
        java.util.Set<Long> extra = new java.util.HashSet<>();
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++) {
                int h = 64 - (r.nextInt(5) == 0 ? r.nextInt(3) : 0) + (r.nextInt(6) == 0 ? 1 : 0);
                if (x == 0 && z == 0) h = 64;
                top.put((long) x << 32 | (z & 0xffffffffL), h);
                if (r.nextInt(14) == 0 && (Math.abs(x) > 1 || Math.abs(z) > 1)) {
                    for (int y = h; y < h + 1 + r.nextInt(3); y++) extra.add(((long) x << 40) ^ ((long) y << 20) ^ (z & 0xfffff));
                }
                if (r.nextInt(25) == 0) extra.add(((long) x << 40) ^ ((long) (67 + r.nextInt(2)) << 20) ^ (z & 0xfffff));
            }
        return (x, y, z) -> {
            Integer h = top.get((long) x << 32 | (z & 0xffffffffL));
            boolean solid = y < (h == null ? 64 : h) || extra.contains(((long) x << 40) ^ ((long) y << 20) ^ (z & 0xfffff));
            return solid ? java.util.List.of(new net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 1, z + 1)) : java.util.List.of();
        };
    }

    @Test
    void onRoughGroundTheHandsGoIntoNothingAndStayUnderTheRider() {
        // (made smaller toward the wrist, as they once were, the rider stood on air in a third of these)
        Vec3 at = new Vec3(0.5, 64, 0.5);
        for (long seed = 0; seed < 300; seed++) {
            Contact.Solid w = rough(seed);
            float yaw = (seed * 37) % 360;
            HandShape.Pose[] hands = ClientLift.hands(at, yaw, 1, seed, w);
            double clear = Contact.Shape.of(hands).clearance(w, Vec3.ZERO);
            assertTrue(clear >= -1.0E-6, "the hands go " + -clear + " into rough ground " + seed);
            assertEquals(0, Contact.rest(Contact.Shape.of(hands), ClientLift.soles(at, yaw), at.y + BorneHands.PALMS).bare(),
                    "the rider stands on air on rough ground " + seed);
        }
    }

    @Test
    void thePalmsAreTurnedInToEachOther() {
        HandShape.Pose[] hands = ClientLift.hands(Vec3.ZERO, 0, 1, 0);
        // the palm faces away from the back of the hand: up, and in toward the other hand
        Vec3 left = hands[0].back().scale(-1), right = hands[1].back().scale(-1);
        assertTrue(left.y > 0.85 && right.y > 0.85, "palms not up");
        Vec3 apart = hands[1].wrist().subtract(hands[0].wrist());
        assertTrue(left.dot(apart) > 0.2 * apart.length() && right.dot(apart) < -0.2 * apart.length(), "palms not turned in");
    }
}
