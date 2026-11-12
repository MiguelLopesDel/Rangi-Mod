package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FistShapeTest {
    @Test void movingAndRotatingAHandReuseTheFitWithoutMovingItsLocalFingers() {
        var body=new FistGrip.Section(-.2,.2,-.15,.15);
        var first=new FistGrip(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,0,1),body,2);
        var second=new FistGrip(new Vec3(25,7,-3),new Vec3(0,0,1),new Vec3(-1,0,0),body,2);
        assertSame(first.u,second.u);assertSame(first.v,second.v);assertSame(first.height,second.height);
        assertNotEquals(first.centre,second.centre);
    }
    @Test void quantizedFitsRoundOutwardAndUpdateWhenTheBodyGrows() {
        double u=.25001,v=.18002;
        var fit=FistShape.get(u,v,2);
        assertTrue(fit.halfU>=u);assertTrue(fit.halfU-u<1.0/1024);
        assertTrue(fit.halfV>=v);assertTrue(fit.halfV-v<1.0/1024);
        assertSame(fit,FistShape.get(u+.00001,v+.00001,2));
        assertNotSame(fit,FistShape.get(u+.01,v,2));
        assertNotSame(fit,FistShape.get(u,v,4));
    }
    @Test void warmAndColdFitsMatchTheOriginalSolverAtCachedDimensions() {
        for(double width:new double[]{.06,.2,.3,.8,2,8})for(double depth:new double[]{.06,.15,.4,2}) {
            var fit=FistShape.get(width,depth,3);
            var body=new FistGripReference.Section(-fit.halfU,fit.halfU,-fit.halfV,fit.halfV);
            var reference=new FistGripReference(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,0,1),body,3);
            for(int finger=0;finger<5;finger++) {
                assertArrayEquals(reference.u[finger],fit.u[finger],1e-10);
                assertArrayEquals(reference.v[finger],fit.v[finger],1e-10);
            }
        }
    }
    @Test void manyDifferentShapesDoNotKeepAnUnboundedCache() {
        FistShape first=FistShape.get(.234,.543,1.234);
        for(int i=0;i<300;i++)FistShape.get(1+i*.01,.2,2);
        assertNotSame(first,FistShape.get(.234,.543,1.234));
    }
    @Test void convexSampleSearchMatchesTheOriginalAcrossChangingBodyDimensions() {
        var random=new java.util.Random(721945);
        for(int i=0;i<250;i++) {
            var fit=FistShape.get(.06+random.nextDouble()*8,.06+random.nextDouble()*4,.4+random.nextDouble()*16);
            var body=new FistGripReference.Section(-fit.halfU,fit.halfU,-fit.halfV,fit.halfV);
            double tall=.4+random.nextDouble()*16;
            // Use the same height for both fits, including the thickness cap.
            fit=FistShape.get(fit.halfU,fit.halfV,tall);
            var reference=new FistGripReference(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,0,1),body,tall);
            for(int finger=0;finger<5;finger++) {
                assertArrayEquals(reference.u[finger],fit.u[finger],1e-10,"pose "+i);
                assertArrayEquals(reference.v[finger],fit.v[finger],1e-10,"pose "+i);
            }
        }
    }
}
