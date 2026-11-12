package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SpatialContactTest {
    @Test void indexedQueriesMatchAllOccupiedBoxesIncludingPenetrationAndLargeRadii() {
        Random random=new Random(781);
        List<AABB> boxes=new ArrayList<>();
        for(int i=0;i<300;i++) {
            double x=random.nextDouble()*100-50,y=random.nextDouble()*30-15,z=random.nextDouble()*100-50;
            boxes.add(new AABB(x,y,z,x+.1+random.nextDouble()*5,y+.1+random.nextDouble()*3,z+.1+random.nextDouble()*5));
        }
        SpatialContact indexed=new SpatialContact(boxes);
        for(int i=0;i<2000;i++) {
            double x=random.nextDouble()*120-60,y=random.nextDouble()*40-20,z=random.nextDouble()*120-60,r=random.nextDouble()*40;
            double expected=r+.3;for(AABB b:boxes)expected=Math.min(expected,Contact.signed(b,x,y,z));
            assertEquals(expected-r,Contact.clearance(indexed,x,y,z,r),1e-9);
        }
    }
    @Test void sourceChangesCannotInvalidateAnIndexAndEmptySpaceIsClear() {
        List<AABB> boxes=new ArrayList<>(List.of(new AABB(-10,-10,-10,10,10,10)));
        SpatialContact indexed=new SpatialContact(boxes);boxes.clear();
        assertEquals(-10,indexed.clearance(0,0,0,0),1e-9);
        assertEquals(.3,new SpatialContact(List.of()).clearance(0,0,0,100),1e-9);
        assertEquals(-2,indexed.clearance(11,0,0,3),1e-9);
    }
}
