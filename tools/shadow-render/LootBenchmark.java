package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import java.lang.management.ManagementFactory;
import java.util.Arrays;

/** CPU geometry and allocation cost at the maximum simultaneous courier count; no game or GL. */
public final class LootBenchmark {
    private static final ClientArms.Frame FRAME = new ClientArms.Frame();
    private static final Vec3[] POINTS = new Vec3[16];
    private static final Vec3 TRAVEL = new Vec3(0,0,1);
    private static volatile int sink;
    static {
        for(int i=0;i<POINTS.length;i++) POINTS[i]=new Vec3(i%4,0,i/4);
    }
    private static void render(double clock) {
        FRAME.reset();
        for(int i=0;i<POINTS.length;i++) ClientArmLoot.courier(FRAME,POINTS[i],TRAVEL,clock,i,Vec3.ZERO);
        ShadowMesh mesh=ShadowMesh.begin();
        for(ClientArms.SurfacePath path:FRAME.tubes)mesh.tube(path);
        for(ClientArms.Palm palm:FRAME.palms)mesh.palm(palm);
        sink=FRAME.tubes.size();
    }
    public static void main(String[] args) {
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread=Thread.currentThread().getId();
        for(int i=0;i<1500;i++)render(i*.1);
        double[] times=new double[2000],bytes=new double[2000];
        for(int i=0;i<times.length;i++) {
            long allocated=bean.getThreadAllocatedBytes(thread),start=System.nanoTime();
            render(i*.1);
            times[i]=(System.nanoTime()-start)/1e6;
            bytes[i]=bean.getThreadAllocatedBytes(thread)-allocated;
        }
        Arrays.sort(times);Arrays.sort(bytes);
        System.out.printf("COURIERS_CPU count=16 medianMs=%.4f p95Ms=%.4f allocationKiB=%.2f paths=%d%n",
                times[1000],times[1900],bytes[1000]/1024,sink);
        System.out.println("CPU pose and tessellation only; driver, uploads and world simulation excluded.");
    }
}
