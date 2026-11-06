package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.authority.Exclusion;
import io.github.miguellopesdel.rangi.authority.Passages;
import io.github.miguellopesdel.rangi.network.ExclusionPacket;
import io.github.miguellopesdel.rangi.network.PassageSyncPacket;
import io.github.miguellopesdel.rangi.network.PrisonSyncPacket;
import io.github.miguellopesdel.rangi.network.SentencePacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Client side of the Authorities: prison outlines (owner only), sentence counters, exclusion, passages. */
public final class ClientAuthorities {
    private static volatile List<AABB> prisons = List.of();
    private static final Map<Integer, Integer> SENTENCES = new HashMap<>();
    private static volatile List<Passages.End> passages = List.of();
    private static Object world;

    private ClientAuthorities() {
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            prisons = List.of();
            SENTENCES.clear();
            Exclusion.CLIENT.clear();
        }
    }

    public static void prisons(PrisonSyncPacket packet) {
        sync();
        prisons = List.copyOf(packet.boxes());
    }

    public static void sentence(SentencePacket packet) {
        sync();
        if (packet.left() < 0) {
            SENTENCES.remove(packet.entityId());
        } else {
            SENTENCES.put(packet.entityId(), packet.left());
        }
    }

    public static void exclusion(ExclusionPacket packet) {
        sync();
        if (packet.on()) {
            Exclusion.CLIENT.add(packet.entityId());
        } else {
            Exclusion.CLIENT.remove(packet.entityId());
        }
    }

    /** Space contracting around the local player: the warp streaks flash for those ticks. */
    public static void approach(io.github.miguellopesdel.rangi.network.ApproachPacket packet) {
        var mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getId() == packet.entityId()) {
            ClientFlight.pulse(packet.ticks() + 4);
            io.github.miguellopesdel.rangi.authority.OpenSky.foldUntil = mc.player.tickCount + packet.ticks() + 10;
        }
    }

    /** How far a divided body's pieces are apart (0..1), or 0. */
    public static float apart(Entity e, float partial) { return ClientBodyDivision.apart(e, partial); }

    public static org.joml.Vector3f[] pieces(net.minecraft.world.entity.LivingEntity e, float partial) {
        return ClientBodyDivision.offsets(e, partial);
    }

    public static void passages(PassageSyncPacket packet) {
        sync();
        passages = List.copyOf(packet.ends());
    }

    /** Client tick: counters run down between the server's once-a-second updates. */
    public static void tick() {
        sync();
        ClientBodyDivision.tick();
        SENTENCES.replaceAll((id, left) -> Math.max(0, left - 1));

    }

    public static boolean excluded(Entity e) {
        return Exclusion.CLIENT.contains(e.getId());
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        sync();
        Vec3 cam = camera.getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        // Prisons: a faint cyan box, only on the owner's screen.
        if (!prisons.isEmpty()) {
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            for (AABB box : prisons) {
                LevelRenderer.renderLineBox(pose, lines, box.move(-cam.x, -cam.y, -cam.z), 0.5F, 0.9F, 1.0F, 0.55F);
            }
            buffers.endBatch(RenderType.lines());
        }
        renderPassages(pose, cam, buffers, mc.level.getGameTime() + partial);
        // Sentences: a red countdown over the condemned, for everyone.
        Font font = mc.font;
        for (var entry : SENTENCES.entrySet()) {
            Entity e = mc.level.getEntity(entry.getKey());
            if (e == null) {
                continue;
            }
            Vec3 at = e.getPosition(partial).add(0, e.getBbHeight() + 0.8, 0).subtract(cam);
            pose.pushPose();
            pose.translate(at.x, at.y, at.z);
            pose.mulPose(camera.rotation());
            float scale = 0.035F * (float) Math.max(1.0, at.length() / 16.0);
            pose.scale(-scale, -scale, scale);
            int seconds = Mth.ceil(entry.getValue() / 20.0F);
            Component text = Component.literal("⌛ " + seconds);
            float w = -font.width(text) / 2.0F;
            int color = seconds <= 5 && (mc.level.getGameTime() / 4) % 2 == 0 ? 0xFFFFFFFF : 0xFFE0203A;
            font.drawInBatch(text, w, 0, color, false, pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0x60000000, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** Passage mouths: an oval of the End's starfield with a golden rim. */
    private static void renderPassages(PoseStack pose, Vec3 cam, net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers, float time) {
        if (passages.isEmpty()) {
            return;
        }
        var level = Minecraft.getInstance().level;
        Matrix4f m = pose.last().pose();
        int n = 32;
        VertexConsumer inside = buffers.getBuffer(RenderType.endGateway());
        for (Passages.End e : passages) {
            if (!e.dimension().equals(level.dimension())) {
                continue;
            }
            Vec3 c = e.centre().subtract(cam).add(e.normal().scale(0.005));
            for (int i = 0; i < n; i++) {
                Vec3 a = ring(e, c, i, n, 1.0), b = ring(e, c, i + 1, n, 1.0);
                put(inside, m, c);
                put(inside, m, a);
                put(inside, m, b);
                put(inside, m, c);
            }
        }
        buffers.endBatch(RenderType.endGateway());
        VertexConsumer rim = buffers.getBuffer(RenderType.lightning());
        float pulse = 0.8F + 0.2F * Mth.sin(time * 0.25F);
        for (Passages.End e : passages) {
            if (!e.dimension().equals(level.dimension())) {
                continue;
            }
            Vec3 c = e.centre().subtract(cam).add(e.normal().scale(0.01));
            for (int i = 0; i < n; i++) {
                Vec3 a = ring(e, c, i, n, 1.0), b = ring(e, c, i + 1, n, 1.0);
                Vec3 ao = ring(e, c, i, n, 1.12), bo = ring(e, c, i + 1, n, 1.12);
                int alpha = (int) (220 * pulse);
                rim.vertex(m, (float) a.x, (float) a.y, (float) a.z).color(255, 190, 70, alpha).endVertex();
                rim.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(255, 190, 70, alpha).endVertex();
                rim.vertex(m, (float) bo.x, (float) bo.y, (float) bo.z).color(255, 120, 20, 0).endVertex();
                rim.vertex(m, (float) ao.x, (float) ao.y, (float) ao.z).color(255, 120, 20, 0).endVertex();
            }
        }
        buffers.endBatch(RenderType.lightning());
    }

    private static Vec3 ring(Passages.End e, Vec3 c, int i, int n, double scale) {
        double a = 2 * Math.PI * i / n;
        return c.add(e.right().scale(Math.cos(a) * e.halfWidth() * scale)).add(e.up().scale(Math.sin(a) * e.halfHeight() * scale));
    }

    private static void put(VertexConsumer vc, Matrix4f m, Vec3 p) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).endVertex();
    }
}
