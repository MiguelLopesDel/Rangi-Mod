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
        final double energy, reach;
        final long tick;
        boolean quaked, boomed;

        Impact(ImpactPacket p) {
            at = p.at();
            energy = p.energy();
            tick = p.tick();
            reach = ImpactPhysics.reach(energy, 0.1);
        }
    }

    private static final List<Impact> LIVE = new ArrayList<>();
    private static float flash;

    private ClientBlasts() {
    }

    public static void accept(ImpactPacket packet) {
        LIVE.add(new Impact(packet));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        flash = Math.max(0, flash - 0.08F);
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
            // the blast front going out along the ground, seen where it passes near
            if (front < im.reach && Math.abs(front - d) < SEEN) puffs(mc, im, front, me);
            if (front > Math.max(d, im.reach) + 50 && im.quaked) it.remove();
        }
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
