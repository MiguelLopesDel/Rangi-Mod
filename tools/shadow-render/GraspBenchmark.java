package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.grip.*;
import net.minecraft.world.phys.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Measures cached contact rendering and mesh construction without starting a game or graphics context. */
public final class GraspBenchmark {
    private static volatile int sink;
    public static void main(String[] args) {
        var thread=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        thread.setThreadAllocatedMemoryEnabled(true);
        for(int width:new int[]{1,7}) {
            List<AABB> boxes=new ArrayList<>();
            for(int x=0;x<width;x++)for(int z=0;z<width;z++)boxes.add(new AABB(x-.5,0,z-.5,x+.5,1,z+.5));
            var geometry=new GraspGeometry(boxes);long start=System.nanoTime();var prepared=GraspPlanner.prepare(geometry);
            double planning=(System.nanoTime()-start)/1e6;
            var piece=new ClientUproot.Piece();piece.geometry=geometry;piece.grasp=prepared.holding();piece.extraction=prepared.extraction();piece.extractionOptions=prepared.extractionOptions();
            var frame=new ClientArms.Frame();var pose=new ClientUproot.Pose(new Vec3(0,8,0),0,0,0,1);
            Contact.Solid world=(x,y,z)->y<0?List.of(new AABB(x,y,z,x+1,y+1,z+1)):List.of();
            double[] times=new double[300],alloc=new double[300];
            for(int i=-400;i<300;i++) {
                long before=thread.getThreadAllocatedBytes(Thread.currentThread().getId()),at=System.nanoTime();
                frame.reset();UprootHands.append(frame,piece,pose,1,i*.1,Vec3.ZERO,world,1000);
                var mesh=ShadowMesh.begin();for(var tube:frame.tubes)mesh.tube(tube);for(var palm:frame.palms)mesh.palm(palm);sink=frame.tubes.size();
                if(i>=0){times[i]=(System.nanoTime()-at)/1e6;alloc[i]=(thread.getThreadAllocatedBytes(Thread.currentThread().getId())-before)/1024.0;}
            }
            Arrays.sort(times);Arrays.sort(alloc);
            System.out.printf(Locale.ROOT,"width=%d hands=%d coldPlanningMs=%.3f cachedPoseAndMeshMedianMs=%.4f p95Ms=%.4f heapKiB=%.2f%n",width,piece.grasp.hands().size(),planning,times[150],times[285],alloc[150]);
        }
        System.out.println("CPU-only contact checks, arm paths and actual mesh generation; no GPU upload or whole-game FPS. "+sink);
    }
}
