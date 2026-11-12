package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** Tests conservative subcurve hulls before allocating or tessellating an arm. */
final class ArmVisibility {
    private final Matrix4f combined=new Matrix4f();
    private final FrustumIntersection frustum=new FrustumIntersection();
    private double cx,cy,cz;
    void prepare(Matrix4f projection,Matrix4f view,Vec3 camera) {
        combined.set(projection).mul(view);frustum.set(combined);
        cx=camera.x;cy=camera.y;cz=camera.z;
    }
    private boolean box(double x,double y,double z,double hx,double hy,double hz) {
        return frustum.testAab((float)(x-hx-cx),(float)(y-hy-cy),(float)(z-hz-cz),
            (float)(x+hx-cx),(float)(y+hy-cy),(float)(z+hz-cz));
    }
    boolean visible(double ax,double ay,double az,double dx,double dy,double dz,double scale,double grown) {
        double vx=dx-ax,vy=dy-ay,vz=dz-az,reach=Math.max(2,Math.sqrt(vx*vx+vy*vy+vz*vz));
        double bx=ax+vx*.3,by=ay+vy*.3+Math.min(reach*.3,8),bz=az+vz*.3;
        double fx=dx-bx,fy=dy-by,fz=dz-bz,n=Math.sqrt(fx*fx+fy*fy+fz*fz);
        if(n<.01){fx=0;fy=1;fz=0;}else{fx/=n;fy/=n;fz/=n;}
        double pull=Math.min(reach*.3,6),ex=dx-fx*pull,ey=dy-fy*pull,ez=dz-fz*pull;
        double g=grown>=.999?1:grown;
        // Covers the complete hand, including curled fingers, both haze passes and growth.
        double handRadius=.3*scale*1.8*Math.max(.2,grown);
        if(box(ax+(dx-ax)*g,ay+(dy-ay)*g,az+(dz-az)*g,handRadius,handRadius,handRadius))return true;
        for(int i=0;i<8;i++) {
            double t=i/8.0,u=1-t,v=(i+1)/8.0,w=1-v;
            double x0=u*u*u*ax+3*u*u*t*bx+3*u*t*t*ex+t*t*t*dx;
            double y0=u*u*u*ay+3*u*u*t*by+3*u*t*t*ey+t*t*t*dy;
            double z0=u*u*u*az+3*u*u*t*bz+3*u*t*t*ez+t*t*t*dz;
            double x3=w*w*w*ax+3*w*w*v*bx+3*w*v*v*ex+v*v*v*dx;
            double y3=w*w*w*ay+3*w*w*v*by+3*w*v*v*ey+v*v*v*dy;
            double z3=w*w*w*az+3*w*w*v*bz+3*w*v*v*ez+v*v*v*dz;
            double x1=x0+(u*u*(bx-ax)+2*u*t*(ex-bx)+t*t*(dx-ex))/8;
            double y1=y0+(u*u*(by-ay)+2*u*t*(ey-by)+t*t*(dy-ey))/8;
            double z1=z0+(u*u*(bz-az)+2*u*t*(ez-bz)+t*t*(dz-ez))/8;
            double x2=x3-(w*w*(bx-ax)+2*w*v*(ex-bx)+v*v*(dx-ex))/8;
            double y2=y3-(w*w*(by-ay)+2*w*v*(ey-by)+v*v*(dy-ey))/8;
            double z2=z3-(w*w*(bz-az)+2*w*v*(ex-bz)+v*v*(dz-ez))/8;
            double minX=Math.min(Math.min(x0,x1),Math.min(x2,x3)),maxX=Math.max(Math.max(x0,x1),Math.max(x2,x3));
            double minY=Math.min(Math.min(y0,y1),Math.min(y2,y3)),maxY=Math.max(Math.max(y0,y1),Math.max(y2,y3));
            double minZ=Math.min(Math.min(z0,z1),Math.min(z2,z3)),maxZ=Math.max(Math.max(z0,z1),Math.max(z2,z3));
            double margin=(.036*scale*1.9+.404)*Math.max(.2,grown);
            if(box(ax+((minX+maxX)*.5-ax)*g,ay+((minY+maxY)*.5-ay)*g,az+((minZ+maxZ)*.5-az)*g,
                (maxX-minX)*.5*g+margin,(maxY-minY)*.5*g+margin,(maxZ-minZ)*.5*g+margin))return true;
        }
        return false;
    }
}
