package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.ArmLootMotion;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientArmLootAnimationTest {
    private static ClientArms.Frame phase(double age,double release) {
        ClientArms.Frame frame=new ClientArms.Frame();
        ClientArmLoot.courier(frame,Vec3.ZERO,new Vec3(0,0,1),100,7,Vec3.ZERO,age,release);
        return frame;
    }
    @Test
    void cargoStaysStillUntilTheHandHasAppearedReachedAndClosed() {
        assertTrue(phase(0,-1).tubes.isEmpty());
        assertEquals(0,ArmLootMotion.growth(0));
        assertEquals(.05,ArmLootMotion.curl(6),1e-9);
        for(int age=0;age<=ArmLootMotion.PICKUP_TICKS;age++) assertFalse(ArmLootMotion.travelling(age));
        assertEquals(1,ArmLootMotion.reach(ArmLootMotion.PICKUP_TICKS));
        assertEquals(1.05,ArmLootMotion.curl(ArmLootMotion.PICKUP_TICKS),1e-9);
        assertTrue(ArmLootMotion.travelling(ArmLootMotion.PICKUP_TICKS+1));
        assertFalse(ArmLootMotion.deliverable(ArmLootMotion.MIN_DELIVERY_TICKS-1));
        assertTrue(ArmLootMotion.deliverable(ArmLootMotion.MIN_DELIVERY_TICKS));
    }
    @Test
    void poseChangesAtPickupAndTheEmptyHandOpensAndDisappearsAfterDelivery() {
        ClientArms.Frame open=phase(8,-1),closed=phase(24,-1);
        assertFalse(open.tubes.isEmpty());assertFalse(closed.tubes.isEmpty());
        assertNotEquals(open.tubes.get(0).coordinates[7],closed.tubes.get(0).coordinates[7]);
        assertEquals(ArmLootMotion.opening(0),ArmLootMotion.opening(4));
        assertEquals(1,ArmLootMotion.handoff(4));
        assertTrue(ArmLootMotion.opening(8)<ArmLootMotion.opening(4));
        assertFalse(phase(40,4).tubes.isEmpty());
        assertTrue(phase(40,ArmLootMotion.RELEASE_TICKS).tubes.isEmpty());
        for(double age:new double[]{1,4,8,12,16,24}) {
            for(ClientArms.SurfacePath path:phase(age,-1).tubes) {
                for(double coordinate:path.coordinates) assertTrue(Double.isFinite(coordinate));
                for(double radius:path.radius) assertTrue(radius>=0&&Double.isFinite(radius));
            }
        }
    }
}
