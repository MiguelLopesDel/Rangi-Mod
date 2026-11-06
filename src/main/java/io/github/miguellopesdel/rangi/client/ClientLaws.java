package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.law.Laws;
import io.github.miguellopesdel.rangi.network.LawSyncPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/** The Domains of Laws this client knows about, and their bubbles (seen by everyone). */
public final class ClientLaws {
    private static final int LAT = 40, LON = 80;
    private static volatile List<Laws.Domain> domains = List.of();
    private static Object world;

    private ClientLaws() {
    }

    public static void install() {
        Laws.clientDomains = ClientLaws::current;
    }

    public static void accept(LawSyncPacket packet) {
        world = Minecraft.getInstance().level;
        domains = List.copyOf(packet.domains());
    }

    /** Only the domains of the dimension this client is in (stale lists die with the world). */
    private static List<Laws.Domain> current() {
        var level = Minecraft.getInstance().level;
        if (level == null || world != level) {
            return List.of();
        }
        List<Laws.Domain> list = domains;
        return list.stream().filter(d -> d.dimension().equals(level.dimension())).toList();
    }

    public static void render(PoseStack poseStack, Camera camera, float partial) {
        List<Laws.Domain> list = current();
        if (list.isEmpty()) {
            return;
        }
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(PetrifyRenderTypes.LAW_DOME);
        Matrix4f m = poseStack.last().pose();
        Vec3 cam = camera.getPosition();
        for (Laws.Domain d : list) {
            int c = d.rule().color;
            int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            Vec3 centre = d.centre().subtract(cam);
            double radius = d.radius();
            for (int i = 0; i < LAT; i++) {
                for (int j = 0; j < LON; j++) {
                    vertex(vc, m, centre, radius, i, j, r, g, b);
                    vertex(vc, m, centre, radius, i + 1, j, r, g, b);
                    vertex(vc, m, centre, radius, i + 1, j + 1, r, g, b);
                    vertex(vc, m, centre, radius, i, j + 1, r, g, b);
                }
            }
        }
        buffers.endBatch(PetrifyRenderTypes.LAW_DOME);
    }

    /** One point of the sphere; alpha carries how edge-on it is to the camera (the shader's rim). */
    private static void vertex(VertexConsumer vc, Matrix4f m, Vec3 centre, double radius, int i, int j, int r, int g, int b) {
        double lat = Math.PI * i / LAT - Math.PI / 2, lon = 2 * Math.PI * j / LON;
        double cl = Math.cos(lat);
        Vec3 n = new Vec3(cl * Math.cos(lon), Math.sin(lat), cl * Math.sin(lon));
        Vec3 p = centre.add(n.scale(radius));
        double dist = p.length();
        float fresnel = dist < 1e-6 ? 1.0F : (float) (1.0 - Math.abs(n.dot(p.scale(-1 / dist))));
        int alpha = (int) (Mth.clamp(fresnel, 0, 1) * 255);
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, alpha).uv(j / (float) LON, i / (float) LAT).endVertex();
    }
}
