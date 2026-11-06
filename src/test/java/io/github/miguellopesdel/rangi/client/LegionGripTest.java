package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegionGripTest {
    @Test
    void giantHandHasASizeFloorAndOnlyGrowsForLargerCaptives() {
        GripContact.Profile tiny = new GripContact.Profile(.15, .45);
        GripContact.Profile normal = new GripContact.Profile(.6, 1.8);
        GripContact.Profile large = new GripContact.Profile(2, 6);
        assertEquals(tiny.span, normal.span);
        assertEquals(tiny.handWidth, normal.handWidth);
        assertEquals(tiny.fingerRadius(), normal.fingerRadius());
        assertTrue(large.span > normal.span);
        assertTrue(large.handWidth > normal.handWidth);
        assertTrue(normal.span > normal.bodyHeight * 1.5);
        assertTrue(tiny.lift > normal.lift, "small captives sit near the upper fingers");
    }

    @Test
    void fingersStayOutsideEachBodySectionAndTheBodyFollowsTheHand() {
        for (double[] size : new double[][]{{.15,.45},{.6,1.8},{.9,1.4},{2,.8},{4,8}}) {
            for (int pose = 0; pose < 12; pose++) {
                Vec3 forward = new Vec3(Math.sin(pose), Math.cos(pose), .2).normalize();
                Vec3 back = forward.cross(new Vec3(0,0,1)).normalize();
                Vec3 up = forward.cross(back).normalize();
                GripContact.Profile contact = new GripContact.Profile(size[0], size[1]);
                ClientArms.Frame frame = new ClientArms.Frame();
                ClientArms.grasp(frame,Vec3.ZERO,forward,back,pose%2==0?1:-1,contact,Vec3.ZERO);
                assertEquals(5,frame.tubes.size());
                assertTrue(frame.palms.stream().allMatch(ClientArms.Palm::rounded));
                for (int finger=0;finger<4;finger++) {
                    ClientArms.SurfacePath path=frame.tubes.get(finger);
                    Vec3[] points=path.points();double[] bounds=contact.bands[finger];
                    double hw=(bounds[1]-bounds[0])*.5,hd=(bounds[3]-bounds[2])*.5;
                    for(int j=0;j<points.length-1;j++) for(int step=0;step<=10;step++) {
                        double t=step/10.0;
                        Vec3 point=points[j].lerp(points[j+1],t);
                        double dx=Math.max(0,Math.abs(point.dot(forward))-hw);
                        double dz=Math.max(0,Math.abs(point.dot(back))-hd);
                        double radius=path.radius[j]+(path.radius[j+1]-path.radius[j])*t;
                        assertTrue(Math.hypot(dx,dz)-radius>=-1e-5,"phalange penetrated body: size="+size[0]+","+size[1]+" finger="+finger+" sample="+j+" gap="+(Math.hypot(dx,dz)-radius));
                        assertTrue(Math.abs(point.dot(up)-contact.band(finger)-contact.lift)<=contact.span*.026);
                    }
                }
                Vector3f bodyUp=GripShape.rotation(forward,back).transform(new Vector3f(0,1,0));
                assertEquals(up.x,bodyUp.x,1e-6);assertEquals(up.y,bodyUp.y,1e-6);assertEquals(up.z,bodyUp.z,1e-6);
            }
        }
    }

    @Test
    void torsoSectionsComeFromRenderedEdgesRatherThanTheCollisionBox() {
        GripContact.Sample sample=new GripContact.Sample(new GripContact.Profile(4,4),new Matrix4f());
        sample.edge(new Vector3f(-.3f,-2,-.2f),new Vector3f(-.3f,2,-.2f));
        sample.edge(new Vector3f(.4f,-2,.25f),new Vector3f(.8f,2,.25f));
        for(int i=0;i<4;i++) {
            assertTrue(sample.found[i]);assertEquals(-.3,sample.profile.bands[i][0],1e-6);
            assertTrue(sample.profile.bands[i][1]<1);
            assertEquals(-.25,sample.profile.bands[i][2],1e-6);assertEquals(.2,sample.profile.bands[i][3],1e-6);
        }
    }
}
