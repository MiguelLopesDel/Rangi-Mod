package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArmVisibilityTest {
    @Test void excludesHiddenArmsAndKeepsVisibleCurves() {
        ArmVisibility visibility=new ArmVisibility();
        visibility.prepare(new Matrix4f().perspective((float)Math.toRadians(70),16f/9,.05f,300),new Matrix4f(),Vec3.ZERO);
        assertTrue(visibility.visible(0,0,-4,0,0,-20,26,1));
        assertFalse(visibility.visible(0,0,5,0,0,30,26,1));
        assertFalse(visibility.visible(100,0,-5,100,0,-20,26,1));
        assertTrue(visibility.visible(-25,0,-20,25,0,-20,26,1));
    }
    @Test void fullyHiddenArmsGenerateNoGeometry() {
        ArmVisibility visibility=new ArmVisibility();
        visibility.prepare(new Matrix4f().perspective((float)Math.toRadians(70),16f/9,.05f,300),new Matrix4f(),Vec3.ZERO);
        ClientArms.Frame frame=new ClientArms.Frame();
        for(int i=0;i<120;i++)if(visibility.visible(i,0,10,i,0,30,26,1))
            ClientLegion.arm(frame,new Vec3(i,0,10),new Vec3(i,0,30),io.github.miguellopesdel.rangi.arms.Legion.Grip.OPEN,1,0,i,Vec3.ZERO,null,null,null);
        assertTrue(frame.tubes.isEmpty());assertTrue(frame.palms.isEmpty());
    }
    @Test void cullingNeverRejectsAnActuallyVisibleGeneratedPoint() {
        var projection=new Matrix4f().perspective((float)Math.toRadians(70),16f/9,.05f,300);
        var frustum=new org.joml.FrustumIntersection(projection);
        ArmVisibility visibility=new ArmVisibility();visibility.prepare(projection,new Matrix4f(),Vec3.ZERO);
        var random=new java.util.Random(18021);
        var frame=new ClientArms.Frame();
        for(int i=0;i<500;i++) {
            Vec3 root=new Vec3(random.nextDouble()*200-100,random.nextDouble()*80-40,random.nextDouble()*200-100);
            Vec3 tip=root.add(random.nextDouble()*100-50,random.nextDouble()*100-50,random.nextDouble()*100-50);
            double grow=.1+random.nextDouble()*.9;
            if(visibility.visible(root.x,root.y,root.z,tip.x,tip.y,tip.z,1+25*grow,grow))continue;
            frame.reset();
            ClientLegion.buildArm(frame,root,tip,io.github.miguellopesdel.rangi.arms.Legion.Grip.values()[i%4],grow,i*1.3,i,Vec3.ZERO,null,null,null);
            for(var tube:frame.tubes)for(int j=0;j<tube.radius.length;j++) {
                double[] points=tube.coordinates;
                assertFalse(frustum.testPoint((float)points[j*3],(float)points[j*3+1],(float)points[j*3+2]),"visible sample rejected in pose "+i);
            }
        }
    }
}
