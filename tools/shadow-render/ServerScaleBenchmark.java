package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.network.LegionPacket;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.lang.management.ManagementFactory;

/** Actual server collision-shape math; excludes world queries, terrain writes, damage and AI. */
public final class ServerScaleBenchmark {
    private static final Vec3[] ROOTS=new Vec3[120],TIPS=new Vec3[120];
    private static final double[][] CAPS=new double[120][Legion.CAPSULES*Legion.CAPSULE];
    private static volatile double sink;
    static {for(int i=0;i<120;i++){double a=i*2.399963229728653;ROOTS[i]=new Vec3(Math.cos(a)*8,8+i%4,Math.sin(a)*8);TIPS[i]=new Vec3(Math.cos(a+.3)*28,12+i%7,Math.sin(a+.3)*32);}}
    private static void shapes(int count) {for(int i=0;i<count;i++)sink+=Legion.shape(ROOTS[i],TIPS[i],26,1,i,Legion.Grip.values()[i%4],CAPS[i]);}
    public static void main(String[] args) {
        var thread=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();thread.setThreadAllocatedMemoryEnabled(true);long tid=Thread.currentThread().getId();
        for(int i=0;i<1500;i++){shapes(32);shapes(120);}
        int n=1500;double[][] times=new double[2][n],bytes=new double[2][n];
        for(int i=0;i<n;i++)for(int turn=0;turn<2;turn++) {int j=(i+turn)%2;long b=thread.getThreadAllocatedBytes(tid),t=thread.getCurrentThreadCpuTime();shapes(j==0?32:120);times[j][i]=(thread.getCurrentThreadCpuTime()-t)/1e6;bytes[j][i]=(thread.getThreadAllocatedBytes(tid)-b)/1024.0;}
        for(int j=0;j<2;j++) {
            Arrays.sort(times[j]);Arrays.sort(bytes[j]);int count=j==0?32:120;
            int[] ids=new int[count];Arrays.fill(ids,-1);float[] arms=new float[count*Legion.STRIDE+5];
            FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());int size;
            try {new LegionPacket(42,true,0,1,Vec3.ZERO,arms,ids).encode(buffer);size=buffer.readableBytes();}finally{buffer.release();}
            System.out.printf("SERVER_SHAPES arms=%d medianCpuMs=%.4f p95CpuMs=%.4f heapKiB=%.2f capsules=%d packetBytes=%d payloadKiBPerSec=%.2f%n",count,times[j][n/2],times[j][(int)(n*.95)],bytes[j][n/2],count*Legion.CAPSULES,size,size*10/1024.0);
        }
        System.out.println("Collision shape math only; world lookup, AI, terrain updates and compression excluded. "+sink);
    }
}
