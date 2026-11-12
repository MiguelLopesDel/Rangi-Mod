package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArmLootTest {
    @org.junit.jupiter.api.BeforeAll
    static void registries() { io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize(); }

    @Test
    void voidDropsAreRescuedBeforeTheirFirstFlightAndReachTheOwnerWithinBudget() {
        for (int minY : new int[]{-64,0}) for (double ownerY : new double[]{10,300,1000}) {
            Vec3 owner = new Vec3(15,ownerY,-24);
            Vec3 rescued = ArmLoot.rescueOrigin(new Vec3(30,minY-1000,0),owner,minY);
            assertEquals(30,rescued.x);assertEquals(0,rescued.z);
            assertTrue(rescued.y>=minY+2);
            assertTrue(owner.y-rescued.y<=64);
            Vec3 target = ArmLoot.deliveryTarget(owner,minY);
            for(int tick=0;tick<160;tick++) {
                rescued=ArmLoot.nextPosition(rescued,target);
                assertTrue(rescued.y>=minY+2);
            }
            assertEquals(0,rescued.distanceTo(target),1e-9);
        }
    }

    @Test
    void ordinaryDropsKeepTheirPositionAndAnOwnerBelowTheWorldCannotPullItemsIntoTheVoid() {
        Vec3 position = new Vec3(4,65,8), owner = new Vec3(0,70,0);
        assertSame(position,ArmLoot.rescueOrigin(position,owner,-64));
        assertEquals(-62,ArmLoot.deliveryTarget(new Vec3(0,-1000,0),-64).y);
    }

    @Test
    void combiningShipmentsConservesItemsAndHonoursStackLimitsAndTags() {
        var source = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 20);
        var target = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 60);
        assertEquals(4, ArmLoot.mergeStacks(source,target));
        assertEquals(16,source.getCount()); assertEquals(64,target.getCount());
        assertEquals(0,ArmLoot.mergeStacks(source,target));
        target.setCount(1); source.getOrCreateTag().putString("variant","marked");
        assertEquals(0,ArmLoot.mergeStacks(source,target));
        assertEquals(16,source.getCount()); assertEquals(1,target.getCount());
        target.setTag(source.getTag().copy());
        assertEquals(16,ArmLoot.mergeStacks(source,target));
        assertTrue(source.isEmpty()); assertEquals(17,target.getCount());
    }
    @Test
    void flightsConvergeWithoutOvershootingAndKeepABoundedSpeed() {
        for (Vec3 target : new Vec3[]{new Vec3(80,25,-90),new Vec3(.01,.02,-.03),Vec3.ZERO}) {
            Vec3 point=Vec3.ZERO;
            for(int tick=0;tick<160;tick++) {
                double before=point.distanceTo(target);
                Vec3 next=ArmLoot.nextPosition(point,target);
                assertTrue(next.distanceTo(point)<=1.100001);
                assertTrue(next.distanceTo(target)<=before+1e-9);
                point=next;
            }
            assertEquals(0,point.distanceTo(target),1e-9);
        }
    }

    @Test
    void flightsFollowAMovingOwnerInsteadOfReturningToAnOldPosition() {
        Vec3 point=new Vec3(-30,8,10);
        for(int tick=0;tick<120;tick++) {
            Vec3 owner=new Vec3(tick*.1,1,tick*.05);
            point=ArmLoot.nextPosition(point,owner);
            if(tick>60)assertTrue(point.distanceTo(owner)<.7);
        }
    }
}
