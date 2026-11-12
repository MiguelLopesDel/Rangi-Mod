package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Legion;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.world.phys.Vec3;

/** Matched fully visible scenes: direct production pose and tessellation calls, without a game. */
public final class ScaleBenchmark {
    private static final ClientArms.Frame FRAME = new ClientArms.Frame();
    private static final Vec3[] ROOTS = new Vec3[120], TIPS = new Vec3[120];
    private static final com.sun.management.ThreadMXBean THREAD = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private static volatile int sink;
    static boolean fullDetail;
    private static Field vertices,indices;
    static {
        for(int i=0;i<120;i++) {
            double angle=i*2.399963229728653;
            ROOTS[i]=new Vec3(Math.cos(angle)*8,8+i%4,Math.sin(angle)*8);
            TIPS[i]=new Vec3(Math.cos(angle+.3)*(24+i%6),12+i%7,Math.sin(angle+.3)*32);
        }
        try {vertices=ShadowMesh.class.getDeclaredField("vertices");indices=ShadowMesh.class.getDeclaredField("indices");vertices.setAccessible(true);indices.setAccessible(true);}
        catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    static ClientArms.Frame scene(int count,double clock) {
        FRAME.reset();
        for(int i=0;i<count;i++) {
            if(fullDetail) ClientLegion.buildArm(FRAME,ROOTS[i],TIPS[i],Legion.Grip.values()[i%4],1,clock,i,Vec3.ZERO,null,null,null);
            else ClientLegion.arm(FRAME,ROOTS[i],TIPS[i],Legion.Grip.values()[i%4],1,clock,i,Vec3.ZERO,null,null,null);
        }
        return FRAME;
    }
    private static void render(int count,double clock) {
        ClientArms.Frame frame=scene(count,clock);
        ShadowMesh mesh=ShadowMesh.begin();
        for(ClientArms.SurfacePath path:frame.tubes)mesh.tube(path);
        for(ClientArms.Palm palm:frame.palms)mesh.palm(palm);
        sink=frame.tubes.size();
    }
    public static void main(String[] args)throws Exception {
        fullDetail=args.length>0&&args[0].equals("full");
        System.out.println("DETAIL="+(fullDetail?"full":"distance"));
        THREAD.setThreadAllocatedMemoryEnabled(true);
        for(int i=0;i<800;i++){render(32,i*.1);render(120,i*.1);}
        int samples=800;long tid=Thread.currentThread().getId();
        double[][] wall=new double[2][samples],cpu=new double[2][samples],allocation=new double[2][samples];
        for(int i=0;i<samples;i++)for(int turn=0;turn<2;turn++) {
            int j=(i+turn)%2,count=j==0?32:120;
            long a=THREAD.getThreadAllocatedBytes(tid),c=THREAD.getCurrentThreadCpuTime(),w=System.nanoTime();
            render(count,100+i*.1);
            wall[j][i]=(System.nanoTime()-w)/1e6;cpu[j][i]=(THREAD.getCurrentThreadCpuTime()-c)/1e6;
            allocation[j][i]=(THREAD.getThreadAllocatedBytes(tid)-a)/1024.0;
        }
        for(int j=0;j<2;j++) {
            Arrays.sort(wall[j]);Arrays.sort(cpu[j]);Arrays.sort(allocation[j]);int count=j==0?32:120;render(count,100);
            ShadowMesh mesh=ShadowMesh.begin();ClientArms.Frame frame=scene(count,100);
            for(ClientArms.SurfacePath p:frame.tubes)mesh.tube(p);for(ClientArms.Palm p:frame.palms)mesh.palm(p);
            int vb=((ByteBuffer)vertices.get(mesh)).position(),ib=((ByteBuffer)indices.get(mesh)).position();
            System.out.printf("CLIENT arms=%d medianMs=%.4f p95Ms=%.4f cpuMedianMs=%.4f heapKiB=%.2f vertices=%d indices=%d vertexUploadMiB=%.3f indexMiB=%.3f%n",
                count,wall[j][samples/2],wall[j][(int)(samples*.95)],cpu[j][samples/2],allocation[j][samples/2],vb/32,ib/4,vb/1048576.0,ib/1048576.0);
        }
        System.out.println("CPU pose and tessellation; no culling, victims, world queries or GPU upload included. "+sink);
    }
}
