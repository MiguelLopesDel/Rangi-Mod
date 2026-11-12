package io.github.miguellopesdel.rangi.client;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Isolated conservative culling cost, without geometry generation or a game instance. */
public final class VisibilityBenchmark {
    private static volatile int sink;
    public static void main(String[] args) {
        var cpu=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        cpu.setThreadAllocatedMemoryEnabled(true);
        ArmVisibility visibility=new ArmVisibility();
        visibility.prepare(new Matrix4f().perspective((float)Math.toRadians(70),16f/9,.05f,300),new Matrix4f(),Vec3.ZERO);
        long thread=Thread.currentThread().getId();
        for(boolean hidden:new boolean[]{true,false}) {
            double[] time=new double[2000],heap=new double[2000];
            for(int run=-3000;run<2000;run++) {
                long bytes=cpu.getThreadAllocatedBytes(thread),start=cpu.getCurrentThreadCpuTime();
                int visible=0;
                for(int i=0;i<120;i++) if(visibility.visible((i%10)-5,i%4,hidden?10:-10,(i%10)-5,i%4,hidden?30:-30,26,1))visible++;
                long elapsed=cpu.getCurrentThreadCpuTime()-start,allocated=cpu.getThreadAllocatedBytes(thread)-bytes;
                sink=visible;
                if(run>=0){time[run]=elapsed/1e6;heap[run]=allocated;}
            }
            Arrays.sort(time);Arrays.sort(heap);
            System.out.printf("CULL arms=120 hidden=%s visible=%d medianCpuMs=%.4f p95CpuMs=%.4f heapBytes=%.0f%n",hidden,sink,time[1000],time[1900],heap[1000]);
        }
    }
}
