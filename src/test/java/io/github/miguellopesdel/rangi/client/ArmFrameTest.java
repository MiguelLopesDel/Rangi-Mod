package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArmFrameTest {
    @Test void preexistingFramesInitializeScratchAndReuseItAcrossHands() {
        ClientArms.Frame frame=new ClientArms.Frame();
        assertNull(frame.curls);assertNull(frame.fingerPoints);assertNull(frame.fingerRadii);
        draw(frame);
        double[] points=frame.fingerPoints,radii=frame.fingerRadii,curls=frame.curls;
        assertEquals(5,frame.tubes.size());assertEquals(1,frame.palms.size());
        frame.reset();draw(frame);
        assertSame(points,frame.fingerPoints);assertSame(radii,frame.fingerRadii);assertSame(curls,frame.curls);
    }
    private static void draw(ClientArms.Frame frame) {
        ClientArms.hand(frame,Vec3.ZERO,new Vec3(0,0,1),new Vec3(0,1,0),1,8,.3,.12,0,0,1,Vec3.ZERO,Vec3.ZERO);
    }
}
