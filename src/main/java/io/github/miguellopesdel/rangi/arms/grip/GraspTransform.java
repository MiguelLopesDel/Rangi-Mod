package io.github.miguellopesdel.rangi.arms.grip;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One rigid frame for both the captured object and all of its persistent contact anchors. */
public final class GraspTransform {
    private final double a,b,c,d,e,f,g,h,i,s;
    private final Vec3 origin;
    public GraspTransform(Vec3 origin,double yaw,double pitch,double roll,double scale) {
        this.origin=origin;s=scale;
        double cy=Math.cos(yaw),sy=Math.sin(yaw),cx=Math.cos(pitch),sx=Math.sin(pitch),cz=Math.cos(roll),sz=Math.sin(roll);
        a=cy*cz+sy*sx*sz;b=-cy*sz+sy*sx*cz;c=sy*cx;
        d=cx*sz;e=cx*cz;f=-sx;
        g=-sy*cz+cy*sx*sz;h=sy*sz+cy*sx*cz;i=cy*cx;
    }
    public double x(double x,double y,double z){return origin.x+s*(a*x+b*y+c*z);}
    public double y(double x,double y,double z){return origin.y+s*(d*x+e*y+f*z);}
    public double z(double x,double y,double z){return origin.z+s*(g*x+h*y+i*z);}
    public Vec3 point(Vec3 p){return new Vec3(x(p.x,p.y,p.z),y(p.x,p.y,p.z),z(p.x,p.y,p.z));}
    public Vec3 vector(Vec3 p){return new Vec3(s*(a*p.x+b*p.y+c*p.z),s*(d*p.x+e*p.y+f*p.z),s*(g*p.x+h*p.y+i*p.z));}
    public Vec3 local(Vec3 p){double x=(p.x-origin.x)/s,y=(p.y-origin.y)/s,z=(p.z-origin.z)/s;return new Vec3(a*x+d*y+g*z,b*x+e*y+h*z,c*x+f*y+i*z);}
    public double scale(){return s;}
    public AABB bounds(AABB box) {
        Vec3 middle=point(box.getCenter());double x=box.getXsize()*.5*s,y=box.getYsize()*.5*s,z=box.getZsize()*.5*s;
        double X=Math.abs(a)*x+Math.abs(b)*y+Math.abs(c)*z,Y=Math.abs(d)*x+Math.abs(e)*y+Math.abs(f)*z,Z=Math.abs(g)*x+Math.abs(h)*y+Math.abs(i)*z;
        return new AABB(middle.x-X,middle.y-Y,middle.z-Z,middle.x+X,middle.y+Y,middle.z+Z);
    }
}
