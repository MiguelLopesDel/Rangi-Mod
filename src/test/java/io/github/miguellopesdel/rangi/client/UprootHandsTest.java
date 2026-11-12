package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class UprootHandsTest {
    @Test void fingersHoldBlocksAndTrunksWithoutEnteringTheirSolidBodies() {
        for(int height:new int[]{1,6}) {
            var frame=scene(1,height,true);
            assertEquals(1,frame.palms.size());
            AABB object=new AABB(-.5,6,-.5,.5,6+height,.5);
            double closest=Double.POSITIVE_INFINITY;
            for(var tube:frame.tubes)for(int k=0;k<tube.radius.length;k++) {
                double[] xyz=tube.coordinates;
                double gap=gap(object,xyz[k*3],xyz[k*3+1],xyz[k*3+2])-tube.radius[k];
                assertTrue(gap>=-.002,"finger entered object: "+gap);
                closest=Math.min(closest,gap);
            }
            assertTrue(closest<.035,"grip floats away from object: "+closest);
        }
    }
    @Test void groundedAndRaisedHandsNeverGoThroughTheFloor() {
        for(int[] size:new int[][]{{1,1},{1,6},{7,5}})for(boolean held:new boolean[]{false,true}) {
            var frame=scene(size[0],size[1],held);assertFalse(frame.palms.isEmpty());
            for(var tube:frame.tubes)for(int k=0;k<tube.radius.length;k++)
                assertTrue(tube.coordinates[k*3+1]-tube.radius[k]>=0,"finger or arm went through floor");
        }
    }
    @Test void largePiecesHaveOpposingPairsAndPalmsAtTheirSides() {
        var frame=scene(7,5,true);assertEquals(4,frame.palms.size());
        for(var palm:frame.palms) {
            double inner=Math.abs(palm.centre().x)-palm.thick().length();
            assertEquals(3.5+.025,inner,.002,"palm must touch the wall rather than float above it");
        }
    }
    @Test void theClosingApproachAlsoStaysOutsideThePiece() {
        AABB object=new AABB(-.5,6,-.5,.5,7,.5);
        for(int time=0;time<=300;time+=25) {
            var frame=scene(1,1,true,time);
            for(var tube:frame.tubes)for(int k=0;k<tube.radius.length;k++) {
                double[] p=tube.coordinates;
                assertTrue(gap(object,p[k*3],p[k*3+1],p[k*3+2])-tube.radius[k]>=-.002,"closing phase "+time);
            }
        }
    }
    static ClientArms.Frame scene(int width,int height,boolean held) {return scene(width,height,held,1000);}
    static ClientArms.Frame scene(int width,int height,boolean held,long now) {
        var piece=new ClientUproot.Piece();piece.minX=piece.minZ=-(width/2);piece.maxX=piece.maxZ=width/2;
        piece.maxY=height-1;piece.tornAt=held?0:-1;
        var frame=new ClientArms.Frame();
        Contact.Solid floor=(x,y,z)->y<0?List.of(new AABB(x,y,z,x+1,y+1,z+1)):List.of();
        ClientUproot.hands(frame,piece,new ClientUproot.Pose(new Vec3(0,held?6:0,0),0,0,0,1),1,20,Vec3.ZERO,floor,now);
        return frame;
    }
    private static double gap(AABB b,double x,double y,double z) {
        double dx=Math.max(b.minX-x,x-b.maxX),dy=Math.max(b.minY-y,y-b.maxY),dz=Math.max(b.minZ-z,z-b.maxZ);
        if(dx<=0&&dy<=0&&dz<=0)return Math.max(dx,Math.max(dy,dz));
        dx=Math.max(0,dx);dy=Math.max(0,dy);dz=Math.max(0,dz);return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }
}
