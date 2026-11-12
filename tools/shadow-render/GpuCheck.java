package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryUtil;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Actual GL shader/mesh smoke check in an invisible window; no Minecraft instance is created. */
public final class GpuCheck {
    public static void main(String[] args) throws Exception {
        boolean scaleMode = args.length > 1 && args[1].equals("scale");
        int width = scaleMode ? 1920 : 960, height = scaleMode ? 1080 : 540;
        int armCount = scaleMode && args.length > 2 ? Integer.parseInt(args[2]) : 32;
        if (!GLFW.glfwInit()) throw new IllegalStateException("No window-system GL context available");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_DEPTH_BITS, 24);
        long window = GLFW.glfwCreateWindow(width, height, "Shadow render check", 0, 0);
        if (window == 0) throw new IllegalStateException("Unable to create GL context");
        try {
            GLFW.glfwMakeContextCurrent(window); GL.createCapabilities(); RenderSystem.initRenderThread();
            System.out.println("GL_RENDERER " + GL11.glGetString(GL11.GL_RENDERER));
            Path resources = Path.of("src/main/resources");
            var pack = new PathPackResources("shadow-benchmark", resources, false);
            ResourceProvider provider = location -> {
                Path file = resources.resolve("assets").resolve(location.getNamespace()).resolve(location.getPath());
                return Files.exists(file) ? Optional.of(new Resource(pack, () -> Files.newInputStream(file))) : Optional.empty();
            };
            ShaderInstance program = new ShaderInstance(provider, new ResourceLocation("rangi", "shadow_mesh"), ShadowMesh.FORMAT);
            Field shader = ShadowMesh.class.getDeclaredField("shader"); shader.setAccessible(true); shader.set(null, program);
            boolean loot = args.length > 1 && args[1].equals("loot");
            boolean grasp = loot || args.length > 1 && args[1].equals("grasp");
            ClientArms.Frame frame;
            if (grasp) frame = new ClientArms.Frame();
            else if (scaleMode) frame = ScaleBenchmark.scene(armCount,100);
            else {
                Method scene = Benchmark.class.getDeclaredMethod("scene", int.class, double.class); scene.setAccessible(true);
                frame = (ClientArms.Frame) scene.invoke(null, 32, 100.0);
            }
            double bodyScale = !scaleMode && args.length > 3 ? Double.parseDouble(args[3]) : 1;
            double courierAge = args.length > 4 ? Double.parseDouble(args[4]) : 24;
            double releaseAge = args.length > 5 ? Double.parseDouble(args[5]) : -1;
            GripContact.Profile contact = new GripContact.Profile(.6 * bodyScale, 1.8 * bodyScale);
            if (grasp) {
                frame.reset();
                var origin = net.minecraft.world.phys.Vec3.ZERO;
                var forward = new net.minecraft.world.phys.Vec3(-1, 0, 0);
                var back = new net.minecraft.world.phys.Vec3(0, 0, 1);
                for (double[] band : contact.bands) if (band[1] > band[0]) { band[2] = -.16 * bodyScale; band[3] = .16 * bodyScale; }
                ClientArms.grasp(frame, origin, forward, back, 1, contact, origin);
                ClientArms.arm(frame, new net.minecraft.world.phys.Vec3(1.1, -1.7, .65),
                        new net.minecraft.world.phys.Vec3(.7, -1.2, .6), new net.minecraft.world.phys.Vec3(.1, -.8, .25),
                        new net.minecraft.world.phys.Vec3(0, -contact.span * .55, contact.back() + contact.palmThickness()),
                        Math.max(8, contact.handWidth * 6), 0, 0, 1, origin);
            }
            if (loot) {
                frame.reset();
                ClientArmLoot.courier(frame, net.minecraft.world.phys.Vec3.ZERO, new net.minecraft.world.phys.Vec3(0,0,1),
                        100, 7, net.minecraft.world.phys.Vec3.ZERO, courierAge, releaseAge);
            }
            GripVisualBody body = grasp ? new GripVisualBody(loot) : null;
            if (body != null && !loot) body.model.translation(0, (float)contact.lift, 0).scale((float)bodyScale);
            ShadowMesh mesh = ShadowMesh.begin();
            for (ClientArms.SurfacePath tube : frame.tubes) mesh.tube(tube);
            for (ClientArms.Palm palm : frame.palms) mesh.palm(palm);
            GL11.glViewport(0, 0, width, height);
            GL11.glClearColor(.6F, .65F, .7F, 1);
            RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); RenderSystem.enableDepthTest(); RenderSystem.disableCull();
            Matrix4f view = new Matrix4f().lookAt(0, 44, 92, 0, 10, 0, 0, 1, 0);
            if (scaleMode) {
                boolean close = args.length > 3 && args[3].equals("close");
                view = close ? new Matrix4f().lookAt(0,16,10,0,14,0,0,1,0)
                        : new Matrix4f().lookAt(0,52,120,0,10,0,0,1,0);
            }
            if (grasp) {
                float angle = args.length > 2 ? Float.parseFloat(args[2]) : -35;
                double a = Math.toRadians(angle);
                float distance = (float)Math.max(5.5, contact.span * 1.7);
                if (loot) distance = 1.5f;
                view = new Matrix4f().lookAt((float)Math.sin(a)*distance, distance*.19f, -(float)Math.cos(a)*distance, 0, .15f, 0, 0, 1, 0);
            }
            Matrix4f projection = new Matrix4f().perspective((float)Math.toRadians(50), width/(float)height, .1F, 256F);
            int query = GL15.glGenQueries();
            for (int i=0;i<(scaleMode?160:30);i++) {
                if(scaleMode) mesh=scaleMesh(armCount,100+i*.1);
                RenderSystem.depthMask(true); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                mesh.draw(view, projection);
                if (body != null && (!loot || releaseAge < 0)) body.draw(view, projection);
            }
            GL11.glFinish();
            long[] nanos = new long[120], submits = new long[120], commands = new long[120];
            var cpuThread = java.lang.management.ManagementFactory.getThreadMXBean();
            long[] commandCpu = new long[120];
            for(int i=0;i<nanos.length;i++) {
                if(scaleMode) mesh=scaleMesh(armCount,110+i*.1);
                RenderSystem.depthMask(true); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                long submitted=System.nanoTime(), cpuStarted=cpuThread.getCurrentThreadCpuTime();
                GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, query);
                mesh.draw(view, projection);
                if (body != null && (!loot || releaseAge < 0)) body.draw(view, projection);
                GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                commands[i]=System.nanoTime()-submitted;
                commandCpu[i]=cpuThread.getCurrentThreadCpuTime()-cpuStarted;
                nanos[i]=GL33.glGetQueryObjectui64(query,GL15.GL_QUERY_RESULT);
                submits[i]=System.nanoTime()-submitted;
            }
            java.util.Arrays.sort(nanos); java.util.Arrays.sort(submits);
            java.util.Arrays.sort(commands); java.util.Arrays.sort(commandCpu);
            int error=GL11.glGetError();
            if(error!=GL11.GL_NO_ERROR)throw new AssertionError("GL error "+error);
            ByteBuffer pixels=MemoryUtil.memAlloc(width*height*4);
            try {
                GL11.glReadPixels(0,0,width,height,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
                BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);int changed=0;
                for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
                    int p=(y*width+x)*4,r=pixels.get(p)&255,g=pixels.get(p+1)&255,b=pixels.get(p+2)&255;
                    if(r<140||g<150||b<160)changed++;
                    image.setRGB(x,height-1-y,r<<16|g<<8|b);
                }
                if(changed<1000)throw new AssertionError("Missing geometry: "+changed+" changed pixels");
                ImageIO.write(image,"png",Path.of(args.length>0?args[0]:"/tmp/shadow-gpu-check.png").toFile());
                System.out.printf("GPU_OK scene=%s arms=%d resolution=%dx%d uploads=%s medianMs=%.4f p95Ms=%.4f submitMedianMs=%.4f submitP95Ms=%.4f drawSubmitMedianMs=%.4f drawSubmitCpuMedianMs=%.4f changedPixels=%d%n",
                        loot ? "loot-courier" : grasp ? "grasp-with-body" : "arms", armCount, width, height,
                        scaleMode, nanos[60]/1e6,nanos[114]/1e6,submits[60]/1e6,submits[114]/1e6,commands[60]/1e6,commandCpu[60]/1e6,changed);
            } finally {MemoryUtil.memFree(pixels);}
            GL15.glDeleteQueries(query); program.close();
        } finally {GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate();}
    }
    private static ShadowMesh scaleMesh(int count,double clock) {
        ClientArms.Frame frame=ScaleBenchmark.scene(count,clock);ShadowMesh mesh=ShadowMesh.begin();
        for(ClientArms.SurfacePath path:frame.tubes)mesh.tube(path);
        for(ClientArms.Palm palm:frame.palms)mesh.palm(palm);
        return mesh;
    }

}
