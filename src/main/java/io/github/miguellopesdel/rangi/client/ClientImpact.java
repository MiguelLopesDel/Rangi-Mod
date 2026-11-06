package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.ViewportEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The instant the eye snaps open: a strong screen blur that clears in about half a second,
 * a zoom punch, a short camera shake and a flash.
 */
public final class ClientImpact {
    private static final ResourceLocation[] BLUR_STEPS = {
            Rangi.id("shaders/post/impact_strong.json"),
            Rangi.id("shaders/post/impact_medium.json"),
            Rangi.id("shaders/post/impact_light.json"),
    };
    /** Tick at which each blur step starts; the effect ends at {@link #DURATION}. */
    private static final int[] BLUR_AT = {0, 3, 6};
    private static final int DURATION = 11;

    private static final Map<CosmicEyeEntity, Integer> LAST_AGE = new WeakHashMap<>();
    private static int ticks = -1;

    private ClientImpact() {
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            LAST_AGE.clear();
            stop();
            return;
        }
        for (CosmicEyeEntity eye : ClientEyes.get()) {
            int age = eye.getAge();
            Integer last = LAST_AGE.put(eye, age);
            if (last != null && last < CosmicEyeEntity.LID_END && age >= CosmicEyeEntity.LID_END && !eye.isClosing()
                    && eye.distanceToSqr(mc.player) <= CosmicEyeEntity.NIGHT_RADIUS * CosmicEyeEntity.NIGHT_RADIUS) {
                ticks = 0;
            }
        }
        if (ticks < 0) {
            return;
        }
        for (int i = 0; i < BLUR_AT.length; i++) {
            if (ticks == BLUR_AT[i]) {
                mc.gameRenderer.loadEffect(BLUR_STEPS[i]);
            }
        }
        if (++ticks > DURATION) {
            stop();
        }
    }

    private static void stop() {
        if (ticks >= 0) {
            ticks = -1;
            Minecraft mc = Minecraft.getInstance();
            // Restore whatever post effect the camera entity normally has (usually none)
            mc.gameRenderer.checkEntityPostEffect(mc.getCameraEntity());
        }
    }

    /** 1 at the impact, easing to 0. */
    public static float intensity(float partialTick) {
        if (ticks < 0) {
            return 0.0F;
        }
        float t = Mth.clamp((ticks + partialTick) / (DURATION + 3.0F), 0.0F, 1.0F);
        float k = 1.0F - t;
        return k * k;
    }

    public static void onFov(ViewportEvent.ComputeFov event) {
        float k = intensity((float) event.getPartialTick());
        if (k > 0.0F) {
            event.setFOV(event.getFOV() * (1.0 + 0.14 * k));
        }
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float k = intensity((float) event.getPartialTick());
        if (k <= 0.0F) {
            return;
        }
        float t = (ticks + (float) event.getPartialTick()) * 2.3F;
        float amp = 2.2F * k;
        event.setYaw(event.getYaw() + Mth.sin(t * 1.7F) * amp);
        event.setPitch(event.getPitch() + Mth.sin(t * 2.3F + 1.0F) * amp * 0.7F);
        event.setRoll(event.getRoll() + Mth.sin(t * 1.3F + 2.0F) * amp * 0.5F);
    }
}
