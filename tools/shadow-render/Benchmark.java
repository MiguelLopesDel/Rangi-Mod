package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.world.phys.Vec3;
import io.github.miguellopesdel.rangi.arms.Legion;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Headless benchmark of the actual arm poses and both tessellators; creates no game or GL context. */
public final class Benchmark {
    private static volatile long sink;
    private static final ClientArms.Frame REUSED_FRAME = new ClientArms.Frame();
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private static ClientArms.Frame scene(int count, double clock) throws Exception {
        ClientArms.Frame frame = REUSED_FRAME; frame.reset();
        Method arm = ClientLegion.class.getDeclaredMethod("buildArm", ClientArms.Frame.class, Vec3.class, Vec3.class,
                Legion.Grip.class, double.class, double.class, int.class, Vec3.class, net.minecraft.world.entity.Entity.class, Vec3.class, io.github.miguellopesdel.rangi.arms.Contact.Solid.class);
        arm.setAccessible(true);
        for (int i = 0; i < count; i++) {
            double angle = i * Math.PI * 2 / count;
            Vec3 root = new Vec3(Math.cos(angle) * 8, 8 + i % 4, Math.sin(angle) * 8);
            Vec3 tip = new Vec3(Math.cos(angle + .3) * (24 + i % 6), 12 + i % 7, Math.sin(angle + .3) * 32);
            arm.invoke(null, frame, root, tip, Legion.Grip.values()[i % 4], 1.0, clock, i, Vec3.ZERO, null, null, null);
        }
        return frame;
    }

    private static ByteBuffer buffer(ShadowMesh mesh, String name) throws Exception {
        Field f = ShadowMesh.class.getDeclaredField(name); f.setAccessible(true);
        return ((ByteBuffer) f.get(mesh)).duplicate().order(ByteOrder.nativeOrder());
    }

    private static void optimized(ClientArms.Frame frame) {
        ShadowMesh mesh = ShadowMesh.begin();
        for (ClientArms.SurfacePath tube : frame.tubes) mesh.tube(tube);
        for (ClientArms.Palm palm : frame.palms) mesh.palm(palm);
        sink += frame.tubes.size();
    }

    private static void verify(BufferBuilder old, ClientArms.Frame frame) throws Exception {
        optimized(frame);
        ShadowMesh mesh = ShadowMesh.begin();
        for (ClientArms.SurfacePath tube : frame.tubes) mesh.tube(tube);
        for (ClientArms.Palm palm : frame.palms) mesh.palm(palm);
        ByteBuffer vertices = buffer(mesh, "vertices"), indices = buffer(mesh, "indices");
        int indexCount = indices.position() / 4;
        if (vertices.position() % 32 != 0 || ShadowMesh.FORMAT.getVertexSize() != 32)
            throw new AssertionError("Unexpected vertex stride");
        float maxPositionError = 0, maxColorError = 0;
        for (int pass = 0; pass < 3; pass++) {
            float widen = pass == 0 ? 1.9F : pass == 1 ? 1.4F : 1;
            float fade = pass == 0 ? .14F : pass == 1 ? .3F : 1;
            ReferenceShadowMesh.pass(old, frame, widen, fade, pass == 2);
            var result = old.end();
            ByteBuffer reference = result.vertexBuffer().order(ByteOrder.nativeOrder());
            int quads = reference.remaining() / 64;
            if (quads * 6 != indexCount) throw new AssertionError("Topology count mismatch");
            for (int q = 0; q < quads; q++) {
                int[] corners = {0, 1, 2, 4};
                for (int corner = 0; corner < 4; corner++) {
                    int v = indices.getInt((q * 6 + corners[corner]) * 4) * 32;
                    float[] p = new float[3], normal = new float[3];
                    for (int axis = 0; axis < 3; axis++) {
                        p[axis] = vertices.getFloat(v + axis * 4) + vertices.getFloat(v + 16 + axis * 4) * (widen - 1);
                        float actual = reference.getFloat((q * 4 + corner) * 16 + axis * 4);
                        maxPositionError = Math.max(maxPositionError, Math.abs(p[axis] - actual));
                        normal[axis] = vertices.get(v + 28 + axis) / 127F;
                    }
                    double nl = Math.sqrt(normal[0]*normal[0]+normal[1]*normal[1]+normal[2]*normal[2]);
                    double pl = Math.sqrt(p[0]*p[0]+p[1]*p[1]+p[2]*p[2]);
                    double facing = Math.abs((normal[0]*p[0]+normal[1]*p[1]+normal[2]*p[2]) / (nl*pl));
                    float alpha = (vertices.get(v+15)&255)/255F*fade;
                    double rim = Math.pow(1-facing,5);
                    double[] color = pass==2 ? new double[]{.010+.05*rim,.004+.012*rim,.018+.09*rim,alpha}
                            : new double[]{.03,0,.06,alpha*facing*facing};
                    for(int c=0;c<4;c++) {
                        float actual=(reference.get((q*4+corner)*16+12+c)&255)/255F;
                        maxColorError=Math.max(maxColorError,Math.abs((float)color[c]-actual));
                    }
                }
            }
            result.release();
        }
        if (maxPositionError > .00005F || maxColorError > .025F)
            throw new AssertionError("Surface changed: position="+maxPositionError+" color="+maxColorError);
        System.out.printf("GEOMETRY_OK indexedVertices=%d indexCount=%d maxPositionError=%.8f maxColorError=%.6f%n",
                vertices.position()/32,indexCount,maxPositionError,maxColorError);
    }

