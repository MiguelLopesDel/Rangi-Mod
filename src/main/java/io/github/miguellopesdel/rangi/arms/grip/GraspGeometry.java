package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.Contact;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Immutable occupied geometry and a local spatial index, retained after source blocks disappear. */
public final class GraspGeometry implements Contact.Solid {
    public record Patch(Vec3 point, Vec3 normal, double area,AABB face) { }
    private final List<AABB> boxes;
    private final Long2ObjectOpenHashMap<List<AABB>> cells=new Long2ObjectOpenHashMap<>();
    private final List<Patch> supports;
    public final AABB bounds;
    public final Vec3 centre;

    public GraspGeometry(List<AABB> source) {
        boxes=List.copyOf(source);
        AABB bound=null;double mass=0,x=0,y=0,z=0;
        for(AABB box:boxes) {
            bound=bound==null?box:bound.minmax(box);
            double v=box.getXsize()*box.getYsize()*box.getZsize();
            mass+=v;x+=(box.minX+box.maxX)*.5*v;y+=(box.minY+box.maxY)*.5*v;z+=(box.minZ+box.maxZ)*.5*v;
            for(int bx=floor(box.minX);bx<=floor(box.maxX-1e-7);bx++)
                for(int by=floor(box.minY);by<=floor(box.maxY-1e-7);by++)
                    for(int bz=floor(box.minZ);bz<=floor(box.maxZ-1e-7);bz++)
                        cells.computeIfAbsent(BlockPos.asLong(bx,by,bz),key->new ArrayList<>()).add(box);
        }
        bounds=bound==null?new AABB(0,0,0,0,0,0):bound;
        centre=mass>0?new Vec3(x/mass,y/mass,z/mass):Vec3.ZERO;
        ArrayList<Patch> patches=new ArrayList<>();
        for(AABB box:boxes) {
            Vec3 p=new Vec3((box.minX+box.maxX)*.5,box.minY,(box.minZ+box.maxZ)*.5);
            if(gap(p.x,p.y-.004,p.z,0)>.001)
                patches.add(new Patch(p,new Vec3(0,-1,0),box.getXsize()*box.getZsize(),box));
        }
        supports=List.copyOf(patches);
    }
    private static int floor(double v){return (int)Math.floor(v);}
    public boolean isEmpty(){return boxes.isEmpty();}
    public List<AABB> boxes(){return boxes;}
    public List<Patch> supports(){return supports;}
    @Override public List<AABB> boxes(int x,int y,int z){List<AABB> value=cells.get(BlockPos.asLong(x,y,z));return value==null?List.of():value;}
    public double gap(double x,double y,double z,double radius){return Contact.clearance(this,x,y,z,radius);}
    public record Surface(Vec3 point,Vec3 normal,double distance) { }
    public Surface nearest(Vec3 point,double reach) {
        double best=Double.POSITIVE_INFINITY;Surface result=null;
        for(int x=floor(point.x-reach);x<=floor(point.x+reach);x++)for(int y=floor(point.y-reach);y<=floor(point.y+reach);y++)for(int z=floor(point.z-reach);z<=floor(point.z+reach);z++)
            for(AABB box:boxes(x,y,z)) {
                double px=Math.max(box.minX,Math.min(box.maxX,point.x)),py=Math.max(box.minY,Math.min(box.maxY,point.y)),pz=Math.max(box.minZ,Math.min(box.maxZ,point.z));
                double dx=point.x-px,dy=point.y-py,dz=point.z-pz,distance=Math.sqrt(dx*dx+dy*dy+dz*dz);
                if(distance<1e-9||distance>=best)continue;
                best=distance;result=new Surface(new Vec3(px,py,pz),new Vec3(dx/distance,dy/distance,dz/distance),distance);
            }
        return result;
    }
    public static GraspGeometry fullBoxes(Collection<BlockPos> blocks) {
        ArrayList<AABB> boxes=new ArrayList<>();
        for(BlockPos p:blocks)boxes.add(new AABB(p).move(-.5,0,-.5));
        return new GraspGeometry(boxes);
    }
}
