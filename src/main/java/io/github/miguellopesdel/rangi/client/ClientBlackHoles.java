package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.authority.BlackHoles;
import io.github.miguellopesdel.rangi.network.BlackHolePacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL30;

import java.util.HashMap;
import java.util.Map;

/**
 * Black holes on the client: the hole itself (shadow, photon ring, accretion disc), the
 * gravitational lens that bends the rendered world around it, and spaghettification: bodies
 * near it are stretched along the line to the hole and squeezed across it.
 */
public final class ClientBlackHoles {
    private static final float HALF_SIZE = 7.0F;

    private static final class Hole {
        final Vec3 start, velocity;
        final int kind, life, follow;
        final float size, startAge;
        float age;

        Hole(BlackHolePacket p) {
            this.start = new Vec3(p.x(), p.y(), p.z());
            this.velocity = new Vec3(p.vx(), p.vy(), p.vz());
            this.kind = p.kind();
            this.life = p.life();
            this.follow = p.follow();
            this.size = p.size();
            this.age = p.age();
            this.startAge = p.age();
        }

        /** Where it is now: flying on from where it was sent, or riding over its owner. */
        Vec3 pos(float partial) {
            if (follow >= 0 && Minecraft.getInstance().level != null) {
                Entity owner = Minecraft.getInstance().level.getEntity(follow);
                if (owner != null) {
                    return owner.getPosition(partial).add(0, owner.getBbHeight() + 0.9, 0);
                }
            }
            return start.add(velocity.scale(age + partial - startAge));
        }

        /** 0..1: forming during the first second, evaporating during the last (kept ones never fade). */
        float formed(float partial) {
            float a = age + partial;
            float out = life > 0 ? (life - a) / 20.0F : 1.0F;
            return Mth.clamp(Math.min(a / 20.0F, out), 0, 1);
        }

        /** What the shader draws: 1 a black hole, 0.5 a white one, 0 nothing (a lens alone). */
        int colour() {
            return kind == BlackHoles.LENS ? 0 : kind == BlackHoles.WHITE ? 128 : 255;
        }

        /** Whether it draws bodies in (spaghettification). */
        boolean pulls() {
            return kind == BlackHoles.BLACK || kind == BlackHoles.PROJECTILE;
        }
    }

    private static final Map<Integer, Hole> HOLES = new HashMap<>();
    private static Object world;
    private static RenderTarget scene;

    private ClientBlackHoles() {
    }

