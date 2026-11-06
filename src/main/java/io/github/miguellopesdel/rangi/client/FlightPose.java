package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * The time-flight body language, for every player in time-flight (not just the local one):
 * hovering upright with loose legs, gliding with the arms spread like wings, and the
 * horizontal fist-forward cruise. The three are blended by the measured speed, so it never
 * snaps. Limbs are posed in the model; the whole-body lean is a render rotation.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class FlightPose {
    /** Speeds (blocks/tick) where hovering gives way to gliding, and gliding to cruise. */
    private static final double GLIDE_FROM = 0.12, GLIDE_FULL = 0.45, CRUISE_FROM = 0.9, CRUISE_FULL = 2.2;

    private static final class State {
        float blend, previousBlend;
        float speed, previousSpeed;
        /** Angle of travel above the horizon, degrees. */
        float climb, previousClimb;
        float bank, previousBank;
        float lastYaw;
        Vec3 lastPos;
    }

    private static final Map<Integer, State> states = new HashMap<>();
    private static Object world;

    private FlightPose() {
    }

    /** Client tick: measure every flier's motion (also works for other players). */
    static void tickAll(ClientLevel level) {
        if (world != level) {
            world = level;
            states.clear();
        }
        for (Player player : level.players()) {
            boolean flying = ClientFlight.phasing(player);
            State st = states.get(player.getId());
            if (st == null) {
                if (!flying) {
                    continue;
                }
                st = new State();
                st.lastYaw = player.getYRot();
                states.put(player.getId(), st);
            }
            st.previousBlend = st.blend;
            st.previousSpeed = st.speed;
            st.previousClimb = st.climb;
            st.previousBank = st.bank;
            Vec3 pos = player.position();
            Vec3 motion;
            if (player == Minecraft.getInstance().player) {
                motion = ClientFlight.velocity(); // exact, and meaningful during transit
            } else {
                motion = st.lastPos == null ? Vec3.ZERO : pos.subtract(st.lastPos);
            }
            st.lastPos = pos;
            double horizontal = Math.hypot(motion.x, motion.z);
            double measured = Math.min(motion.length(), 12.0);
            st.blend += ((flying ? 1 : 0) - st.blend) * 0.25F;
            st.speed += ((float) measured - st.speed) * 0.3F;
            if (motion.lengthSqr() > 1e-4) {
                float climb = (float) Math.toDegrees(Math.atan2(motion.y, horizontal));
                st.climb += (climb - st.climb) * 0.3F;
            } else {
                st.climb += (0 - st.climb) * 0.2F;
            }
            float turn = Mth.wrapDegrees(player.getYRot() - st.lastYaw);
            st.lastYaw = player.getYRot();
            st.bank += (Mth.clamp(-turn * 2.5F, -35, 35) * weights(st.speed)[2] - st.bank) * 0.25F;
            if (!flying && st.blend < 0.002F) {
                states.remove(player.getId());
            }
        }
        states.keySet().removeIf(id -> level.getEntity(id) == null);
    }

    /** {hover, glide, cruise} weights for a speed, summing to 1. */
    private static float[] weights(double speed) {
        float cruise = smooth(CRUISE_FROM, CRUISE_FULL, speed);
        float moving = smooth(GLIDE_FROM, GLIDE_FULL, speed);
        return new float[]{1 - moving, moving * (1 - cruise), moving * cruise};
    }

    private static float smooth(double from, double to, double x) {
        double t = Mth.clamp((x - from) / (to - from), 0, 1);
        return (float) (t * t * (3 - 2 * t));
    }

    private static State state(LivingEntity entity) {
        return entity instanceof Player ? states.get(entity.getId()) : null;
    }

    /** Body lean in degrees (0 upright, 90 lying flat face down, more is a dive). */
    private static float lean(State st, float partial) {
        float speed = Mth.lerp(partial, st.previousSpeed, st.speed);
        float climb = Mth.lerp(partial, st.previousClimb, st.climb);
        float[] w = weights(speed);
        float travel = 90 - climb; // body along the direction of travel
        return w[0] * 6 + w[1] * Mth.clamp(travel * 0.6F, 15, 120) + w[2] * travel;
    }

    // ------------------------------------------------------------------ limbs

    /** Called at the end of HumanoidModel.setupAnim. */
    public static void poseLimbs(HumanoidModel<?> model, LivingEntity entity, float ageInTicks, float headPitch) {
        State st = state(entity);
        if (st == null) {
            return;
        }
        float partial = ageInTicks - entity.tickCount;
        float blend = Mth.lerp(partial, st.previousBlend, st.blend);
        if (blend < 0.002F) {
            return;
        }
        float speed = Mth.lerp(partial, st.previousSpeed, st.speed);
        float[] w = weights(speed);
        float t = ageInTicks;
        float sway = Mth.sin(t * 0.11F) * 7;
        float drift = Mth.sin(t * 0.07F + 1.3F) * 4;
        float flutter = Mth.sin(t * 0.9F) * 2.5F * w[2]; // wind on the limbs at speed

        // {xRot, yRot, zRot} in degrees for each state: hover, glide, cruise.
        float[] rightArm = mix(w, new float[]{-8 + sway * .5F, 0, 10 + drift * .4F}, new float[]{-6, 0, 78}, new float[]{-172 + flutter, 4, 6});
        float[] leftArm = mix(w, new float[]{-8 - sway * .5F, 0, -10 - drift * .4F}, new float[]{-6, 0, -78}, new float[]{12 - flutter, 0, -9});
        float[] rightLeg = mix(w, new float[]{10 + sway, 0, 3}, new float[]{6, 0, 3}, new float[]{2 + flutter, 0, 2});
        float[] leftLeg = mix(w, new float[]{-6 - sway, 0, -3}, new float[]{14, 0, -3}, new float[]{6 - flutter, 0, -2});

        apply(model.rightArm, rightArm, blend);
        apply(model.leftArm, leftArm, blend);
        apply(model.rightLeg, rightLeg, blend);
        apply(model.leftLeg, leftLeg, blend);
        // Lying flat, the head has to tip back to keep looking ahead.
        float head = -Mth.clamp(lean(st, partial), 0, 100) * 0.85F;
        model.head.xRot = Mth.lerp(blend, model.head.xRot, (float) Math.toRadians(head + headPitch * 0.35F));
        model.hat.copyFrom(model.head);
    }

    private static float[] mix(float[] w, float[] hover, float[] glide, float[] cruise) {
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            out[i] = hover[i] * w[0] + glide[i] * w[1] + cruise[i] * w[2];
        }
        return out;
    }

    private static void apply(net.minecraft.client.model.geom.ModelPart part, float[] degrees, float blend) {
        part.xRot = Mth.lerp(blend, part.xRot, (float) Math.toRadians(degrees[0]));
        part.yRot = Mth.lerp(blend, part.yRot, (float) Math.toRadians(degrees[1]));
        part.zRot = Mth.lerp(blend, part.zRot, (float) Math.toRadians(degrees[2]));
    }

    // ------------------------------------------------------------------ whole body

    /** Players whose render currently has our extra pose pushed (Pre and Post pair per player). */
    private static final java.util.Set<Integer> pushed = new java.util.HashSet<>();

    // Last, and only for a render that will happen: a handler that cancels Pre (another mod drawing
    // the player its own way) also skips Post, which would leave our pose pushed and break the frame.
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        if (event.isCanceled()) {
            return;
        }
        Player player = event.getEntity();
        State st = state(player);
        if (st == null || !(player instanceof AbstractClientPlayer)) {
            return;
        }
        float partial = event.getPartialTick();
        float blend = Mth.lerp(partial, st.previousBlend, st.blend);
        if (blend < 0.002F) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pushed.add(player.getId());
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        float lean = lean(st, partial) * blend;
        float bank = Mth.lerp(partial, st.previousBank, st.bank) * blend;
        float speed = Mth.lerp(partial, st.previousSpeed, st.speed);
        float bob = Mth.sin((player.tickCount + partial) * 0.12F) * 0.06F * weights(speed)[0] * blend;
        // Rotate about the body's middle, in the body's own frame (vanilla turns it by 180 - yaw).
        pose.translate(0, 0.9 + bob, 0);
        pose.mulPose(Axis.YP.rotationDegrees(180 - bodyYaw));
        pose.mulPose(Axis.XP.rotationDegrees(-lean));
        pose.mulPose(Axis.ZP.rotationDegrees(bank));
        pose.mulPose(Axis.YP.rotationDegrees(-(180 - bodyYaw)));
        pose.translate(0, -0.9, 0);
    }

    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        if (pushed.remove(event.getEntity().getId())) {
            event.getPoseStack().popPose();
        }
    }
}
