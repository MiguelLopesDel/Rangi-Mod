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
        final double energy, reach, dusty, dustTime;
        final long tick;
        boolean quaked, boomed;

        Impact(ImpactPacket p) {
            at = p.at();
            energy = p.energy();
            tick = p.tick();
            reach = ImpactPhysics.reach(energy, 0.1);
            dusty = ImpactPhysics.dusty(energy);
            dustTime = ImpactPhysics.dustTime(energy);
        }
    }

    private static final List<Impact> LIVE = new ArrayList<>();
    private static float flash;
    /** How thick the dust about one is now (0 none, 1 as thick as it gets), and as it was last tick. */
    private static float dust, dustO;

    private ClientBlasts() {
    }

    public static void accept(ImpactPacket packet) {
        LIVE.add(new Impact(packet));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        flash = Math.max(0, flash - 0.08F);
        dustO = dust;
        float thickest = 0;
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
            if (t < 2 && p > 1) flash = Math.max(flash, (float) Math.min(0.85, 0.25 + Math.log10(p) * 0.3));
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
            if (t < COLUMN) column(mc, im, t);
            // the blast front going out along the ground, seen where it passes near
            if (front < im.reach && Math.abs(front - d) < SEEN) puffs(mc, im, front, me);
            // behind it, the air still driving outward a few seconds, then coming back, weaker
            double since = t - d / ImpactPhysics.SOUND, out = ImpactPhysics.outward(im.energy, d);
            Vec3 away = new Vec3(me.x - im.at.x, 0, me.z - im.at.z);
            away = away.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : away.normalize();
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
        dust += (thickest - dust) * 0.1F;
    }

    /** How long the column of dust stands (ticks), before it is all spread into the sky. */
    private static final int COLUMN = 20 * 180;

    /**
     * The column: dust and smoke going up from the strike, rising fast at first and then slowly to its full height,
     * spreading out at its top into a broad cap, thinning as it goes on (seen from anywhere in the world loaded).
     */
    private static void column(Minecraft mc, Impact im, double t) {
        double high = ImpactPhysics.columnHeight(im.energy), rise = 1 - Math.exp(-t / 400);
        double h = high * rise, wide = Math.max(6, high * 0.08);
        double cap = wide + high * 0.6 * (1 - Math.exp(-t / 900));
        double thin = t < COLUMN * 0.5 ? 1 : 1 - (t - COLUMN * 0.5) / (COLUMN * 0.5);
        var r = mc.level.random;
        int stem = (int) (14 * thin), top = (int) (18 * thin);
        for (int i = 0; i < stem; i++) {
            double a = r.nextDouble() * Math.PI * 2, out = Math.sqrt(r.nextDouble()) * wide;
            mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, im.at.x + Math.cos(a) * out, im.at.y + r.nextDouble() * h,
                    im.at.z + Math.sin(a) * out, 0, 0.12 + 0.2 * (1 - rise), 0);
        }
        for (int i = 0; i < top; i++) {
            double a = r.nextDouble() * Math.PI * 2, out = Math.sqrt(r.nextDouble()) * cap;
            mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, im.at.x + Math.cos(a) * out, im.at.y + h + (r.nextDouble() - 0.3) * wide,
                    im.at.z + Math.sin(a) * out, Math.cos(a) * 0.08, 0.01, Math.sin(a) * 0.08);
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

    /** The flash, over everything. */
    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        if (flash <= 0.01F) return;
        int a = (int) (flash * 255) << 24;
        event.getGuiGraphics().fill(0, 0, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight(), a | 0xFFF4E0);
    }
}
