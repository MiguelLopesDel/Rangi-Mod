package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.firmament.EndBeast;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A beast of the end: a serpent of void and starlight. The body follows the very path its head
 * has swum, segment by segment, tapering to the tail; rows of cold lights pulse down its flanks,
 * a fin of light runs along its back, and four eyes burn in its head above working jaws.
 */
public class EndBeastRenderer extends EntityRenderer<EndBeast> {
    private static final ResourceLocation NONE = Rangi.id("textures/entity/cosmic_eye.png");
    private static final int SEGMENTS = 46, KEEP = 260;
    private static final double SPACING = 1.6;
    private static final Map<EndBeast, ArrayDeque<Vec3>> PATHS = new WeakHashMap<>();
    private static final Map<EndBeast, Integer> LAST_TICK = new WeakHashMap<>();
    private static Vec3 eye = Vec3.ZERO;

    public EndBeastRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0;
    }

    @Override
    public ResourceLocation getTextureLocation(EndBeast beast) {
        return NONE;
    }

    @Override
    public boolean shouldRender(EndBeast beast, Frustum frustum, double x, double y, double z) {
        return beast.distanceToSqr(x, y, z) < 512 * 512;
    }

    @Override
    public void render(EndBeast beast, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        ArrayDeque<Vec3> path = PATHS.computeIfAbsent(beast, b -> new ArrayDeque<>());
        Integer last = LAST_TICK.get(beast);
        if (last == null || last != beast.tickCount) {
            LAST_TICK.put(beast, beast.tickCount);
            path.addFirst(beast.position());
            while (path.size() > KEEP) path.removeLast();
        }
        Vec3 head = beast.getPosition(partial);
        List<Vec3> spine = spine(head, path, beast.getViewVector(partial));
        float time = beast.tickCount + partial;
        Matrix4f m = pose.last().pose();
        // where the camera stands, in the head's own space: lights are turned toward it
        eye = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().subtract(head);
        VertexConsumer body = buffers.getBuffer(FirmamentRenderTypes.BODY);
        for (int i = spine.size() - 1; i >= 0; i--) {
            Vec3 p = spine.get(i).subtract(head);
            float r = radius(i);
            Vec3 fwd = forward(spine, i);
            if (i == 0) {
                // the head: longer than it is wide, and its jaws
                ellipsoid(body, m, p.add(fwd.scale(1.2)), fwd, r, r * 1.7F, time, i);
                jaws(body, m, p.add(fwd.scale(2.6)), fwd, r, time);
            } else {
                ellipsoid(body, m, p, fwd, r, r * 1.15F, time, i);
            }
        }
        VertexConsumer glow = buffers.getBuffer(FirmamentRenderTypes.GLOW);
        for (int i = 0; i < spine.size(); i++) {
            Vec3 p = spine.get(i).subtract(head);
            Vec3 fwd = forward(spine, i);
            Vec3 side = fwd.cross(new Vec3(0, 1, 0));
            side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
            Vec3 up = side.cross(fwd).normalize();
            float r = radius(i);
            float pulse = 0.35F + 0.65F * (0.5F + 0.5F * Mth.sin(i * 0.55F - time * 0.25F));
            for (int s = -1; s <= 1; s += 2) {
                Vec3 spot = p.add(side.scale(s * r * 0.92)).add(up.scale(r * 0.15));
                star(glow, m, spot, 0.28F + r * 0.06F, 0.35F, 0.95F, 1.0F, pulse);
            }
            if (i > 0 && i < spine.size() - 4) {
                Vec3 base = p.add(up.scale(r * 0.95)), tip = p.add(up.scale(r * 0.95 + 1.0 + r * 0.35));
                fin(glow, m, base, tip, spine.get(i - 1).subtract(head).add(up.scale(radius(i - 1) * 0.95)), 0.4F, 0.85F, 1.0F, 0.55F * pulse);
            }
        }
        // its eyes
        Vec3 fwd0 = forward(spine, 0);
        Vec3 side0 = fwd0.cross(new Vec3(0, 1, 0));
        side0 = side0.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side0.normalize();
        Vec3 up0 = side0.cross(fwd0).normalize();
        float hr = radius(0);
        for (int s = -1; s <= 1; s += 2) {
            for (int row = 0; row < 2; row++) {
                Vec3 socket = fwd0.scale(1.2 + hr * 1.1 - row * 0.9).add(side0.scale(s * hr * (0.78 - row * 0.1))).add(up0.scale(hr * (0.45 - row * 0.25)));
                star(glow, m, socket, 0.55F - row * 0.12F, 1.0F, 0.25F, 0.85F, 1.0F);
                star(glow, m, socket, 1.6F - row * 0.3F, 0.9F, 0.15F, 0.6F, 0.35F);
            }
        }
        super.render(beast, yaw, partial, pose, buffers, light);
    }

    /** Points down the body, a segment apart, along the path the head has taken. */
    private static List<Vec3> spine(Vec3 head, ArrayDeque<Vec3> path, Vec3 look) {
        List<Vec3> out = new ArrayList<>(SEGMENTS);
        out.add(head);
        Vec3 prev = head;
        double carried = 0;
        Iterator<Vec3> it = path.iterator();
        while (out.size() < SEGMENTS && it.hasNext()) {
            Vec3 next = it.next();
            double d = prev.distanceTo(next);
            while (carried + d >= SPACING && out.size() < SEGMENTS) {
                double t = (SPACING - carried) / d;
                prev = prev.lerp(next, t);
                out.add(prev);
                d = prev.distanceTo(next);
                carried = 0;
            }
            carried += d;
            prev = next;
        }
        // newly come: the rest of the body trails straight behind
        Vec3 back = look.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, -1) : look.normalize().scale(-1);
        while (out.size() < SEGMENTS) out.add(out.get(out.size() - 1).add(back.scale(SPACING)));
        return out;
    }

    /** Thick behind the head, tapering to a whip of a tail. */
    private static float radius(int i) {
        float t = i / (float) (SEGMENTS - 1);
        if (i == 0) return 2.6F;
        float swell = (float) Math.sin(Math.min(1, t * 5) * Math.PI / 2);
        return 0.25F + 2.5F * (float) Math.pow(1 - t, 0.75) * (0.75F + 0.25F * swell);
    }

    private static Vec3 forward(List<Vec3> spine, int i) {
        Vec3 a = spine.get(Math.max(0, i - 1)), b = spine.get(Math.min(spine.size() - 1, i + 1));
        Vec3 d = a.subtract(b);
        return d.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : d.normalize();
    }

    /** One segment: an egg of void, shaded, starred with faint specks. */
    private static void ellipsoid(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 fwd, float r, float length, float time, int index) {
        Vec3 side = fwd.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(fwd).normalize();
        int lon = 12, lat = 7;
        Vec3 lightDir = new Vec3(0.3, 0.85, 0.4).normalize();
        for (int j = 0; j < lat; j++) {
            for (int i = 0; i < lon; i++) {
                Vec3[] q = new Vec3[4];
                float[] l = new float[4];
                int[][] corners = {{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                for (int k = 0; k < 4; k++) {
                    double a = corners[k][0] * Math.PI * 2 / lon, b = corners[k][1] * Math.PI / lat;
                    Vec3 n = fwd.scale(Math.cos(b)).add(side.scale(Math.sin(b) * Math.cos(a))).add(up.scale(Math.sin(b) * Math.sin(a)));
                    q[k] = c.add(fwd.scale(Math.cos(b) * length)).add(side.scale(Math.sin(b) * Math.cos(a) * r)).add(up.scale(Math.sin(b) * Math.sin(a) * r));
                    float diffuse = (float) Math.max(0, n.dot(lightDir));
                    int hash = (index * 73 + corners[k][0] * 31 + corners[k][1] * 17) & 63;
                    float speck = hash == 7 ? 0.6F : 0;
                    l[k] = 0.25F + 0.75F * diffuse + speck;
                }
                for (int k = 0; k < 4; k++) {
                    vc.vertex(m, (float) q[k].x, (float) q[k].y, (float) q[k].z).color(0.07F * l[k] + 0.01F, 0.04F * l[k] + 0.005F, 0.13F * l[k] + 0.02F, 1).endVertex();
                }
            }
        }
    }

    /** Two jaws working open and shut. */
    private static void jaws(VertexConsumer vc, Matrix4f m, Vec3 base, Vec3 fwd, float r, float time) {
        Vec3 side = fwd.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(fwd).normalize();
        float open = 0.25F + 0.25F * Mth.sin(time * 0.15F);
        for (int s = -1; s <= 1; s += 2) {
            Vec3 tipDir = fwd.add(up.scale(s * open)).normalize();
            Vec3 tip = base.add(tipDir.scale(r * 1.6));
            Vec3 l = base.add(side.scale(r * 0.8)).add(up.scale(s * r * 0.2)), rr = base.subtract(side.scale(r * 0.8)).add(up.scale(s * r * 0.2));
            for (Vec3 p : new Vec3[]{l, rr, tip, tip}) vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(0.05F, 0.02F, 0.08F, 1).endVertex();
        }
    }

    /** A soft point of light. */
    private static void star(VertexConsumer vc, Matrix4f m, Vec3 c, float size, float r, float g, float b, float a) {
        int seg = 10;
        Vec3 toCamera = c.subtract(eye);
        Vec3 n = toCamera.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : toCamera.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 p0 = c.add(ax.scale(Mth.cos(a0) * size)).add(ay.scale(Mth.sin(a0) * size));
            Vec3 p1 = c.add(ax.scale(Mth.cos(a1) * size)).add(ay.scale(Mth.sin(a1) * size));
            vc.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(r, g, b, a).endVertex();
            vc.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, 0).endVertex();
            vc.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, 0).endVertex();
            vc.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(r, g, b, a).endVertex();
        }
    }

    /** A fin of light between two points of the back, rising to a tip. */
    private static void fin(VertexConsumer vc, Matrix4f m, Vec3 base, Vec3 tip, Vec3 prevBase, float r, float g, float b, float a) {
        vc.vertex(m, (float) base.x, (float) base.y, (float) base.z).color(r, g, b, a).endVertex();
        vc.vertex(m, (float) prevBase.x, (float) prevBase.y, (float) prevBase.z).color(r, g, b, a).endVertex();
        vc.vertex(m, (float) tip.x, (float) tip.y, (float) tip.z).color(r, g, b, 0).endVertex();
        vc.vertex(m, (float) tip.x, (float) tip.y, (float) tip.z).color(r, g, b, 0).endVertex();
    }
}
