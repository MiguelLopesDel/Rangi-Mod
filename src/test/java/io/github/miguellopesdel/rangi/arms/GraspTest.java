package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GraspTest {
    @Test
    void aBeatingLandsAllRoundAndNeverOnItsOwner() {
        Vec3 owner = new Vec3(10, 64, -3), look = new Vec3(0.6, 0, 0.8);
        Vec3 side = new Vec3(-look.z, 0, look.x);
        int left = 0, right = 0;
        for (int blow = 0; blow < 8; blow++) {
            Vec3 at = Grasp.blowAt(owner, look, blow);
            assertTrue(at.distanceTo(owner) > 6, "blow " + blow + " lands " + at.distanceTo(owner) + " from its owner");
            assertTrue(at.subtract(owner).dot(look) > -3, "blow " + blow + " lands behind its owner");
            assertTrue(at.distanceTo(Grasp.blowAt(owner, look, blow + 1)) > 5, "blows " + blow + " and the next land together");
            for (int other = 0; other < blow; other++) {
                assertTrue(at.distanceTo(Grasp.blowAt(owner, look, other)) > 1.5, "blows " + blow + " and " + other + " land in one place");
            }
            double across = at.subtract(owner).dot(side);
            if (across < -1) left++;
            if (across > 1) right++;
        }
        assertTrue(left >= 3 && right >= 3, left + " blows to one side, " + right + " to the other");
    }
}