    public static void accept(BlackHolePacket p) {
        sync();
        if (p.on()) {
            HOLES.put(p.id(), new Hole(p));
        } else {
            HOLES.remove(p.id());
        }
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            HOLES.clear();
        }
    }

    public static void tick() {
        sync();
        HOLES.values().removeIf(h -> ++h.age > h.life + 10 && h.life > 0);
    }

    // ------------------------------------------------------------------ the hole

    public static void render(PoseStack pose, Camera camera, float partial) {
        if (HOLES.isEmpty()) {
            return;
        }
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(PetrifyRenderTypes.BLACK_HOLE);
        Matrix4f m = pose.last().pose();
        Vec3 cam = camera.getPosition();
        Vector3f l = camera.getLeftVector(), u = camera.getUpVector();
        Vec3 leftUnit = new Vec3(l.x(), l.y(), l.z()), upUnit = new Vec3(u.x(), u.y(), u.z());
        for (Hole h : HOLES.values()) {
            if (h.kind == BlackHoles.LENS) {
                continue; // a lens alone has no body: only the bent light (the lens pass)
            }
            int a = (int) (h.formed(partial) * 255);
            int kind = h.colour();
            Vec3 c = h.pos(partial).subtract(cam);
            Vec3 left = leftUnit.scale(HALF_SIZE * h.size), up = upUnit.scale(HALF_SIZE * h.size);
            corner(vc, m, c.add(left).subtract(up), kind, a, -1, -1);
            corner(vc, m, c.subtract(left).subtract(up), kind, a, 1, -1);
            corner(vc, m, c.subtract(left).add(up), kind, a, 1, 1);
            corner(vc, m, c.add(left).add(up), kind, a, -1, 1);
        }
        buffers.endBatch(PetrifyRenderTypes.BLACK_HOLE);
    }

    private static void corner(VertexConsumer vc, Matrix4f m, Vec3 p, int kind, int alpha, float u, float v) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(kind, 255, 255, alpha).uv(u, v).endVertex();
    }

    // ------------------------------------------------------------------ the lens

    /** After the world is drawn: bend what is on screen around each hole in view. */
    public static void lens(PoseStack pose, Matrix4f projection, Camera camera, float partial) {
        if (HOLES.isEmpty() || PetrifyRenderTypes.lensShader() == null) {
            return;
        }
        var mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        int w = main.width, h = main.height;
        if (scene == null || scene.width != w || scene.height != h) {
            if (scene != null) {
                scene.destroyBuffers();
            }
            scene = new TextureTarget(w, h, false, Minecraft.ON_OSX);
        }
        Matrix4f view = new Matrix4f(projection).mul(pose.last().pose());
        Vec3 cam = camera.getPosition();
        Vector3f l = camera.getLeftVector();
        for (Hole hole : HOLES.values()) {
            Vec3 rel = hole.pos(partial).subtract(cam);
            Vector4f c = view.transform(new Vector4f((float) rel.x, (float) rel.y, (float) rel.z, 1));
            if (c.w < 0.1F) {
                continue; // behind the camera
            }
            float nx = c.x / c.w, ny = c.y / c.w;
            if (Math.abs(nx) > 2 || Math.abs(ny) > 2) {
                continue;
            }
            double horizon = BlackHoles.HORIZON * hole.size;
            Vec3 edge = rel.add(l.x() * horizon, l.y() * horizon, l.z() * horizon);
            Vector4f e = view.transform(new Vector4f((float) edge.x, (float) edge.y, (float) edge.z, 1));
            float aspect = w / (float) h;
            float rx = (e.x / e.w - nx) * 0.5F * aspect, ry = (e.y / e.w - ny) * 0.5F;
            float radius = (float) Math.sqrt(rx * rx + ry * ry) * hole.formed(partial);
            if (radius < 1.0E-4F) {
                continue;
            }
            // copy what is on screen, then draw it back bent
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scene.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL30.GL_COLOR_BUFFER_BIT, GL30.GL_NEAREST);
            main.bindWrite(false);
            var shader = PetrifyRenderTypes.lensShader();
            shader.safeGetUniform("Center").set(nx * 0.5F + 0.5F, ny * 0.5F + 0.5F);
            shader.safeGetUniform("Radius").set(radius);
            shader.safeGetUniform("Aspect").set(aspect);
            // a black hole: a black core; a lens alone: the light bent round over what it hides;
            // a white hole: its own blazing core, bending light gently
            shader.safeGetUniform("Strength").set(hole.kind == BlackHoles.WHITE ? 1.0F : hole.kind == BlackHoles.LENS ? 2.5F : 2.0F);
            shader.safeGetUniform("Core").set(hole.kind == BlackHoles.LENS ? 1.0F : hole.kind == BlackHoles.WHITE ? 2.0F : 0.0F);
            RenderSystem.setShader(PetrifyRenderTypes::lensShader);
            RenderSystem.setShaderTexture(0, scene.getColorTextureId());
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableBlend();
            BufferBuilder b = Tesselator.getInstance().getBuilder();
            b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            b.vertex(-1, -1, 0).uv(0, 0).endVertex();
            b.vertex(1, -1, 0).uv(1, 0).endVertex();
            b.vertex(1, 1, 0).uv(1, 1).endVertex();
            b.vertex(-1, 1, 0).uv(0, 1).endVertex();
            BufferUploader.drawWithShader(b.end());
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    // ------------------------------------------------------------------ spaghettification

    /**
     * A body near a hole is stretched along the line to it and squeezed across it, more and
     * more as it nears the horizon. In the world-aligned frame at the body (the render pose right
     * after the dispatcher moves to the entity). Null when it is far from every hole.
     */
    public static Matrix4f stretch(Entity e, float partial) {
        if (HOLES.isEmpty()) {
            return null;
        }
        Vec3 at = e.getPosition(partial).add(0, e.getBbHeight() / 2, 0);
        Hole nearest = null;
        double best = 16 * 16;
        for (Hole h : HOLES.values()) {
            if (!h.pulls()) {
                continue;
            }
            double d = h.pos(partial).distanceToSqr(at);
            if (d < best) {
                best = d;
                nearest = h;
            }
        }
        if (nearest == null) {
            return null;
        }
        double d = Math.sqrt(best);
        Vec3 a = nearest.pos(partial).subtract(at).normalize();
        float s = (float) Math.min(9.0, 1.0 + 14.0 / Math.max(d * d, 0.6)) * nearest.formed(partial) + (1 - nearest.formed(partial));
        if (s < 1.02F) {
            return null;
        }
        float squeeze = (float) (1.0 / Math.sqrt(s));
        float k = s - squeeze;
        float ax = (float) a.x, ay = (float) a.y, az = (float) a.z;
        // M = squeeze * I + (s - squeeze) * a a^T, then the body is drawn toward the hole
        Matrix4f m = new Matrix4f(
                squeeze + k * ax * ax, k * ax * ay, k * ax * az, 0,
                k * ay * ax, squeeze + k * ay * ay, k * ay * az, 0,
                k * az * ax, k * az * ay, squeeze + k * az * az, 0,
                0, 0, 0, 1);
        float pull = (float) ((s - 1) * 0.25);
        return new Matrix4f().translation(ax * pull, ay * pull, az * pull).mul(m);
    }
}
