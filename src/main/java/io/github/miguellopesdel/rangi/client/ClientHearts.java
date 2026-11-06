package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.network.HeartSyncPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Hearts (second health pools) of the entities this client can see, and how they are shown. */
public final class ClientHearts {
    private static final int COLOR = 0xC060FF;
    private static final double LABEL_RANGE = 64.0;
    private static final ResourceLocation ICONS = ResourceLocation.withDefaultNamespace("textures/gui/icons.png");
    /** entity id -> {heart, max} */
    private static final Map<Integer, float[]> HEARTS = new ConcurrentHashMap<>();

    private ClientHearts() {
    }

    public static void update(HeartSyncPacket packet) {
        if (packet.removed()) {
            HEARTS.remove(packet.entityId());
        } else {
            HEARTS.put(packet.entityId(), new float[]{packet.heart(), packet.maxHeart()});
        }
    }

    public static void clear() {
        HEARTS.clear();
    }

    /** Floating "❤ heart/max" above every bearer in range. */
    public static void renderLabels(PoseStack poseStack, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (HEARTS.isEmpty() || mc.level == null) {
            return;
        }
        Font font = mc.font;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Vec3 cam = camera.getPosition();
        for (Map.Entry<Integer, float[]> entry : HEARTS.entrySet()) {
            Entity entity = mc.level.getEntity(entry.getKey());
            if (entity == null || ClientHeartAnim.hidesLabel(entry.getKey())
                    || (entity == mc.player && mc.options.getCameraType().isFirstPerson())) {
                continue;
            }
            Vec3 pos = entity.getPosition(partialTick);
            if (pos.distanceToSqr(cam) > LABEL_RANGE * LABEL_RANGE) {
                continue;
            }
            float[] h = entry.getValue();
            Component text = Component.literal("❤ " + format(h[0]) + "/" + format(h[1]));
            poseStack.pushPose();
            double lift = entity.getBbHeight() + (entity.shouldShowName() ? 0.8 : 0.5);
            poseStack.translate(pos.x - cam.x, pos.y - cam.y + lift, pos.z - cam.z);
            poseStack.mulPose(camera.rotation());
            poseStack.scale(-0.025F, -0.025F, 0.025F);
            Matrix4f m = poseStack.last().pose();
            float x = -font.width(text) / 2.0F;
            font.drawInBatch(text, x, 0, COLOR, false, m, buffers, Font.DisplayMode.SEE_THROUGH, 0x40000000, 0xF000F0);
            poseStack.popPose();
        }
        buffers.endBatch();
    }

    /** If the local player carries someone's heart: a row of purple hearts above the health bar. */
    public static void renderHud(GuiGraphics graphics, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isCreative() || mc.player.isSpectator()) {
            return;
        }
        float[] h = HEARTS.get(mc.player.getId());
        if (h == null) {
            return;
        }
        int left = width / 2 - 91;
        int healthRows = Mth.ceil((mc.player.getMaxHealth() + mc.player.getAbsorptionAmount()) / 2.0F / 10.0F);
        int top = height - 39 - Math.max(healthRows - 1, 0) * 10 - (mc.player.getArmorValue() > 0 ? 20 : 10);
        int hearts = Math.min(10, Mth.ceil(h[1] / 2.0F));
        float perHeart = h[1] / Math.max(hearts, 1) / 2.0F;
        graphics.setColor(0.8F, 0.4F, 1.0F, 1.0F);
        for (int i = 0; i < hearts; i++) {
            int x = left + i * 8;
            graphics.blit(ICONS, x, top, 16, 0, 9, 9);
            float filled = h[0] / perHeart / 2.0F - i;
            if (filled >= 1.0F) {
                graphics.blit(ICONS, x, top, 52, 0, 9, 9);
            } else if (filled > 0.0F) {
                graphics.blit(ICONS, x, top, 61, 0, 9, 9);
            }
        }
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static String format(float v) {
        return v == Math.floor(v) ? Integer.toString((int) v) : String.format("%.1f", v);
    }
}
