package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class ArmGeometryTest {
    @Test void cachedCollisionMatchesOriginalAcrossPosesAndScales() {
        Random random=new Random(9031);
        double[] expected=new double[Legion.CAPSULES*7],actual=new double[expected.length];
        for(int i=0;i<300;i++) {
            Vec3 root=new Vec3(random.nextDouble()*30,random.nextDouble()*20,random.nextDouble()*30);
            Vec3 tip=i%10==0?root.add(0,i%20==0?20:-20,0):root.add(random.nextDouble()*60-30,random.nextDouble()*60-30,random.nextDouble()*60-30);
            double scale=.5+random.nextDouble()*80,grown=random.nextDouble();
            Legion.Grip grip=Legion.Grip.values()[i%4];
            assertEquals(CollisionShapeReference.shape(root,tip,scale,grown,i,grip,expected),Legion.shape(root,tip,scale,grown,i,grip,actual));
            assertArrayEquals(expected,actual,1e-8,"pose "+i);
        }
    }
}
