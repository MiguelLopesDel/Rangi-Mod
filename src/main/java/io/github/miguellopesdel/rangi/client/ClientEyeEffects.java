package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

import static io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.CLOSE_END;
import static io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.CLOSE_LID;
import static io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.CLOSE_VANISH;
import static io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.NIGHT_RADIUS;
import static io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.PUPIL_OPEN;

/** Client-side atmosphere around an active Cosmic Eye: local night and the green tint. */
public final class ClientEyeEffects {
    private static final long MIDNIGHT = 18000L;
    private static final int FLASH_TICKS = 4;

    private ClientEyeEffects() {
    }

    /** Pushes the client's day time towards midnight while the local player is near an eye. */
    public static long adjustDayTime(long dayTime) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || ClientEyes.get().isEmpty()) {
            return dayTime;
        }
        float strength = CosmicEyeEntity.nightStrengthAt(mc.level, player.position(), mc.getFrameTime());
        if (strength <= 0.0F) {
            return dayTime;
        }
        long toMidnight = Math.floorMod(MIDNIGHT - dayTime, 24000L);
        return dayTime + (long) (toMidnight * strength);
    }

    /** Full-screen green wash after the pupil opens. */
    public static void renderTint(GuiGraphics graphics, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        float partial = mc.getFrameTime();
        float strength = 0.0F;
        for (CosmicEyeEntity eye : ClientEyes.get()) {
            if (eye.level() == player.level() && eye.distanceToSqr(player) <= NIGHT_RADIUS * NIGHT_RADIUS) {
                strength = Math.max(strength, tint(eye, eye.getAge() + partial));
            }
        }
        float flash = ClientImpact.intensity(partial);
        if (flash > 0.01F) {
            graphics.fill(0, 0, width, height, (int) (flash * 0.45F * 255.0F) << 24 | 0xC8FFE6);
        }
        if (strength <= 0.01F) {
            return;
        }
        int alpha = (int) (strength * 255.0F);
        graphics.fill(0, 0, width, height, alpha << 24 | 0x1E9A50);
    }

    private static float tint(CosmicEyeEntity eye, float age) {
        float strength = 0.0F;
        // Flash when the pupil first opens
        if (age >= PUPIL_OPEN) {
            float t = age - PUPIL_OPEN;
            strength = t < FLASH_TICKS ? 0.5F * t / FLASH_TICKS : 0.5F * Mth.clamp(1.0F - (t - FLASH_TICKS) / 40.0F, 0.0F, 1.0F);
        }
        // Short pulse on every kill
        strength = Math.max(strength, 0.18F * Mth.clamp(1.0F - (age - eye.getLastFireAge()) / 10.0F, 0.0F, 1.0F));
        // Green afterglow once the eye has vanished
        if (eye.isClosing()) {
            float c = age - eye.getCloseAge();
            float rise = Mth.clamp((c - CLOSE_LID) / (float) (CLOSE_VANISH - CLOSE_LID), 0.0F, 1.0F);
            float fall = Mth.clamp(1.0F - (c - CLOSE_VANISH) / (float) (CLOSE_END - CLOSE_VANISH), 0.0F, 1.0F);
            strength = Math.max(strength, 0.3F * rise * fall);
        }
        return strength;
    }
}
