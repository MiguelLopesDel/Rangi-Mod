package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.firmament.Firmament;
import io.github.miguellopesdel.rangi.network.FirmamentPacket;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Everything the Firmament shows, drawn on each client: a rift torn in the sky with space behind
 * it (stars, a nebula, planets turning), lightning of its own with branches, a flash and a shaking
 * view, burning meteors with trails and the shockwave of their impact, the sun and moon racing
 * smoothly, and an aurora of waving curtains.
 */
public final class ClientFirmament {
    private static final ResourceLocation STARS = Rangi.id("textures/entity/cosmic_sky_stars.png");
    /** Sky things are drawn on a sphere this far around the camera. */
    private static final float SKY = 100.0F;
    private static final int RIFT_OPEN_TICKS = 40, RIFT_CLOSE_TICKS = 24;
    private static final int BOLT_LIFE = 14;
    /** Meteors farther than this are drawn closer along the same line, scaled down to look the same size. */
    private static final double PROXY = 420.0;
    private static final int SMOKE_KEEP = 60;

    private ClientFirmament() {
    }

    // ------------------------------------------------------------------ state

    private static final class Rift {
        final Vec3 pos;
        final long seed;
        final float[] top = new float[41], bottom = new float[41];
        long openedAt;
        long closingAt = -1;
        /** The frame the beyond is fixed in, taken the first time this client sees the rift. */
        Vec3 d0, r0, s0, cam0;
        /** The way back out of the space: it shows the world's sky instead of the beyond. */
        final boolean back;

        Rift(Vec3 pos, long seed, long now, boolean back) {
            this.pos = pos;
            this.seed = seed;
            this.openedAt = now;
            this.back = back;
            RandomSource r = RandomSource.create(seed);
            // a jagged tear: each edge wanders on its own
            float t = 0, b = 0;
            for (int i = 0; i < top.length; i++) {
                t = t * 0.6F + (r.nextFloat() - 0.5F) * 0.7F;
                b = b * 0.6F + (r.nextFloat() - 0.5F) * 0.7F;
                top[i] = t;
                bottom[i] = b;
            }
        }
    }

    private record Segment(Vec3 a, Vec3 b, float width) { }

    private static final class Bolt {
        final List<Segment> segments;
        final Vec3 to;
        int age;

        Bolt(List<Segment> segments, Vec3 to) {
            this.segments = segments;
            this.to = to;
        }
    }

    private static final class Meteor {
        final Vec3 from, to;
        final int duration;
        final float size;
        final float spinX, spinY;
        /** Where the head has been: the smoke it leaves hanging in the sky. */
        final List<Vec3> smoke = new ArrayList<>();
        int age;

        Meteor(Vec3 from, Vec3 to, int duration, float size, long seed) {
            this.from = from;
            this.to = to;
            this.duration = Math.max(1, duration);
            this.size = size;
            RandomSource r = RandomSource.create(seed);
            this.spinX = 6 + r.nextFloat() * 10;
            this.spinY = 4 + r.nextFloat() * 8;
        }

        Vec3 at(float partial) {
            float t = Mth.clamp((age + partial) / duration, 0, 1);
            return from.lerp(to, t);
        }
    }

    private static final class Shock {
        final Vec3 pos;
        final float radius;
        final int life;
        final long seed;
        int age;

        Shock(Vec3 pos, float radius) {
            this.pos = pos;
            this.radius = radius;
            this.life = 30 + (int) (radius / 3);
            this.seed = (long) (pos.x * 31 + pos.z * 17);
        }
    }

    private static final Map<Long, Rift> RIFTS = new HashMap<>();
    private static final List<Bolt> BOLTS = new ArrayList<>();
    private static final List<Meteor> METEORS = new ArrayList<>();
    private static final List<Shock> SHOCKS = new ArrayList<>();
    private static boolean auroraOn;
    private static int palette;
    private static float aurora, auroraBefore;
    private static float flash, flashBefore;
    private static float shake;
    private static int shakeTicks;
    // the sun and moon racing: drawn from these, smoothly, until the sweep ends
    private static long sweepFrom, sweepTo, sweepStartMs, sweepMs;
    private static boolean sweeping;

    private static long now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    // ------------------------------------------------------------------ packets

    public static void accept(FirmamentPacket p) {
        Minecraft mc = Minecraft.getInstance();
        // the atlas comes with the login, and holds whether a world is loaded yet or not
        if (p.type() == FirmamentPacket.Type.ATLAS) {
            ClientBeyond.atlas(p.l1());
            return;
        }
        if (mc.level == null) return;
        switch (p.type()) {
            case RIFT_OPEN -> RIFTS.put(p.l1(), new Rift(p.a(), p.l2(), now(), p.i() == 1));
            case SEAMLESS -> ClientHyperspace.expectSeamless();
            case ATLAS -> ClientBeyond.atlas(p.l1());
            case RIFT_CLOSE -> {
                Rift r = RIFTS.get(p.l1());
                if (r != null && r.closingAt < 0) r.closingAt = now();
            }
            case BOLT -> bolt(p.a(), p.b(), p.l1());
            case METEOR -> METEORS.add(new Meteor(p.a(), p.b(), p.i(), p.f(), p.l1()));
            case IMPACT -> impact(p.a(), p.f());
            case TIME -> {
                sweepFrom = p.l1();
                sweepTo = p.l2();
                sweepStartMs = Util.getMillis();
                sweepMs = p.i() * 50L;
                sweeping = true;
            }
            case AURORA -> {
                auroraOn = p.l1() == 1;
                palette = p.i();
            }
        }
    }

    /** Crossing a rift: a flash of the light on the other side. */
    public static void crossing() {
        flash = Math.max(flash, 0.9F);
        shake = Math.max(shake, 1.5F);
        shakeTicks = 0;
    }

