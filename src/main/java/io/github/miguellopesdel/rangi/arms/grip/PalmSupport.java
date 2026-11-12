package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Exact vertical support of the rendered palm triangles against occupied box footprints. */
final class PalmSupport {
    record Fit(double shift,List<GraspHand.ContactPoint> contacts) { }
    private static final double GAP=.006;
    static Vec3 highest(HandShape.Palm palm) {
        double[] p=HandShape.palmPoints(palm,false);int best=0;
        for(int i=3;i<p.length;i+=3)if(p[i+1]>p[best+1])best=i;
        return new Vec3(p[best],p[best+1],p[best+2]);
    }
    static Fit fit(GraspGeometry geometry,HandShape.Palm palm) {
        double[] points=HandShape.palmPoints(palm,false),a=new double[36],b=new double[36];
        int sides=HandShape.sides(false),rings=HandShape.rings(false);
        double minX=Double.POSITIVE_INFINITY,maxX=-minX,minZ=minX,maxZ=-minX;
        for(int k=0;k<points.length;k+=3){minX=Math.min(minX,points[k]);maxX=Math.max(maxX,points[k]);minZ=Math.min(minZ,points[k+2]);maxZ=Math.max(maxZ,points[k+2]);}
        double shift=Double.POSITIVE_INFINITY;
        ArrayList<Vec3> candidates=new ArrayList<>();ArrayList<Double> heights=new ArrayList<>();
        for(AABB box:geometry.boxes()) {
            if(box.maxX<minX||box.minX>maxX||box.maxZ<minZ||box.minZ>maxZ)continue;
            for(int ring=0;ring<rings-1;ring++)for(int side=0;side<sides;side++)for(int triangle=0;triangle<2;triangle++) {
                int v0=ring*sides+side,v1=ring*sides+(side+1)%sides,v2=(ring+1)*sides+(side+1)%sides,v3=(ring+1)*sides+side;
                int[] v=triangle==0?new int[]{v0,v1,v2}:new int[]{v0,v2,v3};
                for(int k=0;k<3;k++)System.arraycopy(points,v[k]*3,a,k*3,3);
                int count=clip(a,3,b,0,box.minX,true);count=clip(b,count,a,0,box.maxX,false);
                count=clip(a,count,b,2,box.minZ,true);count=clip(b,count,a,2,box.maxZ,false);
                if(count==0)continue;
                int top=0;for(int k=1;k<count;k++)if(a[k*3+1]>a[top*3+1])top=k;
                double value=box.minY-GAP-a[top*3+1];
                if(value<shift-.012){candidates.clear();heights.clear();}
                if(value<=shift+.012){candidates.add(new Vec3(a[top*3],a[top*3+1],a[top*3+2]));heights.add(box.minY);}
                shift=Math.min(shift,value);
            }
        }
        if(!Double.isFinite(shift))return null;
        ArrayList<GraspHand.ContactPoint> contacts=new ArrayList<>();
        for(int k=0;k<candidates.size();k++) {
            Vec3 p=candidates.get(k).add(0,shift,0);double gap=heights.get(k)-p.y;
            if(gap<=.018)contacts.add(new GraspHand.ContactPoint(-1,p,new Vec3(p.x,heights.get(k),p.z),new Vec3(0,-1,0),gap));
        }
        return new Fit(shift,List.copyOf(contacts));
    }
    private static int clip(double[] from,int count,double[] to,int axis,double plane,boolean greater) {
        if(count==0)return 0;int out=0,previous=count-1;
        for(int current=0;current<count;current++) {
            double va=from[previous*3+axis]-plane,vb=from[current*3+axis]-plane;
            boolean ina=greater?va>=0:va<=0,inb=greater?vb>=0:vb<=0;
            if(ina!=inb) {
                double t=va/(va-vb);
                for(int d=0;d<3;d++)to[out*3+d]=from[previous*3+d]+(from[current*3+d]-from[previous*3+d])*t;
                out++;
            }
            if(inb){System.arraycopy(from,current*3,to,out*3,3);out++;}
            previous=current;
        }
        return out;
    }
}
