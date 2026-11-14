package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.impact.ImpactPhysics;
import io.github.miguellopesdel.rangi.network.ClimatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The sky after great strikes, as it is where one is: the dust they threw up spreading out over the land about
 * them, and staying days, thinning slowly. Under it the sky is dull and brown-grey, the distance hazed, and ash
 * comes down now and then.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientClimate {
    /** How fast the dust spreads out once up (blocks a tick). */
    private static final double SPREAD = 4;
    private static ClimatePacket spots = new ClimatePacket(new double[0], new double[0], new double[0], new long[0]);
    private static Object world;
    private static float haze, hazeO;

    private ClientClimate() {
    }

    /** For the debug screen: the dust overhead, and the clouds of it over this world. */
    static java.util.List<String> debug(Minecraft mc) {
        java.util.List<String> out = new java.util.ArrayList<>();
        int n = spots.x().length;
        if (n == 0 || mc.player == null || mc.level == null || world != mc.level) return out;
        double nearest = Double.MAX_VALUE, left = 0;
        long now = mc.level.getGameTime();
        for (int i = 0; i < n; i++) {
            double d = Math.hypot(mc.player.getX() - spots.x()[i], mc.player.getZ() - spots.z()[i]);
            if (d < nearest) {
                nearest = d;
                left = (spots.start()[i] + ImpactPhysics.climateDays(spots.energy()[i]) * 24000 - now) / 24000.0;
            }
        }
        out.add(String.format("Impact dust: %.0f%% overhead; %d cloud(s), nearest %.0fm, clears in %.1f days", haze * 100, n, nearest, Math.max(0, left)));
        return out;
    }

    public static void accept(ClimatePacket packet) {
        spots = packet;
        world = Minecraft.getInstance().level;
    }

    /** How thick the dust overhead is at a place now (0 clear, 1 as thick as it gets). */
    static float at(Vec3 where, long now) {
        double sum = 0;
        for (int i = 0; i < spots.x().length; i++) {
            double e = spots.energy()[i], age = now - spots.start()[i];
            if (age < 0) continue;
            double r = ImpactPhysics.climateRadius(e), d = Math.hypot(where.x - spots.x()[i], where.z - spots.z()[i]);
            if (d > r || d > age * SPREAD) continue;
            double days = ImpactPhysics.climateDays(e) * 24000;
            double time = age < days * 0.25 ? 1 : 1 - (age - days * 0.25) / (days * 0.75);
            if (time <= 0) continue;
            sum += 0.85 * Math.pow(1 - d / r, 0.7) * time;
        }
        return (float) Math.min(1, sum);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        hazeO = haze;
        if (mc.level == null || mc.player == null || world != mc.level) {
            haze = 0;
            return;
        }
        float target = at(mc.player.position(), mc.level.getGameTime());
        haze += (target - haze) * 0.05F;
        // ash now and then
        if (haze > 0.08F) {
            var r = mc.level.random;
            for (int i = 0; i < (int) (haze * 8); i++) {
                Vec3 me = mc.player.position();
                mc.level.addParticle(ParticleTypes.WHITE_ASH, me.x + (r.nextDouble() - 0.5) * 24, me.y + 6 + r.nextDouble() * 8,
                        me.z + (r.nextDouble() - 0.5) * 24, 0, -0.03, 0);
            }
        }
    }

    private static float haze(double partial) {
        return Mth.lerp((float) partial, hazeO, haze);
    }

    /** The sky dulled under the dust. */
    public static Vec3 tintSky(Vec3 sky, float partial) {
        float h = haze(partial);
        if (h <= 0.01F) return sky;
        return sky.lerp(new Vec3(0.36, 0.33, 0.30), h * 0.85);
    }

    @SubscribeEvent
    public static void fog(ViewportEvent.RenderFog event) {
        float h = haze(event.getPartialTick());
        if (h <= 0.01F) return;
        float far = Mth.lerp(h, event.getFarPlaneDistance(), Math.max(48, event.getFarPlaneDistance() * 0.3F));
        event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), far));
        event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), far * 0.2F));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void fogColour(ViewportEvent.ComputeFogColor event) {
        float h = haze(event.getPartialTick()) * 0.8F;
        if (h <= 0.01F) return;
        event.setRed(Mth.lerp(h, event.getRed(), 0.5F));
        event.setGreen(Mth.lerp(h, event.getGreen(), 0.46F));
        event.setBlue(Mth.lerp(h, event.getBlue(), 0.4F));
    }
}