    private static void verifyPoses() {
        ClientArms.Frame actual = new ClientArms.Frame(), expected = new ClientArms.Frame();
        double maxError=0;
        for(int pose=0;pose<64;pose++) {
            actual.reset();expected.reset();
            Vec3 a=new Vec3(-12+pose*.2,4,7),b=a.add(1,3,1),c=a.add(4,2,-1),d=a.add(7,1,2);
            double grow=1+pose*.4,clock=pose*1.7,grown=.1+(pose%10)*.1;
            Vec3 camera=new Vec3(10,7,-4);
            ClientArms.arm(actual,a,b,c,d,grow,clock,.7,grown,camera);
            ReferencePose.arm(expected,a,b,c,d,grow,clock,.7,grown,camera);
            Vec3 dir=d.subtract(c).normalize(),back=new Vec3(0,1,0);
            back=back.subtract(dir.scale(back.dot(dir))).normalize();
            ClientArms.hand(actual,d,dir,back,pose%2==0?1:-1,.3*grow,pose*.03,.12,clock,.7,grown,a,camera);
            ReferencePose.hand(expected,d,dir,back,pose%2==0?1:-1,.3*grow,pose*.03,.12,clock,.7,grown,a,camera);
            if(actual.tubes.size()!=expected.tubes.size())throw new AssertionError("Pose path count");
            for(int i=0;i<actual.tubes.size();i++) {
                var p=actual.tubes.get(i);var q=expected.tubes.get(i);
                for(int k=0;k<p.coordinates.length;k++)maxError=Math.max(maxError,Math.abs(p.coordinates[k]-q.coordinates[k]));
                for(int k=0;k<p.radius.length;k++)maxError=Math.max(maxError,Math.abs(p.radius[k]-q.radius[k]));
            }
        }
        if(maxError>1e-10)throw new AssertionError("Pose drift "+maxError);
        System.out.printf("POSES_OK fixtures=64 maxCoordinateError=%.12f%n",maxError);
    }

    private static void measure(String name, BufferBuilder old, int arms, int warmup, int samples) throws Exception {
        long[] wall = new long[samples], cpu = new long[samples], bytes = new long[samples];
        long tid = Thread.currentThread().getId();
        for (int n=-warmup;n<samples;n++) {
            long allocated=THREADS.getThreadAllocatedBytes(tid), ct=THREADS.getCurrentThreadCpuTime(), wt=System.nanoTime();
            ClientArms.Frame frame=scene(arms,100+n*.7);
            if(name.equals("reference"))ReferenceShadowMesh.build(old,frame);else optimized(frame);
            long w=System.nanoTime()-wt,c=THREADS.getCurrentThreadCpuTime()-ct,b=THREADS.getThreadAllocatedBytes(tid)-allocated;
            if(n>=0){wall[n]=w;cpu[n]=c;bytes[n]=b;}
        }
        Arrays.sort(wall);Arrays.sort(cpu);Arrays.sort(bytes);
        System.out.printf("%s arms=%d samples=%d wallMedianMs=%.3f wallP95Ms=%.3f cpuMedianMs=%.3f allocationMedianMiB=%.3f%n",
                name,arms,samples,wall[samples/2]/1e6,wall[(int)(samples*.95)]/1e6,cpu[samples/2]/1e6,bytes[samples/2]/1048576.0);
    }
    public static void main(String[] args) throws Exception {
        BufferBuilder old = new BufferBuilder(1<<20);
        verifyPoses();
        verify(old,scene(32,100));
        verify(old,scene(1,101));
        verify(old,scene(8,102));
        verify(old,scene(32,103));
        int warmup=args.length>0?Integer.parseInt(args[0]):30,samples=args.length>1?Integer.parseInt(args[1]):80;
        measure("reference",old,32,warmup,samples);
        measure("indexed",old,32,warmup,samples);
        System.out.println("CPU tessellation only; GPU upload, draw and game simulation are excluded. checksum="+sink);
    }
}
