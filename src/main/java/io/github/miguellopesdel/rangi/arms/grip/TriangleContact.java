package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.Contact;
import net.minecraft.world.phys.AABB;

/** Triangle/box separating-axis checks catch obstacles between the palm's vertices. */
final class TriangleContact {
    static boolean clear(Contact.Solid world,double ax,double ay,double az,double bx,double by,double bz,double cx,double cy,double cz) {
        int x0=(int)Math.floor(Math.min(ax,Math.min(bx,cx))),x1=(int)Math.floor(Math.max(ax,Math.max(bx,cx)));
        int y0=(int)Math.floor(Math.min(ay,Math.min(by,cy))),y1=(int)Math.floor(Math.max(ay,Math.max(by,cy)));
        int z0=(int)Math.floor(Math.min(az,Math.min(bz,cz))),z1=(int)Math.floor(Math.max(az,Math.max(bz,cz)));
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)
            for(AABB box:world.boxes(x,y,z))if(intersects(box,ax,ay,az,bx,by,bz,cx,cy,cz))return false;
        return true;
    }
    static boolean intersects(AABB box,double ax,double ay,double az,double bx,double by,double bz,double cx,double cy,double cz) {
        double X=(box.minX+box.maxX)*.5,Y=(box.minY+box.maxY)*.5,Z=(box.minZ+box.maxZ)*.5;
        ax-=X;bx-=X;cx-=X;ay-=Y;by-=Y;cy-=Y;az-=Z;bz-=Z;cz-=Z;
        double hx=box.getXsize()*.5-.001,hy=box.getYsize()*.5-.001,hz=box.getZsize()*.5-.001;
        if(hx<=0||hy<=0||hz<=0)return false;
        if(Math.min(ax,Math.min(bx,cx))>hx||Math.max(ax,Math.max(bx,cx))<-hx
                ||Math.min(ay,Math.min(by,cy))>hy||Math.max(ay,Math.max(by,cy))<-hy
                ||Math.min(az,Math.min(bz,cz))>hz||Math.max(az,Math.max(bz,cz))<-hz)return false;
        double ux=bx-ax,uy=by-ay,uz=bz-az,vx=cx-ax,vy=cy-ay,vz=cz-az;
        if(separates(uy*vz-uz*vy,uz*vx-ux*vz,ux*vy-uy*vx,ax,ay,az,bx,by,bz,cx,cy,cz,hx,hy,hz))return false;
        for(int edge=0;edge<3;edge++) {
            double ex=edge==0?ux:edge==1?cx-bx:ax-cx,ey=edge==0?uy:edge==1?cy-by:ay-cy,ez=edge==0?uz:edge==1?cz-bz:az-cz;
            if(separates(0,ez,-ey,ax,ay,az,bx,by,bz,cx,cy,cz,hx,hy,hz)
                    ||separates(-ez,0,ex,ax,ay,az,bx,by,bz,cx,cy,cz,hx,hy,hz)
                    ||separates(ey,-ex,0,ax,ay,az,bx,by,bz,cx,cy,cz,hx,hy,hz))return false;
        }
        return true;
    }
    private static boolean separates(double x,double y,double z,double ax,double ay,double az,double bx,double by,double bz,double cx,double cy,double cz,double hx,double hy,double hz) {
        double a=x*ax+y*ay+z*az,b=x*bx+y*by+z*bz,c=x*cx+y*cy+z*cz,r=Math.abs(x)*hx+Math.abs(y)*hy+Math.abs(z)*hz;
        return Math.min(a,Math.min(b,c))>r+1e-10||Math.max(a,Math.max(b,c))<-r-1e-10;
    }
}
