package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.impact.ImpactPhysics;
import io.github.miguellopesdel.rangi.network.ImpactPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * A great impact as one sees, feels and hears it from where one is: a flash, if near enough; the ground shaking
 * first (the shaking comes through the ground far faster than the air); the boom when the blast reaches one,
 * later the farther one is; and the blast front itself, a wall of dust going out along the ground, seen as it
 * passes near.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientBlasts {
    /** How near the passing blast front is drawn (blocks); how many puffs along it a tick, at most. */
    private static final double SEEN = 160;
    private static final int PUFFS = 48;

    private static final class Impact {
        final Vec3 at;
        final double energy, reach, dusty, dustTime, crater, high;
        final int forms;
        final long tick;
        boolean quaked, boomed, burst;

        Impact(ImpactPacket p) {
            at = p.at();
            energy = p.energy();
            tick = p.tick();
            reach = ImpactPhysics.reach(energy, 0.1);
            dusty = ImpactPhysics.dusty(energy);
            dustTime = ImpactPhysics.dustTime(energy);
            crater = Math.max(4, p.crater());
            high = ImpactPhysics.columnHeight(energy);
            forms = ImpactPhysics.formationTicks(crater);
        }
    }

    private static final List<Impact> LIVE = new ArrayList<>();
    private static float flash;
    /** How thick the dust about one is now (0 none, 1 as thick as it gets), and as it was last tick. */
    private static float dust, dustO;
    /** How much of one's sight the blast has taken as it goes over (0 none, 1 all), and how far along its passing it is. */
    private static float engulf, engulfO, passing;

    private ClientBlasts() {
    }

    /** For the debug screen: the strikes still going on, and where one stands toward the nearest of them. */
    static java.util.List<String> debug(Minecraft mc) {
        java.util.List<String> out = new ArrayList<>();
        if (LIVE.isEmpty() || mc.player == null || mc.level == null) return out;
        Vec3 me = mc.player.getEyePosition();
        Impact near = null;
        for (Impact im : LIVE) if (near == null || im.at.distanceToSqr(me) < near.at.distanceToSqr(me)) near = im;
        double t = mc.level.getGameTime() - near.tick, d = me.distanceTo(near.at), since = t - d / ImpactPhysics.SOUND;
        double out2 = ImpactPhysics.outward(near.energy, d), p = ImpactPhysics.overpressure(near.energy, d);
        String phase = since < 0 ? String.format("blast arriving in %.1fs", -since / 20)
                : since < out2 ? "in the gale" : since < out2 * 3 ? "air coming back"
                : d < near.dusty && t < near.dustTime ? "in the dust" : "settled";
        out.add(String.format("Impacts: %d live; nearest %.0fm away, %.0fs ago, %.2f Mt", LIVE.size(), d, t / 20, ImpactPhysics.megatons(near.energy)));
        out.add(String.format("  here: %.2f psi, %s; crater r=%.0f, column %.0f", p, phase, near.crater, near.high));
        return out;
    }

    public static void accept(ImpactPacket packet) {
        LIVE.add(new Impact(packet));
    }

    @SubscribeEvent
    /** The strikes of a world left behind with it. */
    public static void forget() {
        LIVE.clear();
    }

    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        flash = Math.max(0, flash - 0.04F);
        dustO = dust;
        engulfO = engulf;
        float thickest = 0, swallowed = 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            LIVE.clear();
            return;
        }
        Vec3 me = mc.player.getEyePosition();
        for (Iterator<Impact> it = LIVE.iterator(); it.hasNext(); ) {
            Impact im = it.next();
            double t = Math.max(0, mc.level.getGameTime() - im.tick), d = me.distanceTo(im.at);
            double p = ImpactPhysics.overpressure(im.energy, d);
            // the flash, where the blast is still strong
            if (t < 3 && p > 0.5) flash = Math.max(flash, (float) Math.min(0.95, 0.4 + Math.log10(1 + p) * 0.35));
            // the ground shaking, coming first, and going on a while
            double quake = t * ImpactPhysics.QUAKE;
            if (quake >= d) {
                double since = (quake - d) / ImpactPhysics.QUAKE, lasts = 40 + Math.cbrt(ImpactPhysics.tnt(im.energy)) * 0.05;
                if (since < lasts) ClientShake.tremble((float) (Math.min(0.08, 0.01 + p * 0.01) * (1 - since / lasts)));
                im.quaked = true;
            }
            // the boom, when the air gets here
            double front = t * ImpactPhysics.SOUND;
            if (!im.boomed && front >= d) {
                im.boomed = true;
                float loud = (float) Math.min(1.0, 0.15 + Math.log10(1 + p) * 0.5);
                float low = (float) Math.max(0.3, 0.8 - Math.log10(1 + d / 100) * 0.2);
                // (heard from the way it came, close by, whatever the distance)
                Vec3 from = me.add(im.at.subtract(me).normalize().scale(6));
                mc.level.playLocalSound(from.x, from.y, from.z, SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, loud, low, false);
                mc.level.playLocalSound(from.x, from.y, from.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT, loud, low * 0.8F, false);
                ClientShake.tremble((float) Math.min(0.9, 0.1 + p * 0.06));
            }
            // the column of dust going up over the strike, and spreading out at its top
            if (t < COLUMN) billows(mc, im, t);
            // the blast front going out along the ground, seen where it passes near
            if (front < im.reach && Math.abs(front - d) < SEEN) puffs(mc, im, front, me);
            // behind it, the air still driving outward a few seconds, then coming back, weaker
            double since = t - d / ImpactPhysics.SOUND, out = ImpactPhysics.outward(im.energy, d);
            Vec3 away = new Vec3(me.x - im.at.x, 0, me.z - im.at.z);
            away = away.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : away.normalize();
            // the wall of dust and wreckage going over one: one's sight taken, a roar as long as it lasts
            if (since >= 0 && since < out && p > 0.5) {
                float over = (float) (Math.min(0.92, 0.25 + Math.log10(1 + p) * 0.45) * Math.sqrt(1 - since / out));
                if (over > swallowed) {
                    swallowed = over;
                    passing = (float) (since / out);
                }
                if (t % 8 == 0)
                    mc.level.playLocalSound(me.x, me.y, me.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT, Math.min(1, over + 0.2F), 0.35F, false);
                ClientShake.tremble((float) Math.min(0.12, 0.02 + p * 0.004) * over);
            }
            if (since > 1 && since < out * 3 && p > 0.3) {
                boolean outward = since < out;
                double left = outward ? 1 - since / out : 1 - (since - out) / (out * 2);
                double speed = Math.min(1.6, ImpactPhysics.wind(im.energy, d) / 20 * 0.25) * left * (outward ? 1 : -0.3);
                gale(mc, me, away.scale(speed), (int) Math.ceil(14 * left));
                if (outward) ClientShake.tremble((float) Math.min(0.05, 0.01 * p * left));
                if (t % 12 == 0 && left > 0.2)
                    mc.level.playLocalSound(me.x, me.y, me.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.AMBIENT, (float) (0.3 + 0.5 * left), 0.4F, false);
            }
            // about the strike, the dust and debris thick a long while
            if (d < im.dusty && t < im.dustTime) {
                float thick = (float) ((1 - t / im.dustTime) * (1 - 0.5 * d / im.dusty));
                thickest = Math.max(thickest, thick);
                ash(mc, me, thick);
                if (t % 50 == 0)
                    mc.level.playLocalSound(me.x, me.y, me.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT, 0.25F * thick + 0.1F, 0.3F, false);
            }
            if (front > Math.max(d, im.reach) + 50 && im.quaked && t > im.dustTime && since > out * 3 && t > COLUMN) it.remove();
        }
        dust += (Math.max(thickest, swallowed * 0.9F) - dust) * 0.1F;
        engulf += (swallowed - engulf) * (swallowed > engulf ? 0.6F : 0.08F);
    }

    /** How long the column of dust stands (ticks), before it is all spread into the sky. */
    private static final int COLUMN = 20 * 180;

    /** How big the fireball swells (blocks), for a column so high. */
    private static double fireball(Impact im) {
        return net.minecraft.util.Mth.clamp(im.high * 0.25, 8, 160);
    }

    /**
     * The fireball and the cloud it becomes, as hundreds of billows: at the strike a burst of them, white hot,
     * thrown out over it and slowing, each cooling at its own pace to orange, deep red and smoke and rising while
     * it is hot; then a stem of them boiling up from the ground into a cap that rolls outward at the top, thinning
     * as the column goes on.
     */
    private static void billows(Minecraft mc, Impact im, double t) {
        var r = mc.level.random;
        double ball = fireball(im);
        if (!im.burst) {
            im.burst = true;
            int n = (int) net.minecraft.util.Mth.clamp(ball * 3, 60, 260);
            for (int i = 0; i < n; i++) {
                Vec3 dir = new Vec3(r.nextGaussian(), Math.abs(r.nextGaussian()) * 0.9 + 0.15, r.nextGaussian()).normalize();
                Vec3 from = im.at.add(dir.scale(ball * 0.3 * Math.cbrt(r.nextDouble())));
                Vec3 v = dir.scale(ball * 0.05 * (0.6 + r.nextDouble() * 0.8));
                mc.particleEngine.add(new BlastPuff(mc.level, from.x, from.y, from.z, v.x, v.y, v.z, (float) (ball * (0.2 + r.nextDouble() * 0.15)),
                        300 + r.nextInt(300), 1, 60 + r.nextInt(100), 0.035, 1.2F, 0.24F + r.nextFloat() * 0.08F));
            }
            return;
        }
        double thin = t < COLUMN * 0.4 ? 1 : 1 - (t - COLUMN * 0.4) / (COLUMN * 0.6);
        if (thin <= 0) return;
        double h = im.high * (1 - Math.exp(-t / 400));
        // the stem, boiling up
        for (int i = 0, n = (int) Math.round(6 * thin); i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2, out = Math.sqrt(r.nextDouble()) * ball * 0.25;
            float hot = t < 400 ? (float) (0.5 * (1 - t / 400)) : 0;
            mc.particleEngine.add(new BlastPuff(mc.level, im.at.x + Math.cos(a) * out, im.at.y + r.nextDouble() * 4, im.at.z + Math.sin(a) * out,
                    -Math.cos(a) * 0.05, 0.6 + r.nextDouble() * 0.6, -Math.sin(a) * 0.05, (float) (ball * (0.12 + r.nextDouble() * 0.08)),
                    200 + r.nextInt(120), hot, 40, 0.02, 1.5F, 0.2F + r.nextFloat() * 0.08F));
        }
        // the cap, rolling outward at the top
        if (t > 20)
            for (int i = 0, n = (int) Math.round(4 * thin); i < n; i++) {
                double a = r.nextDouble() * Math.PI * 2, out = ball * (0.4 + r.nextDouble() * 0.4);
                mc.particleEngine.add(new BlastPuff(mc.level, im.at.x + Math.cos(a) * out, im.at.y + h + (r.nextDouble() - 0.5) * ball * 0.3,
                        im.at.z + Math.sin(a) * out, Math.cos(a) * 0.3, -0.04, Math.sin(a) * 0.3, (float) (ball * (0.22 + r.nextDouble() * 0.1)),
                        360 + r.nextInt(120), 0, 1, 0, 1.8F, 0.26F + r.nextFloat() * 0.08F));
            }
    }

    /** The wind going by: dust streaming past one, the way it blows. */
    private static void gale(Minecraft mc, Vec3 me, Vec3 blow, int n) {
        var r = mc.level.random;
        for (int i = 0; i < n; i++) {
            double x = me.x + (r.nextDouble() - 0.5) * 16, y = me.y - 1 + r.nextDouble() * 4, z = me.z + (r.nextDouble() - 0.5) * 16;
            mc.level.addParticle(ParticleTypes.CLOUD, x, y, z, blow.x, 0.02, blow.z);
        }
    }

    /** Dust and ash in the air about one, settling. */
    private static void ash(Minecraft mc, Vec3 me, float thick) {
        var r = mc.level.random;
        for (int i = 0; i < (int) (20 * thick) + 2; i++) {
            double x = me.x + (r.nextDouble() - 0.5) * 20, y = me.y + r.nextDouble() * 8 - 2, z = me.z + (r.nextDouble() - 0.5) * 20;
            mc.level.addParticle(i % 3 == 0 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.ASH, x, y, z, 0, -0.02, 0);
        }
    }

    /** Thick dust closes the view in, brown-grey. */
    @SubscribeEvent
    public static void fog(net.minecraftforge.client.event.ViewportEvent.RenderFog event) {
        float d = net.minecraft.util.Mth.lerp((float) event.getPartialTick(), dustO, dust);
        if (d <= 0.01F) return;
        float far = net.minecraft.util.Mth.lerp(d, event.getFarPlaneDistance(), 12);
        event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), far));
        event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), far * 0.1F));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void fogColour(net.minecraftforge.client.event.ViewportEvent.ComputeFogColor event) {
        float d = net.minecraft.util.Mth.lerp((float) event.getPartialTick(), dustO, dust);
        if (d <= 0.01F) return;
        event.setRed(net.minecraft.util.Mth.lerp(d, event.getRed(), 0.42F));
        event.setGreen(net.minecraft.util.Mth.lerp(d, event.getGreen(), 0.37F));
        event.setBlue(net.minecraft.util.Mth.lerp(d, event.getBlue(), 0.32F));
    }

    /** Dust thrown up along the part of the blast front near one. */
    private static void puffs(Minecraft mc, Impact im, double r, Vec3 me) {
        if (r < 4) return;
        double toward = Math.atan2(me.z - im.at.z, me.x - im.at.x);
        double half = Math.min(Math.PI, SEEN / r);
        for (int k = -PUFFS / 2; k <= PUFFS / 2; k++) {
            double a = toward + half * k / (PUFFS / 2.0);
            double x = im.at.x + Math.cos(a) * r, z = im.at.z + Math.sin(a) * r;
            if (Math.hypot(x - me.x, z - me.z) > SEEN) continue;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            if (!mc.level.hasChunk(bx >> 4, bz >> 4)) continue;
            double y = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz) + 0.3;
            double vx = Math.cos(a) * 0.35, vz = Math.sin(a) * 0.35;
            mc.level.addParticle(ParticleTypes.CLOUD, x, y, z, vx, 0.12, vz);
            if ((k & 1) == 0) mc.level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y + 0.5, z, vx * 0.5, 0.05, vz * 0.5);
        }
    }

    /** The flash, white then warm, over everything; and the wall going over, orange at its front, brown behind. */
    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        int w = event.getWindow().getGuiScaledWidth(), h = event.getWindow().getGuiScaledHeight();
        float e = net.minecraft.util.Mth.lerp(event.getPartialTick(), engulfO, engulf);
        if (e > 0.01F) {
            int r = (int) net.minecraft.util.Mth.lerp(passing, 210, 96), g = (int) net.minecraft.util.Mth.lerp(passing, 112, 80), b = (int) net.minecraft.util.Mth.lerp(passing, 48, 62);
            event.getGuiGraphics().fill(0, 0, w, h, (int) (e * 255) << 24 | r << 16 | g << 8 | b);
        }
        if (flash > 0.01F) {
            int warm = flash > 0.6F ? 0xFFF8E8 : 0xFFD8A0;
            event.getGuiGraphics().fill(0, 0, w, h, (int) (flash * 255) << 24 | warm);
        }
    }

    // ------------------------------------------------------------------ the shapes of it, drawn at its size

    /**
     * What a great impact looks like from anywhere: the fireball swelling over the strike and rising, cooling from
     * white to orange to dark red to smoke, on a stem of dust; the shock going out as a pale dome; the wall of dust
     * and wreckage rolling out along the ground, as high as the blast is strong; and the curtain of what the
     * crater throws out, rising from its rim and falling back as it opens.
     */
    @SubscribeEvent
    public static void render(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage() != net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES || LIVE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        var pose = event.getPoseStack().last().pose();
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick();
        var haze = buffers.getBuffer(ImpactRenderTypes.HAZE);
        for (Impact im : LIVE) {
            double t = Math.max(0, mc.level.getGameTime() - im.tick + partial);
            Vec3 c = im.at.subtract(cam);
            // the shock, a pale dome going out
            double r = t * ImpactPhysics.SOUND, dome = ImpactPhysics.reach(im.energy, 2);
            if (r > 1 && r < dome) sphere(haze, pose, c, r, 0.95F, 0.95F, 0.95F, (float) (0.22 * (1 - r / dome)), true);
            // the wall of dust and wreckage along the ground, as high as the blast is there
            double p = ImpactPhysics.overpressure(im.energy, r);
            if (r > im.crater * 0.3 && p > 0.4) {
                double wall = net.minecraft.util.Mth.clamp(12 * Math.sqrt(p), 4, 160);
                float a = (float) Math.min(0.9, 0.35 + Math.log10(1 + p) * 0.3);
                band(haze, pose, c, r, r - wall * 0.3, -2, wall, 0.45F, 0.36F, 0.27F, a, a * 0.6F);
                band(haze, pose, c, r - wall * 0.3, r - wall * 1.2, wall * 0.9, wall * 0.5, 0.36F, 0.3F, 0.25F, a * 0.6F, 0.05F);
            }
            // the curtain thrown out of the crater as it opens
            double s = t / (im.forms * 1.6);
            if (s < 1) {
                double hc = im.crater * 0.9 * Math.sin(Math.PI * s);
                float a = (float) (0.75 * Math.sqrt(1 - s));
                band(haze, pose, c, im.crater * 0.85, im.crater * (1.2 + 0.8 * s), 0, hc, 0.3F, 0.25F, 0.2F, a, a * 0.4F);
            }
        }
        buffers.endBatch(ImpactRenderTypes.HAZE);
    }

    /** A ball (or its upper half) of so much radius about a point (relative to the eye), in one colour. */
    private static void sphere(com.mojang.blaze3d.vertex.VertexConsumer v, org.joml.Matrix4f m, Vec3 c, double radius, float r, float g, float b, float a, boolean half) {
        int lat = 14, lon = 28;
        for (int i = half ? lat / 2 : 0; i < lat; i++) {
            double t0 = Math.PI * i / lat - Math.PI / 2, t1 = Math.PI * (i + 1) / lat - Math.PI / 2;
            for (int j = 0; j < lon; j++) {
                double p0 = Math.PI * 2 * j / lon, p1 = Math.PI * 2 * (j + 1) / lon;
                quad(v, m, c, radius, t0, p0, t1, p0, t1, p1, t0, p1, r, g, b, a);
            }
        }
    }

    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer v, org.joml.Matrix4f m, Vec3 c, double radius,
                             double a0, double b0, double a1, double b1, double a2, double b2, double a3, double b3, float r, float g, float bl, float al) {
        double[][] pts = {{a0, b0}, {a1, b1}, {a2, b2}, {a3, b3}};
        for (double[] q : pts) {
            double y = Math.sin(q[0]) * radius, flat = Math.cos(q[0]) * radius;
            v.vertex(m, (float) (c.x + Math.cos(q[1]) * flat), (float) (c.y + y), (float) (c.z + Math.sin(q[1]) * flat)).color(r, g, bl, al).endVertex();
        }
    }

    /**
     * A band round a point (relative to the eye): from a ring so wide at one height to a ring so wide at another,
     * its colour fading from one strength at the bottom to another at the top.
     */
    private static void band(com.mojang.blaze3d.vertex.VertexConsumer v, org.joml.Matrix4f m, Vec3 c, double r0, double r1, double y0, double h,
                             float r, float g, float b, float a0, float a1) {
        int n = 96;
        for (int j = 0; j < n; j++) {
            double p0 = Math.PI * 2 * j / n, p1 = Math.PI * 2 * (j + 1) / n;
            v.vertex(m, (float) (c.x + Math.cos(p0) * r0), (float) (c.y + y0), (float) (c.z + Math.sin(p0) * r0)).color(r, g, b, a0).endVertex();
            v.vertex(m, (float) (c.x + Math.cos(p1) * r0), (float) (c.y + y0), (float) (c.z + Math.sin(p1) * r0)).color(r, g, b, a0).endVertex();
            v.vertex(m, (float) (c.x + Math.cos(p1) * r1), (float) (c.y + y0 + h), (float) (c.z + Math.sin(p1) * r1)).color(r, g, b, a1).endVertex();
            v.vertex(m, (float) (c.x + Math.cos(p0) * r1), (float) (c.y + y0 + h), (float) (c.z + Math.sin(p0) * r1)).color(r, g, b, a1).endVertex();
        }
    }
}
