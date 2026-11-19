package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.EclipseStrikePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Aurelia's eclipse beam: a thread of light that falls from the sky, lands as a violet column, and blinks the eyes of those it hits. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientEclipse {
    private static final int LINGER = 26;
    private static final double HEIGHT = 56;
    /** Each blink: when the lids start to close and how long they take to open again, in ticks. */
    private static final float[][] BLINKS = {{0, 8}, {10, 6}, {18, 5}, {25, 9}};
    private static final List<Strike> STRIKES = new ArrayList<>();
    private static int blinkAge = -1;

    private static final class Strike {
        final Vec3 at;
        final int fall;
        int age;

        Strike(Vec3 at, int fall) {
            this.at = at;
            this.fall = fall;
        }
    }

    private ClientEclipse() {
    }

    public static void accept(EclipseStrikePacket packet) {
        if (packet.blind()) blinkAge = 0;
        else STRIKES.add(new Strike(packet.at(), Math.max(1, packet.fallTicks())));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            STRIKES.clear();
            blinkAge = -1;
            return;
        }
        if (mc.isPaused()) return;
        STRIKES.removeIf(s -> ++s.age > s.fall + LINGER);
        if (blinkAge >= 0 && ++blinkAge > 36) blinkAge = -1;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || STRIKES.isEmpty()) return;
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(FirmamentRenderTypes.GLOW);
        Vec3 cam = event.getCamera().getPosition();
        Matrix4f matrix = event.getPoseStack().last().pose();
        float partial = event.getPartialTick();
        for (Strike strike : STRIKES) {
            float t = strike.age + partial;
            double x = strike.at.x - cam.x, z = strike.at.z - cam.z;
            double ground = strike.at.y - cam.y, sky = ground + HEIGHT;
            float spin = t * .05F;
            if (t < strike.fall) {
                // The warning: a hair-thin thread and a head of light sliding down it, a ring tightening on the ground.
                float k = t / strike.fall;
                double head = sky - (sky - ground) * k * k;
                column(out, matrix, x, z, ground, sky, .05, 0x50a070ff, spin);
                column(out, matrix, x, z, head, sky, .25 + .35 * k, (int) (90 + 120 * k) << 24 | 0x9a5cf0, spin);
                column(out, matrix, x, z, head - .6, head + .6, .7 * k + .2, 0xc0e8d8ff, spin);
                ring(out, matrix, x, ground + .06, z, 2.2 - .6 * k, .12, (int) (60 + 140 * k) << 24 | 0xb07aff, spin);
            } else {
                float k = (t - strike.fall) / LINGER, fade = 1 - k;
                column(out, matrix, x, z, ground, sky, .55 * fade + .08, (int) (255 * fade) << 24 | 0xf2e6ff, spin);
                column(out, matrix, x, z, ground, sky, 1.3 * (1 - .4 * k), (int) (170 * fade) << 24 | 0x8a4be0, spin);
                column(out, matrix, x, z, ground, sky, 2.1 * (1 - .2 * k), (int) (70 * fade) << 24 | 0x6a2cc0, spin);
                ring(out, matrix, x, ground + .06, z, 1.4 + k * 4.5, .35 * fade + .05, (int) (200 * fade) << 24 | 0xc597ff, spin);
                ring(out, matrix, x, ground + .08, z, 1 + k * 2.2, .2, (int) (120 * fade) << 24 | 0xf2e6ff, -spin);
            }
        }
        buffers.endBatch(FirmamentRenderTypes.GLOW);
    }

    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        if (blinkAge < 0) return;
        float t = blinkAge + event.getPartialTick(), closed = 0;
        for (float[] blink : BLINKS) {
            if (t >= blink[0] && t <= blink[0] + blink[1]) closed = Mth.sin((t - blink[0]) / blink[1] * Mth.PI);
        }
        int w = event.getWindow().getGuiScaledWidth(), h = event.getWindow().getGuiScaledHeight();
        if (t < 3) event.getGuiGraphics().fill(0, 0, w, h, (int) (150 * (1 - t / 3)) << 24 | 0xb88cff);
        if (closed <= 0) return;
        // Eyelids: two black bands meeting in the middle, with a violet afterglow at their edges.
        int lid = (int) (h / 2F * Math.min(1, closed * 1.15F));
        event.getGuiGraphics().fill(0, 0, w, lid, 0xf5030106);
        event.getGuiGraphics().fill(0, h - lid, w, h, 0xf5030106);
        event.getGuiGraphics().fill(0, lid, w, Math.min(h, lid + 3), (int) (110 * closed) << 24 | 0x6a2cc0);
        event.getGuiGraphics().fill(0, Math.max(0, h - lid - 3), w, h - lid, (int) (110 * closed) << 24 | 0x6a2cc0);
    }

    /** A column of light: six vertical planes crossing on its axis. */
    private static void column(VertexConsumer out, Matrix4f matrix, double x, double z, double bottom, double top,
                               double radius, int color, float spin) {
        for (int i = 0; i < 6; i++) {
            double angle = spin + i * Math.PI / 6;
            float dx = (float) (Math.cos(angle) * radius), dz = (float) (Math.sin(angle) * radius);
            vertex(out, matrix, x + dx, bottom, z + dz, color);
            vertex(out, matrix, x - dx, bottom, z - dz, color);
            vertex(out, matrix, x - dx, top, z - dz, color);
            vertex(out, matrix, x + dx, top, z + dz, color);
        }
    }

    private static void ring(VertexConsumer out, Matrix4f matrix, double x, double y, double z, double radius,
                             double width, int color, float spin) {
        int segments = 32;
        for (int i = 0; i < segments; i++) {
            double a = spin + i * Mth.TWO_PI / segments, b = spin + (i + 1) * Mth.TWO_PI / segments;
            double inner = radius - width, outer = radius + width;
            vertex(out, matrix, x + Math.cos(a) * inner, y, z + Math.sin(a) * inner, color);
            vertex(out, matrix, x + Math.cos(a) * outer, y, z + Math.sin(a) * outer, color);
            vertex(out, matrix, x + Math.cos(b) * outer, y, z + Math.sin(b) * outer, color);
            vertex(out, matrix, x + Math.cos(b) * inner, y, z + Math.sin(b) * inner, color);
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, double x, double y, double z, int color) {
        out.vertex(matrix, (float) x, (float) y, (float) z)
                .color(color >>> 16 & 255, color >>> 8 & 255, color & 255, color >>> 24).endVertex();
    }
}
