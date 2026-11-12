package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Baked local anatomy and designated contacts; animation transforms it as one attached object. */
public final class GraspHand {
    public enum Role { SUPPORT, CLAMP, PINCH, ENCLOSE }
    public record ContactPoint(int finger,Vec3 point,Vec3 anchor,Vec3 normal,double gap) { }
    public final Role role;
    public final Vec3 wrist, outward;
    public final HandShape.Palm palm;
    public final double[][] points,radii;
    public final List<ContactPoint> contacts;
    public final double length;
    private final double[] palmSurface;
    public GraspHand(Role role,Vec3 wrist,Vec3 outward,HandShape.Palm palm,double[][] points,double[][] radii,
                     List<ContactPoint> contacts,double length) {
        this.role=role;this.wrist=wrist;this.outward=outward;this.palm=palm;
        this.palmSurface=HandShape.palmPoints(palm,false);
        this.points=points;this.radii=radii;this.contacts=List.copyOf(contacts);this.length=length;
    }
    public GraspHand transformed(GraspTransform t,Role newRole) {
        double[][] xyz=new double[5][39],r=new double[5][13];
        for(int f=0;f<5;f++)for(int k=0;k<13;k++) {
            double[] p=points[f];xyz[f][k*3]=t.x(p[k*3],p[k*3+1],p[k*3+2]);xyz[f][k*3+1]=t.y(p[k*3],p[k*3+1],p[k*3+2]);xyz[f][k*3+2]=t.z(p[k*3],p[k*3+1],p[k*3+2]);r[f][k]=radii[f][k]*t.scale();
        }
        var surface=new HandShape.Palm(t.point(palm.centre()),t.vector(palm.across()),t.vector(palm.thick()),t.vector(palm.along()));
        ArrayList<ContactPoint> anchors=new ArrayList<>();for(var c:contacts)anchors.add(new ContactPoint(c.finger(),t.point(c.point()),t.point(c.anchor()),t.vector(c.normal()).normalize(),c.gap()*t.scale()));
        return new GraspHand(newRole,t.point(wrist),t.vector(outward).normalize(),surface,xyz,r,anchors,length*t.scale());
    }
    public static GraspHand pinch(HandShape.Pose pose,GraspGeometry geometry) {
        double[][] xyz=new double[5][39],radius=new double[5][13];
        ArrayList<ContactPoint> contacts=new ArrayList<>();
        for(int finger=0;finger<5;finger++) {
            HandShape.finger(pose,finger,xyz[finger],radius[finger]);
            double nearest=Double.POSITIVE_INFINITY;Vec3 point=null;
            for(int k=0;k<13;k++) {
                double[] p=xyz[finger];double gap=geometry.gap(p[k*3],p[k*3+1],p[k*3+2],radius[finger][k]);
                if(gap<nearest){nearest=gap;point=new Vec3(p[k*3],p[k*3+1],p[k*3+2]);}
            }
            if(finger==0||finger==4) {
                if(nearest>.035||point==null)return null;
                var surface=geometry.nearest(point,.8);
                if(surface==null)return null;
                int k=0;double smallest=Double.POSITIVE_INFINITY;for(int j=0;j<13;j++){double d=Math.abs(xyz[finger][j*3]-point.x)+Math.abs(xyz[finger][j*3+1]-point.y)+Math.abs(xyz[finger][j*3+2]-point.z);if(d<smallest){smallest=d;k=j;}}
                Vec3 pad=point.subtract(surface.normal().scale(radius[finger][k]));
                contacts.add(new ContactPoint(finger,pad,surface.point(),surface.normal(),nearest));
            }
        }
        GraspHand hand=new GraspHand(Role.PINCH,pose.wrist(),pose.back(),HandShape.palm(pose),xyz,radius,contacts,pose.len());
        return hand.clearance(geometry)>=-.002?hand:null;
    }
    public boolean clearOfWorld(io.github.miguellopesdel.rangi.arms.Contact.Solid world,GraspTransform transform) {
        double[] p=palmSurface;
        int sides=HandShape.sides(false),rings=HandShape.rings(false);
        for(int ring=0;ring<rings-1;ring++)for(int side=0;side<sides;side++) {
            int a=(ring*sides+side)*3,b=(ring*sides+(side+1)%sides)*3,c=((ring+1)*sides+(side+1)%sides)*3,d=((ring+1)*sides+side)*3;
            if(!worldTriangle(world,transform,p,a,b,c)||!worldTriangle(world,transform,p,a,c,d))return false;
        }
        for(int f=0;f<5;f++)for(int k=0;k<12;k++)for(int sample=0;sample<=3;sample++) {
            double t=sample/3.0;double[] xyz=points[f];
            double x=xyz[k*3]+(xyz[k*3+3]-xyz[k*3])*t,y=xyz[k*3+1]+(xyz[k*3+4]-xyz[k*3+1])*t,z=xyz[k*3+2]+(xyz[k*3+5]-xyz[k*3+2])*t;
            if(io.github.miguellopesdel.rangi.arms.Contact.clearance(world,transform.x(x,y,z),transform.y(x,y,z),transform.z(x,y,z),(radii[f][k]+(radii[f][k+1]-radii[f][k])*t)*transform.scale())<-.002)return false;
        }
        return true;
    }
    private static boolean worldTriangle(io.github.miguellopesdel.rangi.arms.Contact.Solid world,GraspTransform t,double[] p,int a,int b,int c) {
        return TriangleContact.clear(world,t.x(p[a],p[a+1],p[a+2]),t.y(p[a],p[a+1],p[a+2]),t.z(p[a],p[a+1],p[a+2]),
                t.x(p[b],p[b+1],p[b+2]),t.y(p[b],p[b+1],p[b+2]),t.z(p[b],p[b+1],p[b+2]),
                t.x(p[c],p[c+1],p[c+2]),t.y(p[c],p[c+1],p[c+2]),t.z(p[c],p[c+1],p[c+2]));
    }
    public double clearance(GraspGeometry geometry) {
        double minimum=Double.POSITIVE_INFINITY;
        double[] palmPoints=palmSurface;
        for(int i=0;i<palmPoints.length;i+=3)minimum=Math.min(minimum,geometry.gap(palmPoints[i],palmPoints[i+1],palmPoints[i+2],0));
        for(int finger=0;finger<5;finger++)minimum=Math.min(minimum,fingerClearance(geometry,points[finger],radii[finger]));
        return minimum;
    }
    static double fingerClearance(GraspGeometry g,double[] xyz,double[] r) {
        double min=Double.POSITIVE_INFINITY;
        for(int k=0;k<r.length-1;k++) {
            double segment=Math.sqrt(Math.pow(xyz[k*3+3]-xyz[k*3],2)+Math.pow(xyz[k*3+4]-xyz[k*3+1],2)+Math.pow(xyz[k*3+5]-xyz[k*3+2],2));
            int samples=Math.max(3,(int)Math.ceil(segment/Math.max(.025,Math.min(r[k],r[k+1])*.5)));
            for(int j=0;j<=samples;j++) {
                double t=j/(double)samples;
                min=Math.min(min,g.gap(xyz[k*3]+(xyz[k*3+3]-xyz[k*3])*t,
                        xyz[k*3+1]+(xyz[k*3+4]-xyz[k*3+1])*t,
                        xyz[k*3+2]+(xyz[k*3+5]-xyz[k*3+2])*t,r[k]+(r[k+1]-r[k])*t));
            }
        }
        return min;
    }
}