    /** A jolt of the view and a white flash, weaker the farther it happened. */
    private static void feel(Vec3 at, float strength, float reach) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        float near = (float) Mth.clamp(1.0 - mc.player.position().distanceTo(at) / reach, 0.0, 1.0);
        if (near <= 0) return;
        shake = Math.max(shake, strength * near);
        shakeTicks = 0;
        flash = Math.max(flash, 0.75F * near);
    }

    private static void bolt(Vec3 from, Vec3 to, long seed) {
        RandomSource r = RandomSource.create(seed);
        List<Segment> segments = new ArrayList<>();
        List<Vec3> main = jag(from, to, r, 8, 0.16);
        for (int i = 0; i + 1 < main.size(); i++) segments.add(new Segment(main.get(i), main.get(i + 1), 1.6F));
        int branches = 7 + r.nextInt(6);
        for (int k = 0; k < branches; k++) {
            int i = (int) (main.size() * (0.1 + r.nextDouble() * 0.6));
            Vec3 start = main.get(i);
            Vec3 down = main.get(main.size() - 1).subtract(start);
            Vec3 dir = down.normalize().add(r.nextGaussian() * 0.7, -0.1, r.nextGaussian() * 0.7).normalize();
            Vec3 end = start.add(dir.scale(down.length() * (0.15 + r.nextDouble() * 0.25)));
            List<Vec3> branch = jag(start, end, r, 5, 0.22);
            for (int j = 0; j + 1 < branch.size(); j++) segments.add(new Segment(branch.get(j), branch.get(j + 1), 0.7F));
        }
        BOLTS.add(new Bolt(segments, to));
        feel(to, 3.0F, 160);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null && mc.player.position().distanceTo(to) < 400) {
            mc.level.setSkyFlashTime(3); // the whole land lights up for a moment
            for (int i = 0; i < 30; i++) {
                mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK, to.x, to.y + 0.3, to.z,
                        r.nextGaussian() * 0.6, r.nextDouble() * 0.6, r.nextGaussian() * 0.6);
            }
        }
    }

    private static void restrike(Bolt b) {
        feel(b.to, 2.0F, 160);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.player != null && mc.player.position().distanceTo(b.to) < 400) mc.level.setSkyFlashTime(2);
    }

    /** A crooked line between two points: midpoints pushed aside, again and again. */
    private static List<Vec3> jag(Vec3 a, Vec3 b, RandomSource r, int depth, double rough) {
        List<Vec3> pts = new ArrayList<>(List.of(a, b));
        double spread = a.distanceTo(b) * rough;
        for (int d = 0; d < depth; d++) {
            List<Vec3> next = new ArrayList<>();
            for (int i = 0; i + 1 < pts.size(); i++) {
                Vec3 p = pts.get(i), q = pts.get(i + 1);
                next.add(p);
                next.add(p.add(q).scale(0.5).add(r.nextGaussian() * spread, r.nextGaussian() * spread * 0.4, r.nextGaussian() * spread));
            }
            next.add(pts.get(pts.size() - 1));
            pts = next;
            spread *= 0.5;
        }
        return pts;
    }

    private static void impact(Vec3 at, float radius) {
        SHOCKS.add(new Shock(at, radius));
        feel(at, Math.min(9.0F, 2.5F + radius * 0.04F), Math.max(200, radius * 8));
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        RandomSource r = mc.level.random;
        BlockState ground = mc.level.getBlockState(BlockPos.containing(at).below());
        if (ground.isAir()) ground = Blocks.DIRT.defaultBlockState();
        for (int i = 0; i < 160; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = r.nextDouble() * Math.min(radius, 80) * 0.7;
            double x = at.x + Math.cos(a) * d, z = at.z + Math.sin(a) * d;
            mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, at.y + 0.5, z,
                    Math.cos(a) * 0.08, 0.05 + r.nextDouble() * 0.12, Math.sin(a) * 0.08);
            mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground), x, at.y + 0.3, z,
                    Math.cos(a) * 0.6, 0.4 + r.nextDouble(), Math.sin(a) * 0.6);
        }
        for (int i = 0; i < 40; i++) {
            mc.level.addParticle(ParticleTypes.LAVA, at.x, at.y + 0.5, at.z, 0, 0, 0);
        }
    }

    // ------------------------------------------------------------------ tick

    /** Nothing of a world's sky kept: left, or gone to another (whose own the server tells on arrival). */
    public static void forget() {
        RIFTS.clear();
        BOLTS.clear();
        METEORS.clear();
        SHOCKS.clear();
        auroraOn = false;
        aurora = auroraBefore = 0;
        sweeping = false;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            forget();
            return;
        }
        long now = now();
        RIFTS.values().removeIf(r -> r.closingAt >= 0 && now - r.closingAt > RIFT_CLOSE_TICKS);
        for (Bolt b : BOLTS) {
            if (b.age == 3 || b.age == 7) restrike(b); // the next stroke is about to come down
        }
        BOLTS.removeIf(b -> ++b.age > BOLT_LIFE);
        SHOCKS.removeIf(s -> ++s.age > s.life);
        for (Iterator<Meteor> it = METEORS.iterator(); it.hasNext(); ) {
            Meteor m = it.next();
            if (++m.age >= m.duration) {
                it.remove();
                continue;
            }
            m.smoke.add(m.at(0));
            if (m.smoke.size() > SMOKE_KEEP) m.smoke.remove(0);
            trail(m);
        }
        auroraBefore = aurora;
        aurora = Mth.approach(aurora, auroraOn ? 1.0F : 0.0F, 0.02F);
        flashBefore = flash;
        flash *= 0.72F;
        if (flash < 0.01F) flash = 0;
        shakeTicks++;
        shake *= 0.86F;
        if (shake < 0.02F) shake = 0;
    }

    /** Fire, smoke and embers left behind a falling meteor. */
    private static void trail(Meteor m) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 p = m.at(0);
        Vec3 back = m.from.subtract(m.to).normalize();
        RandomSource r = mc.level.random;
        if (mc.player != null && mc.player.position().distanceTo(p) > 300) return; // too far for particles to matter
        for (int i = 0; i < 6; i++) {
            Vec3 q = p.add(back.scale(r.nextDouble() * m.size * 3)).add(r.nextGaussian() * m.size * 0.4, r.nextGaussian() * m.size * 0.4, r.nextGaussian() * m.size * 0.4);
            mc.level.addAlwaysVisibleParticle(ParticleTypes.FLAME, true, q.x, q.y, q.z, back.x * 0.1, back.y * 0.1, back.z * 0.1);
            mc.level.addAlwaysVisibleParticle(ParticleTypes.LARGE_SMOKE, true, q.x, q.y, q.z, back.x * 0.05, 0.02, back.z * 0.05);
        }
        if (m.age % 2 == 0) mc.level.addAlwaysVisibleParticle(ParticleTypes.LAVA, true, p.x, p.y, p.z, 0, 0, 0);
        if (m.age == m.duration / 2 && mc.player != null && mc.player.position().distanceTo(m.to) < 220 + m.size * 4) {
            mc.level.playLocalSound(p.x, p.y, p.z, SoundEvents.FIRECHARGE_USE, SoundSource.WEATHER, 6.0F, 0.4F, false);
        }
    }

    // ------------------------------------------------------------------ time

    /** The day time the client draws with: smooth while a sweep runs, the world's otherwise. */
    public static long adjustDayTime(long raw) {
        if (!sweeping) return raw;
        float f = sweepMs <= 0 ? 1 : (Util.getMillis() - sweepStartMs) / (float) sweepMs;
        if (f >= 1.0F) {
            sweeping = false;
            return raw;
        }
        return sweepFrom + (long) ((sweepTo - sweepFrom) * Firmament.ease(Math.max(0, f)));
    }

    // ------------------------------------------------------------------ view

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shake <= 0) return;
        float t = (shakeTicks + (float) event.getPartialTick()) * 2.7F;
        event.setYaw(event.getYaw() + Mth.sin(t * 1.9F) * shake);
        event.setPitch(event.getPitch() + Mth.sin(t * 2.6F + 1.0F) * shake * 0.8F);
        event.setRoll(event.getRoll() + Mth.sin(t * 1.4F + 2.0F) * shake * 0.6F);
    }

    public static void renderFlash(GuiGraphics g, int width, int height, float partial) {
        float f = Mth.lerp(partial, flashBefore, flash);
        if (f <= 0.01F) return;
        g.fill(0, 0, width, height, ((int) (Mth.clamp(f, 0, 1) * 200) << 24) | 0xE8F0FF);
    }

    // ------------------------------------------------------------------ sky

    /** Drawn right after the vanilla sky: things beyond everything else. */
    public static void renderSky(PoseStack pose, Camera camera, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float a = Mth.lerp(partial, auroraBefore, aurora);
        if (RIFTS.isEmpty() && a <= 0.001F) return;
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        float time = now() + partial;
        if (a > 0.001F) renderAurora(pose.last().pose(), time, a * (0.4F + 0.6F * night(partial)));
        for (Rift rift : RIFTS.values()) renderRift(pose, camera, rift, time);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    /** 0 at noon, 1 deep in the night. */
    private static float night(float partial) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : Mth.clamp(mc.level.getStarBrightness(partial) * 2.0F, 0, 1);
    }

    /** With an aurora up, the night sky deepens around it so it stands out. */
    public static Vec3 tintSky(Vec3 color, float partial) {
        float a = Mth.lerp(partial, auroraBefore, aurora) * night(partial);
        return a <= 0.001F ? color : color.lerp(new Vec3(0.01, 0.015, 0.05), a * 0.6);
    }

    private static void additive() {
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
    }

    private static void normal() {
        RenderSystem.defaultBlendFunc();
    }

    /** How far open a rift is: 0 shut, 1 wide open. */
    private static float openness(Rift r, float time) {
        float o = Mth.clamp((time - r.openedAt) / RIFT_OPEN_TICKS, 0, 1);
        o = 1 - (1 - o) * (1 - o) * (1 - o);
        if (r.closingAt >= 0) o *= 1 - Mth.clamp((time - r.closingAt) / RIFT_CLOSE_TICKS, 0, 1);
        return o;
    }

    /** The tear's size in the world: a wound across the sky, high over where it was opened. */
    private static final float RIFT_HALF_LENGTH = (float) io.github.miguellopesdel.rangi.firmament.Hyperspace.HALF_LENGTH,
            RIFT_HALF_WIDTH = (float) io.github.miguellopesdel.rangi.firmament.Hyperspace.HALF_WIDTH;
    /** The tear's trimmings were tuned on a tear this long; they grow with it. */
    private static final float TRIM_UNIT = RIFT_HALF_LENGTH / 320.0F;
    /**
     * Rift geometry farther than this is brought in along the same line of sight. A perspective
     * view depends only on directions, so the tear looks exactly the same, yet never reaches past
     * the far edge of what is drawn (its ends lie thousands of blocks off).
     */
    private static float reach = 400.0F;

    private static Vec3 near(Vec3 v) {
        double d = v.length();
        return d > reach ? v.scale(reach / d) : v;
    }

    private static void renderRift(PoseStack pose, Camera camera, Rift rift, float time) {
        float o = openness(rift, time);
        if (o <= 0.002F) return;
        Vec3 cam = camera.getPosition();
        // fixed in the world: a level tear at the rift's height, along a heading of its own; it does
        // not turn to face anyone, it grows as you come under it and flattens toward the horizon
        float heading = (rift.seed & 0xFFFF) / 65535F * Mth.TWO_PI;
        Vec3 r1 = new Vec3(Mth.cos(heading), 0, Mth.sin(heading)), s1 = new Vec3(-Mth.sin(heading), 0, Mth.cos(heading));
        Vec3 up = new Vec3(0, 1, 0);
        if (rift.d0 == null) {
            rift.d0 = rift.pos.subtract(cam).normalize();
            Vec3 across = rift.d0.cross(up);
            rift.r0 = across.lengthSqr() < 1.0E-4 ? r1 : across.normalize();
            rift.s0 = rift.r0.cross(rift.d0).normalize();
            rift.cam0 = cam;
        }
        Vec3 c = rift.pos.subtract(cam);
        reach = Math.max(64.0F, Minecraft.getInstance().gameRenderer.getDepthFar() * 0.45F);
        float halfLength = RIFT_HALF_LENGTH * Math.min(1.0F, 0.2F + o * 1.2F);
        float halfWidth = RIFT_HALF_WIDTH * o;
        int n = rift.top.length;
        Vec3[] top = new Vec3[n], bottom = new Vec3[n];
        for (int i = 0; i < n; i++) {
            float u = i / (float) (n - 1) * 2 - 1;
            float w = halfWidth * (float) Math.pow(Math.max(0, 1 - u * u), 0.7);
            float crackle = 0.04F * Mth.sin(time * 0.7F + i * 1.3F);
            Vec3 base = c.add(r1.scale(u * halfLength));
            top[i] = base.add(s1.scale(w * (1 + 0.35F * rift.top[i] + crackle)));
            bottom[i] = base.add(s1.scale(-w * (1 + 0.35F * rift.bottom[i] - crackle)));
        }
        Matrix4f m = pose.last().pose();
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (!main.isStencilEnabled()) main.enableStencil();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        if (main.isStencilEnabled()) {
            // the tear is a window: its shape goes into the stencil, and the space behind it is
            // drawn whole around the camera, showing only through that shape
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            RenderSystem.stencilMask(0xFF);
            RenderSystem.clearStencil(0);
            RenderSystem.clear(GL11.GL_STENCIL_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
            RenderSystem.colorMask(false, false, false, false);
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i + 1 < n; i++) quadColor(bb, m, top[i], top[i + 1], bottom[i + 1], bottom[i], 1, 1, 1, 1);
            BufferUploader.drawWithShader(bb.end());
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            RenderSystem.stencilMask(0x00);
            if (rift.back) worldSky(m, rift, o);
            else BeyondRenderer.render(m, new BeyondRenderer.Frame(rift.d0, rift.r0, rift.s0, cam.subtract(rift.cam0), rift.seed), time, o);
            RenderSystem.stencilMask(0xFF);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
        } else {
            // no stencil available: a plain dark tear
            normal();
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i + 1 < n; i++) quadColor(bb, m, top[i], top[i + 1], bottom[i + 1], bottom[i], 0.02F, 0, 0.06F, o);
            BufferUploader.drawWithShader(bb.end());
        }
        renderTear(m, rift, top, bottom, up, r1, s1, time, o);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableDepthTest();
        normal();
    }

    /** Through the way back: the world's daylight sky, its sun burning in it. */
    private static void worldSky(Matrix4f m, Rift rift, float o) {
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        normal();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float r = 95;
        float[][][] faces = {
                {{-r, -r, -r}, {r, -r, -r}, {r, r, -r}, {-r, r, -r}}, {{r, -r, r}, {-r, -r, r}, {-r, r, r}, {r, r, r}},
                {{-r, -r, r}, {-r, -r, -r}, {-r, r, -r}, {-r, r, r}}, {{r, -r, -r}, {r, -r, r}, {r, r, r}, {r, r, -r}},
                {{-r, r, -r}, {r, r, -r}, {r, r, r}, {-r, r, r}}, {{-r, -r, r}, {r, -r, r}, {r, -r, -r}, {-r, -r, -r}}};
        for (float[][] f : faces) {
            for (float[] v : f) {
                // paler toward the horizon, deeper blue straight down the hole
                float k = Mth.clamp(-v[1] / r * 0.5F + 0.5F, 0, 1);
                bb.vertex(m, v[0], v[1], v[2]).color(Mth.lerp(k, 0.70F, 0.36F), Mth.lerp(k, 0.82F, 0.58F), Mth.lerp(k, 0.97F, 0.95F), 1).endVertex();
            }
        }
        BufferUploader.drawWithShader(bb.end());
        additive();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Vec3 sun = rift.d0 == null ? new Vec3(0, -1, 0) : rift.d0;
        Vec3 c = sun.add(rift.r0 == null ? Vec3.ZERO : rift.r0.scale(0.3)).normalize().scale(80);
        Vec3 ax = c.normalize().cross(new Vec3(0, 1, 0));
        ax = ax.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : ax.normalize();
        Vec3 ay = ax.cross(c.normalize()).normalize();
        for (int ring = 0; ring < 2; ring++) {
            float rad = ring == 0 ? 6 : 22, a = ring == 0 ? 1.0F : 0.35F;
            for (int i = 0; i < 24; i++) {
                float a0 = i * Mth.TWO_PI / 24, a1 = (i + 1) * Mth.TWO_PI / 24;
                Vec3 p0 = c.add(ax.scale(Mth.cos(a0) * rad)).add(ay.scale(Mth.sin(a0) * rad));
                Vec3 p1 = c.add(ax.scale(Mth.cos(a1) * rad)).add(ay.scale(Mth.sin(a1) * rad));
                bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(1, 0.97F, 0.85F, a * o).endVertex();
                bb.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(1, 0.9F, 0.7F, 0).endVertex();
                bb.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(1, 0.9F, 0.7F, 0).endVertex();
                bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(1, 0.97F, 0.85F, a * o).endVertex();
            }
        }
        BufferUploader.drawWithShader(bb.end());
        normal();
    }

    /** The tear itself, drawn over the sky: burning edges, a glow spilling onto the sky, cracks running on past its ends, sparks. */
    private static void renderTear(Matrix4f m, Rift rift, Vec3[] top, Vec3[] bottom, Vec3 d, Vec3 r1, Vec3 s1, float time, float o) {
        int n = top.length;
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float glow = (16.0F + 3.0F * Mth.sin(time * 0.5F)) * TRIM_UNIT;
        for (int i = 0; i + 1 < n; i++) {
            // light spilling out onto the sky around the wound
            halo(bb, m, top[i], top[i + 1], s1.scale(80 * TRIM_UNIT), 0.5F, 0.35F, 1.0F, 0.22F * o);
            halo(bb, m, bottom[i], bottom[i + 1], s1.scale(-80 * TRIM_UNIT), 0.5F, 0.35F, 1.0F, 0.22F * o);
            edge(bb, m, top[i], top[i + 1], s1.scale(glow), o);
            edge(bb, m, bottom[i], bottom[i + 1], s1.scale(-glow), o);
        }
        // cracks running on past both ends, as if the sky were still splitting
        for (int end = 0; end < 2; end++) {
            Vec3 start = end == 0 ? top[0] : top[n - 1];
            Vec3 out = r1.scale(end == 0 ? -1 : 1);
            RandomSource cr = RandomSource.create(rift.seed + end * 31L + (long) (time / 4));
            RandomSource fixed = RandomSource.create(rift.seed + end * 97L);
            for (int branch = 0; branch < 3; branch++) {
                Vec3 p = start;
                Vec3 dir = out.add(s1.scale((fixed.nextFloat() - 0.5F) * (branch == 0 ? 0.3F : 1.2F))).normalize();
                float len = (branch == 0 ? 170 : 80) * o * TRIM_UNIT;
                for (int k = 0; k < 8; k++) {
                    Vec3 q = p.add(dir.scale(len / 8)).add(s1.scale((fixed.nextFloat() - 0.5F) * 10 * TRIM_UNIT));
                    Vec3 w = d.cross(q.subtract(p)).normalize();
                    float a = o * (1 - k / 8F) * (0.75F + 0.25F * cr.nextFloat());
                    quadColor(bb, m, p.subtract(w.scale(5F * TRIM_UNIT)), p.add(w.scale(5F * TRIM_UNIT)), q.add(w.scale(5F * TRIM_UNIT)), q.subtract(w.scale(5F * TRIM_UNIT)), 0.4F, 0.45F, 1.0F, 0.3F * a);
                    quadColor(bb, m, p.subtract(w.scale(1.2F * TRIM_UNIT)), p.add(w.scale(1.2F * TRIM_UNIT)), q.add(w.scale(1.2F * TRIM_UNIT)), q.subtract(w.scale(1.2F * TRIM_UNIT)), 0.9F, 0.95F, 1.0F, 0.9F * a);
                    p = q;
                }
            }
        }
        // sparks leaping off the edges
        RandomSource sparks = RandomSource.create(rift.seed + (long) (time / 3));
        for (int k = 0; k < 22; k++) {
            int i = 1 + sparks.nextInt(n - 2);
            boolean upper = sparks.nextBoolean();
            Vec3 p = upper ? top[i] : bottom[i];
            Vec3 out = s1.scale(upper ? 1 : -1).add(r1.scale(sparks.nextGaussian() * 0.6)).normalize();
            float len = (15 + sparks.nextFloat() * 45) * TRIM_UNIT;
            for (int j = 0; j < 4; j++) {
                Vec3 q = p.add(out.scale(len / 4)).add(r1.scale(sparks.nextGaussian() * 4 * TRIM_UNIT)).add(s1.scale(sparks.nextGaussian() * 4 * TRIM_UNIT));
                Vec3 wv = d.cross(q.subtract(p)).normalize().scale(1.2 * TRIM_UNIT);
                quadColor(bb, m, p.subtract(wv), p.add(wv), q.add(wv), q.subtract(wv), 0.75F, 0.9F, 1.0F, 0.8F * o * (1 - j / 4F));
                p = q;
            }
        }
        BufferUploader.drawWithShader(bb.end());
        normal();
    }

    private static void halo(BufferBuilder bb, Matrix4f m, Vec3 a0, Vec3 b0, Vec3 out, float r, float g, float bl, float al) {
        Vec3 ao = near(a0.add(out)), bo = near(b0.add(out)), a = near(a0), b = near(b0);
        bb.vertex(m, (float) a.x, (float) a.y, (float) a.z).color(r, g, bl, al).endVertex();
        bb.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(r, g, bl, al).endVertex();
        bb.vertex(m, (float) bo.x, (float) bo.y, (float) bo.z).color(r, g, bl, 0).endVertex();
        bb.vertex(m, (float) ao.x, (float) ao.y, (float) ao.z).color(r, g, bl, 0).endVertex();
    }

    private static void edge(BufferBuilder bb, Matrix4f m, Vec3 a0, Vec3 b0, Vec3 out, float o) {
        Vec3 ao = near(a0.add(out)), bo = near(b0.add(out)), a = near(a0), b = near(b0);
        bb.vertex(m, (float) a.x, (float) a.y, (float) a.z).color(0.85F, 0.95F, 1.0F, 0.95F * o).endVertex();
        bb.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(0.85F, 0.95F, 1.0F, 0.95F * o).endVertex();
        bb.vertex(m, (float) bo.x, (float) bo.y, (float) bo.z).color(0.35F, 0.55F, 1.0F, 0.0F).endVertex();
        bb.vertex(m, (float) ao.x, (float) ao.y, (float) ao.z).color(0.35F, 0.55F, 1.0F, 0.0F).endVertex();
    }

    private static void quadColor(BufferBuilder bb, Matrix4f m, Vec3 a, Vec3 b, Vec3 c, Vec3 d, float r, float g, float bl, float al) {
        for (Vec3 p0 : new Vec3[]{a, b, c, d}) {
            Vec3 p = near(p0);
            bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, bl, al).endVertex();
        }
    }

    /** Aurora colours per palette: the curtain's foot and its fading top. */
    private static final float[][][] PALETTES = {
            {{0.25F, 1.0F, 0.55F}, {0.65F, 0.25F, 0.95F}},
            {{1.0F, 0.30F, 0.35F}, {1.0F, 0.80F, 0.30F}},
            {{0.30F, 0.85F, 1.0F}, {0.25F, 0.30F, 1.0F}},
            {{1.0F, 0.45F, 0.85F}, {0.35F, 1.0F, 0.80F}},
    };

    /** Curtains of light hanging across the sky, waving and folding, rays running through them. */
    private static void renderAurora(Matrix4f m, float time, float level) {
        float[][] colors = PALETTES[Math.floorMod(palette, PALETTES.length)];
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int curtains = 6, seg = 180;
        for (int c = 0; c < curtains; c++) {
            float start = c * 1.05F + 0.2F, span = 3.2F;
            float baseEl = 0.10F + (c % 3) * 0.06F, height = 0.62F - (c % 3) * 0.08F;
            for (int i = 0; i < seg; i++) {
                float[] p0 = curtain(c, start + span * i / seg, baseEl, height, time);
                float[] p1 = curtain(c, start + span * (i + 1) / seg, baseEl, height, time);
                float fade0 = edgeFade(i / (float) seg), fade1 = edgeFade((i + 1) / (float) seg);
                float ray0 = ray(i, c, time), ray1 = ray(i + 1, c, time);
                float a0 = level * fade0 * ray0, a1 = level * fade1 * ray1;
                // the tall curtain, fading upward into the second colour
                bb.vertex(m, p0[0], p0[1], p0[2]).color(colors[0][0], colors[0][1], colors[0][2], a0 * 0.85F).endVertex();
                bb.vertex(m, p1[0], p1[1], p1[2]).color(colors[0][0], colors[0][1], colors[0][2], a1 * 0.85F).endVertex();
                bb.vertex(m, p1[3], p1[4], p1[5]).color(colors[1][0], colors[1][1], colors[1][2], 0).endVertex();
                bb.vertex(m, p0[3], p0[4], p0[5]).color(colors[1][0], colors[1][1], colors[1][2], 0).endVertex();
                // and the bright hem at its foot
                bb.vertex(m, p0[0], p0[1], p0[2]).color(lift(colors[0][0]), lift(colors[0][1]), lift(colors[0][2]), a0).endVertex();
                bb.vertex(m, p1[0], p1[1], p1[2]).color(lift(colors[0][0]), lift(colors[0][1]), lift(colors[0][2]), a1).endVertex();
                bb.vertex(m, p1[6], p1[7], p1[8]).color(colors[0][0], colors[0][1], colors[0][2], 0).endVertex();
                bb.vertex(m, p0[6], p0[7], p0[8]).color(colors[0][0], colors[0][1], colors[0][2], 0).endVertex();
            }
        }
        BufferUploader.drawWithShader(bb.end());
        normal();
    }

    private static float lift(float c) {
        return Math.min(1.0F, c * 0.75F + 0.3F);
    }

    /** Bright rays running down the curtain, sharp and shifting. */
    private static float ray(int i, int c, float time) {
        float w = 0.5F + 0.5F * Mth.sin(i * 0.9F + time * 0.18F + c * 1.7F);
        float v = 0.5F + 0.5F * Mth.sin(i * 0.31F - time * 0.07F + c);
        return 0.3F + 0.7F * (w * w * w) * (0.6F + 0.4F * v);
    }

    /** Foot, top and hem top of a curtain at one azimuth (radians), as points on the sky sphere. */
    private static float[] curtain(int c, float az, float baseEl, float height, float time) {
        float fold = az + 0.12F * Mth.sin(az * 6 + time * 0.03F + c) + 0.04F * Mth.sin(az * 17 - time * 0.05F);
        float el = baseEl + 0.06F * Mth.sin(az * 3 + time * 0.02F + c * 2);
        float h = height * (0.55F + 0.45F * Mth.sin(az * 4 + time * 0.025F + c));
        float hem = el + 0.07F;
        return new float[]{
                SKY * Mth.cos(el) * Mth.cos(fold), SKY * Mth.sin(el), SKY * Mth.cos(el) * Mth.sin(fold),
                SKY * Mth.cos(el + h) * Mth.cos(fold), SKY * Mth.sin(el + h), SKY * Mth.cos(el + h) * Mth.sin(fold),
                SKY * Mth.cos(hem) * Mth.cos(fold), SKY * Mth.sin(hem), SKY * Mth.cos(hem) * Mth.sin(fold)};
    }

    private static float edgeFade(float f) {
        return Mth.clamp(Math.min(f, 1 - f) * 6, 0, 1);
    }

    // ------------------------------------------------------------------ world

    /** Bolts, meteors and shockwaves, drawn in the world after particles. */
    public static void renderWorld(PoseStack pose, Camera camera, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || (BOLTS.isEmpty() && METEORS.isEmpty() && SHOCKS.isEmpty())) return;
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Matrix4f m = pose.last().pose();
        // smoke and dust first, so the fire and lightning drawn after shine through them
        VertexConsumer smoke = buffers.getBuffer(FirmamentRenderTypes.SMOKE);
        for (Meteor me : METEORS) renderMeteorSmoke(smoke, m, cam, me, partial);
        for (Shock s : SHOCKS) renderDust(smoke, m, cam, s, partial);
        buffers.endBatch(FirmamentRenderTypes.SMOKE);
        for (Meteor me : METEORS) renderMeteorRock(pose, buffers, cam, me, partial);
        buffers.endBatch();
        VertexConsumer glow = buffers.getBuffer(FirmamentRenderTypes.GLOW);
        for (Bolt b : BOLTS) renderBolt(glow, m, cam, b, partial);
        for (Shock s : SHOCKS) renderShock(glow, m, cam, s, partial);
        for (Meteor me : METEORS) renderMeteorGlow(glow, m, cam, me, partial);
        buffers.endBatch(FirmamentRenderTypes.GLOW);
    }

    /** How much a far meteor is brought in (and shrunk alike) to be drawn inside the view distance: 1 when near. */
    private static float proxy(Meteor me, Vec3 cam, float partial) {
        double d = me.at(partial).distanceTo(cam);
        return d > PROXY ? (float) (PROXY / d) : 1.0F;
    }

    private static Vec3 bring(Vec3 p, Vec3 cam, float k) {
        return k >= 1.0F ? p : cam.add(p.subtract(cam).scale(k));
    }

    /** A bolt strikes three times in a row, each stroke a bright flash that dims before the next. */
    private static float strokes(float t) {
        float s = 0;
        for (int k = 0; k < 3; k++) {
            float dt = t - k * 4;
            if (dt >= 0 && dt < 4) s = Math.max(s, 1 - dt / 4 * 0.75F);
        }
        return s;
    }

    private static void renderBolt(VertexConsumer vc, Matrix4f m, Vec3 cam, Bolt b, float partial) {
        float t = b.age + partial;
        float alpha = strokes(t) * (1 - Mth.clamp(t / BOLT_LIFE, 0, 1) * 0.4F);
        if (alpha <= 0.02F) return;
        for (Segment s : b.segments) {
            ribbon(vc, m, cam, s.a(), s.b(), s.width() * 5.0F, 0.35F, 0.5F, 1.0F, 0.30F * alpha);
            ribbon(vc, m, cam, s.a(), s.b(), s.width() * 2.0F, 0.65F, 0.78F, 1.0F, 0.55F * alpha);
            ribbon(vc, m, cam, s.a(), s.b(), s.width(), 1.0F, 1.0F, 1.0F, alpha);
        }
        disc(vc, m, cam, b.to.add(0, 0.8, 0), 8.0F * alpha, 0.75F, 0.85F, 1.0F, 0.7F * alpha);
    }

    private static void renderShock(VertexConsumer vc, Matrix4f m, Vec3 cam, Shock s, float partial) {
        float t = (s.age + partial) / s.life;
        float reach = s.radius * 2.2F;
        float r = reach * (1 - (1 - t) * (1 - t) * (1 - t));
        float fade = 1 - t;
        float thick = 2.0F + reach * 0.06F;
        int seg = 96;
        double y = s.pos.y + 0.3 - cam.y;
        double x = s.pos.x - cam.x, z = s.pos.z - cam.z;
        float wall = (6.0F + s.radius * 0.25F) * fade;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            float ri = Math.max(0, r - thick);
            float ix0 = ri * Mth.cos(a0), iz0 = ri * Mth.sin(a0), ix1 = ri * Mth.cos(a1), iz1 = ri * Mth.sin(a1);
            float ox0 = r * Mth.cos(a0), oz0 = r * Mth.sin(a0), ox1 = r * Mth.cos(a1), oz1 = r * Mth.sin(a1);
            // the ring racing over the ground
            put(vc, m, x + ix0, y, z + iz0, 1.0F, 0.6F, 0.2F, 0);
            put(vc, m, x + ix1, y, z + iz1, 1.0F, 0.6F, 0.2F, 0);
            put(vc, m, x + ox1, y, z + oz1, 1.0F, 0.95F, 0.8F, 0.95F * fade);
            put(vc, m, x + ox0, y, z + oz0, 1.0F, 0.95F, 0.8F, 0.95F * fade);
            // and the wall of air it drives up
            put(vc, m, x + ox0, y, z + oz0, 1.0F, 0.85F, 0.6F, 0.55F * fade);
            put(vc, m, x + ox1, y, z + oz1, 1.0F, 0.85F, 0.6F, 0.55F * fade);
            put(vc, m, x + ox1, y + wall, z + oz1, 1.0F, 0.5F, 0.2F, 0);
            put(vc, m, x + ox0, y + wall, z + oz0, 1.0F, 0.5F, 0.2F, 0);
        }
        fireball(vc, m, cam, s, t);
    }

    /** A dome of fire swelling over the impact, then dying down. */
    private static void fireball(VertexConsumer vc, Matrix4f m, Vec3 cam, Shock s, float t) {
        float grow = Math.min(1, t * 5);
        float heat = (1 - t) * (1 - t);
        if (heat <= 0.01F) return;
        float rad = s.radius * 0.95F * grow;
        Vec3 c = s.pos.subtract(cam);
        int lat = 10, lon = 36;
        for (int i = 0; i < lat; i++) {
            float p0 = i * Mth.HALF_PI / lat, p1 = (i + 1) * Mth.HALF_PI / lat;
            float k0 = 1 - i / (float) lat, k1 = 1 - (i + 1) / (float) lat;
            for (int j = 0; j < lon; j++) {
                float q0 = j * Mth.TWO_PI / lon, q1 = (j + 1) * Mth.TWO_PI / lon;
                float[] col0 = fire(1 - k0 * 0.2F), col1 = fire(1 - k1 * 0.2F);
                float al0 = heat * (0.25F + 0.5F * k0), al1 = heat * (0.25F + 0.5F * k1);
                put(vc, m, c.x + rad * Mth.cos(p0) * Mth.cos(q0), c.y + rad * Mth.sin(p0), c.z + rad * Mth.cos(p0) * Mth.sin(q0), col0[0], col0[1], col0[2], al0);
                put(vc, m, c.x + rad * Mth.cos(p0) * Mth.cos(q1), c.y + rad * Mth.sin(p0), c.z + rad * Mth.cos(p0) * Mth.sin(q1), col0[0], col0[1], col0[2], al0);
                put(vc, m, c.x + rad * Mth.cos(p1) * Mth.cos(q1), c.y + rad * Mth.sin(p1), c.z + rad * Mth.cos(p1) * Mth.sin(q1), col1[0], col1[1], col1[2], al1);
                put(vc, m, c.x + rad * Mth.cos(p1) * Mth.cos(q0), c.y + rad * Mth.sin(p1), c.z + rad * Mth.cos(p1) * Mth.sin(q0), col1[0], col1[1], col1[2], al1);
            }
        }
        disc(vc, m, cam, s.pos.add(0, rad * 0.4, 0), rad * 1.6F, 1.0F, 0.8F, 0.45F, 0.6F * heat);
    }

    /** Dust thrown up around the crater, rolling outward and climbing. */
    private static void renderDust(VertexConsumer vc, Matrix4f m, Vec3 cam, Shock s, float partial) {
        float t = (s.age + partial) / s.life;
        float alpha = 0.6F * (1 - t) * Math.min(1, t * 6);
        if (alpha <= 0.01F) return;
        RandomSource r = RandomSource.create(s.seed);
        int puffs = 56;
        for (int i = 0; i < puffs; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            double d = s.radius * (0.3 + r.nextDouble() * 0.9) + t * s.radius * 0.9;
            double rise = t * (10 + s.radius * 0.7) * (0.5 + r.nextDouble());
            float size = (4 + s.radius * 0.18F) * (0.5F + t * 1.3F) * (0.7F + r.nextFloat() * 0.6F);
            float shade = 0.28F + r.nextFloat() * 0.12F;
            Vec3 p = s.pos.add(Math.cos(a) * d, rise + size * 0.3, Math.sin(a) * d);
            disc(vc, m, cam, p, size, shade * 1.1F, shade, shade * 0.9F, alpha);
        }
    }

    /** The smoke a meteor leaves hanging across the sky: dark, widening, thinning out. */
    private static void renderMeteorSmoke(VertexConsumer vc, Matrix4f m, Vec3 cam, Meteor me, float partial) {
        int n = me.smoke.size();
        if (n < 2) return;
        float k = proxy(me, cam, partial);
        float[] dark = {0.16F, 0.14F, 0.13F};
        for (int i = 0; i + 1 < n; i++) {
            float f0 = i / (float) n, f1 = (i + 1) / (float) n; // 0 = oldest
            float w0 = me.size * k * (1.0F + 3.5F * (1 - f0)), w1 = me.size * k * (1.0F + 3.5F * (1 - f1));
            ribbonTapered(vc, m, cam, bring(me.smoke.get(i), cam, k), bring(me.smoke.get(i + 1), cam, k),
                    w0, w1, dark, dark, 0.5F * f0, 0.5F * f1);
        }
    }

    private static void renderMeteorGlow(VertexConsumer vc, Matrix4f m, Vec3 cam, Meteor me, float partial) {
        float k = proxy(me, cam, partial);
        float size = me.size * k;
        Vec3 head = bring(me.at(partial), cam, k);
        Vec3 back = me.from.subtract(me.to).normalize();
        // the burning tail: wide and white at the head, red and gone at the end
        int parts = 12;
        float length = size * 14;
        for (int i = 0; i < parts; i++) {
            float f0 = i / (float) parts, f1 = (i + 1) / (float) parts;
            Vec3 p0 = head.add(back.scale(length * f0)), p1 = head.add(back.scale(length * f1));
            float w0 = size * 1.6F * (1 - f0 * 0.8F), w1 = size * 1.6F * (1 - f1 * 0.8F);
            ribbonTapered(vc, m, cam, p0, p1, w0, w1, fire(f0), fire(f1), 0.9F * (1 - f0), 0.9F * (1 - f1));
        }
        disc(vc, m, cam, head, size * 3.2F, 1.0F, 0.5F, 0.12F, 0.55F);
        disc(vc, m, cam, head, size * 1.6F, 1.0F, 0.95F, 0.75F, 0.9F);
    }

    private static float[] fire(float f) {
        return new float[]{1.0F, Mth.lerp(f, 0.95F, 0.25F), Mth.lerp(f, 0.7F, 0.05F)};
    }

    /** Lumps of rock around a molten core, tumbling: a boulder rather than a cube. */
    private static final float[][] LUMPS = {
            {0, 0, 0, 1.0F, 1}, {0.38F, 0.12F, -0.2F, 0.72F, 0}, {-0.32F, 0.26F, 0.14F, 0.66F, 0},
            {0.12F, -0.32F, 0.3F, 0.62F, 1}, {-0.16F, -0.22F, -0.36F, 0.58F, 0}, {0.05F, 0.4F, 0.28F, 0.5F, 0}};

    private static void renderMeteorRock(PoseStack pose, MultiBufferSource buffers, Vec3 cam, Meteor me, float partial) {
        float k = proxy(me, cam, partial);
        float size = me.size * k;
        Vec3 head = bring(me.at(partial), cam, k);
        float t = me.age + partial;
        var blocks = Minecraft.getInstance().getBlockRenderer();
        pose.pushPose();
        pose.translate(head.x - cam.x, head.y - cam.y, head.z - cam.z);
        pose.mulPose(Axis.XP.rotationDegrees(t * me.spinX));
        pose.mulPose(Axis.YP.rotationDegrees(t * me.spinY));
        for (float[] lump : LUMPS) {
            pose.pushPose();
            pose.translate(lump[0] * size, lump[1] * size, lump[2] * size);
            float sc = size * lump[3];
            pose.scale(sc, sc, sc);
            pose.mulPose(Axis.ZP.rotationDegrees(lump[0] * 90));
            pose.translate(-0.5, -0.5, -0.5);
            BlockState state = lump[4] == 1 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
            blocks.renderSingleBlock(state, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }
        pose.popPose();
    }

    // ------------------------------------------------------------------ geometry helpers

    private static void put(VertexConsumer vc, Matrix4f m, double x, double y, double z, float r, float g, float b, float a) {
        vc.vertex(m, (float) x, (float) y, (float) z).color(r, g, b, a).endVertex();
    }

    /** A band between two points that always faces the camera. */
    private static void ribbon(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, float width, float r, float g, float bl, float al) {
        float[] c = {r, g, bl};
        ribbonTapered(vc, m, cam, a, b, width, width, c, c, al, al);
    }

    private static void ribbonTapered(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, float wa, float wb,
                                      float[] ca, float[] cb, float aa, float ab) {
        Vec3 dir = b.subtract(a);
        Vec3 view = a.add(b).scale(0.5).subtract(cam);
        Vec3 side = dir.cross(view);
        if (side.lengthSqr() < 1.0E-8) return;
        side = side.normalize();
        Vec3 ra = a.subtract(cam), rb = b.subtract(cam);
        Vec3 sa = side.scale(wa * 0.5), sb = side.scale(wb * 0.5);
        put(vc, m, ra.x - sa.x, ra.y - sa.y, ra.z - sa.z, ca[0], ca[1], ca[2], aa);
        put(vc, m, ra.x + sa.x, ra.y + sa.y, ra.z + sa.z, ca[0], ca[1], ca[2], aa);
        put(vc, m, rb.x + sb.x, rb.y + sb.y, rb.z + sb.z, cb[0], cb[1], cb[2], ab);
        put(vc, m, rb.x - sb.x, rb.y - sb.y, rb.z - sb.z, cb[0], cb[1], cb[2], ab);
    }

    /** A soft round glow facing the camera: bright in the middle, gone at the rim. */
    private static void disc(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 centre, float radius, float r, float g, float b, float a) {
        if (radius <= 0 || a <= 0) return;
        Vec3 rel = centre.subtract(cam);
        Vec3 view = rel.normalize();
        Vec3 up = Math.abs(view.y) > 0.98 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vector3f right = new Vector3f((float) view.cross(up).normalize().x, (float) view.cross(up).normalize().y, (float) view.cross(up).normalize().z);
        Vec3 rr = new Vec3(right.x(), right.y(), right.z());
        Vec3 uu = rr.cross(view).normalize();
        int seg = 24;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 p0 = rel.add(rr.scale(Mth.cos(a0) * radius)).add(uu.scale(Mth.sin(a0) * radius));
            Vec3 p1 = rel.add(rr.scale(Mth.cos(a1) * radius)).add(uu.scale(Mth.sin(a1) * radius));
            put(vc, m, rel.x, rel.y, rel.z, r, g, b, a);
            put(vc, m, p0.x, p0.y, p0.z, r, g, b, 0);
            put(vc, m, p1.x, p1.y, p1.z, r, g, b, 0);
            put(vc, m, rel.x, rel.y, rel.z, r, g, b, a);
        }
    }
}
