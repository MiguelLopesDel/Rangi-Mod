package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.*;
import net.minecraft.world.phys.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Matched giant poses against the same occupied boxes, with and without the spatial query path. */
public final class GraspBenchmark {
    private static volatile int sink;
    public static void main(String[] args) {
        boolean legacy=args.length>0&&args[0].equals("legacy");
        var thread=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();thread.setThreadAllocatedMemoryEnabled(true);
        List<AABB> boxes=List.of(new AABB(-128,-16,-128,128,0,128));
        SpatialContact indexed=new SpatialContact(boxes);
        Contact.Solid brute=(x,y,z)->y<0&&y>=-16&&x>=-128&&x<128&&z>=-128&&z<128?boxes:List.of();
        Contact.Solid world=legacy?brute:indexed;
        for(double length:new double[]{7.8,40,80,320}) {
            var piece=new ClientUproot.Piece();piece.local.add(0);
            var hand=new HandShape.Pose(new Vec3(0,5+length*.1,0),new Vec3(0,0,1),new Vec3(0,1,0),1,length,new double[]{.45,.45,.45,.45,.4},.1);
            piece.plans=List.of(new UprootHands.Plan(hand,hand,Vec3.ZERO,Vec3.ZERO,UprootHands.Style.CLAW));piece.holdFree=true;
            var at=new ClientUproot.Pose(Vec3.ZERO,0,0,0,1);var frame=new ClientArms.Frame();
            int samples=legacy?12:300,warmup=legacy?8:400;
            double[] time=new double[samples],alloc=new double[samples];
            for(int i=-warmup;i<samples;i++) {
                long a=thread.getThreadAllocatedBytes(Thread.currentThread().getId()),start=System.nanoTime();
                frame.reset();UprootHands.append(frame,piece,at,1,10,Vec3.ZERO,legacy?Contact.of0(brute):world,2000);
                var mesh=ShadowMesh.begin();for(var tube:frame.tubes)mesh.tube(tube);for(var palm:frame.palms)mesh.palm(palm);sink=frame.tubes.size();
                if(i>=0){time[i]=(System.nanoTime()-start)/1e6;alloc[i]=(thread.getThreadAllocatedBytes(Thread.currentThread().getId())-a)/1024.0;}
            }
            Arrays.sort(time);Arrays.sort(alloc);
            System.out.printf(Locale.ROOT,"mode=%s length=%.1f medianMs=%.4f p95Ms=%.4f heapKiB=%.2f%n",legacy?"grid":"index",length,time[samples/2],time[(int)(samples*.95)],alloc[samples/2]);
        }
        System.out.println("CPU only: actual pose adjustment, world queries, arm routing and tessellation; excludes index construction, GPU and full-game FPS. "+sink);
    }
}
