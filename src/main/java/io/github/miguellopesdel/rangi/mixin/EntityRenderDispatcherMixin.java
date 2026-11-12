package io.github.miguellopesdel.rangi.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.client.ClientErase;
import io.github.miguellopesdel.rangi.client.EraseBuffers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayDeque;
import org.joml.Matrix4f;

/**
 * Every entity is drawn through EntityRenderDispatcher#render, whatever library its renderer
 * uses. For an erased creature: the pose is frozen (partial tick 1), the body shrinks while
 * it evaporates, and the buffers are wrapped by {@link EraseBuffers} (black body + cracks).
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    private static final String RENDER =
            "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String RENDERER_RENDER =
            "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    /** Erase progress per (possibly nested) render call; -1 when not erased. Render thread only. */
    @Unique
    private static final ArrayDeque<Float> RANGI$ERASE = new ArrayDeque<>();

    /** Stone spheres per (possibly nested) render call, in vertex space; empty array when none. */
    @Unique
    private static final ArrayDeque<float[]> RANGI$STONE = new ArrayDeque<>();
    @Unique
    private static final float[] RANGI$NONE = new float[0];
    @Unique
    private static final ArrayDeque<Entity> RANGI$ENTITY = new ArrayDeque<>();
    @Unique
    private static final ArrayDeque<Matrix4f> RANGI$STRETCH = new ArrayDeque<>();
    @Unique
    private static final Matrix4f RANGI$IDENTITY = new Matrix4f();
    /** Divided body (view pose, feet, height, piece offsets) per render call; empty when whole. */
    @Unique
    private static final ArrayDeque<Object[]> RANGI$DIVIDED = new ArrayDeque<>();
    @Unique
    private static final Object[] RANGI$NOTHING = new Object[0];

    /** Courier positions update independently of the ordinary item tracking interval. */
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void rangi$courierVisible(Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                       double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        Boolean visible = io.github.miguellopesdel.rangi.client.ClientArmLoot.visible(entity, frustum, x, y, z);
        if (visible != null) cir.setReturnValue(visible);
    }

    @Inject(method = RENDER, at = @At("HEAD"))
    private void rangi$begin(Entity entity, double x, double y, double z, float yaw, float partialTick,
                             PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        RANGI$ERASE.push(entity instanceof LivingEntity living ? ClientErase.progress(living, partialTick) : -1.0F);
        float[] spheres = io.github.miguellopesdel.rangi.client.ClientPetrify.spheres(entity, x, y, z, partialTick,
                poseStack.last().pose());
        RANGI$STONE.push(spheres == null ? RANGI$NONE : spheres);
        RANGI$ENTITY.push(entity);
        float apart = entity instanceof LivingEntity living ? io.github.miguellopesdel.rangi.client.ClientAuthorities.apart(living, partialTick) : 0;
        if (apart > 0 && io.github.miguellopesdel.rangi.client.ClientBodyDivision.anatomical(entity)) apart = 0;
        RANGI$DIVIDED.push(apart > 0.001F
                ? new Object[]{new Matrix4f(poseStack.last().pose()), new org.joml.Vector3f((float) x, (float) y, (float) z),
                        entity.getBbHeight(), io.github.miguellopesdel.rangi.client.ClientAuthorities.pieces((LivingEntity) entity, partialTick)}
                : RANGI$NOTHING);
        Matrix4f stretch = io.github.miguellopesdel.rangi.client.ClientBlackHoles.stretch(entity, partialTick);
        RANGI$STRETCH.push(stretch == null ? RANGI$IDENTITY : stretch);
    }

    @Inject(method = RENDER, at = @At("RETURN"))
    private void rangi$end(Entity entity, double x, double y, double z, float yaw, float partialTick,
                           PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        io.github.miguellopesdel.rangi.client.GripContact.end(entity);
        RANGI$ERASE.poll();
        RANGI$STONE.poll();
        RANGI$ENTITY.poll();
        RANGI$STRETCH.poll();
        RANGI$DIVIDED.poll();
    }

    /** Spaghettification near a black hole: stretch the body in the world-aligned frame at it. */
    @Inject(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER))
    private void rangi$stretch(Entity entity, double x, double y, double z, float yaw, float partialTick,
                               PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        Matrix4f m = RANGI$STRETCH.peek();
        poseStack.pushPose();
        io.github.miguellopesdel.rangi.client.ClientArmLoot.pose(entity, partialTick, poseStack);
        io.github.miguellopesdel.rangi.client.ClientLegion.captivePose(entity, partialTick, poseStack);
        if (m != null && m != RANGI$IDENTITY) {
            poseStack.mulPoseMatrix(m);
        }
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER, shift = At.Shift.AFTER))
    private void rangi$unstretch(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                 PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        poseStack.popPose();
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER))
    private void rangi$shrink(Entity entity, double x, double y, double z, float yaw, float partialTick,
                              PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        float t = rangi$current();
        if (t >= 0.0F) {
            float s = ClientErase.bodyScale(t);
            poseStack.pushPose();
            poseStack.scale(s, s, s);
        }
    }

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER, shift = At.Shift.AFTER))
    private void rangi$unshrink(Entity entity, double x, double y, double z, float yaw, float partialTick,
                                PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (rangi$current() >= 0.0F) {
            poseStack.popPose();
        }
    }

    /**
     * Erased or turned to stone, the pose is frozen: the body's own tick no longer runs, so the
     * time between ticks must not move it either (or a creature caught mid-step, mid-swing or
     * mid-animation would keep twitching through that last fraction, every frame).
     */
    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER), index = 2)
    private float rangi$freezePose(float partialTick) {
        if (rangi$current() >= 0.0F) {
            return 1.0F;
        }
        Entity current = RANGI$ENTITY.peek();
        return current instanceof LivingEntity living && (io.github.miguellopesdel.rangi.client.ClientPetrify.isHelpless(living) || io.github.miguellopesdel.rangi.client.ClientBodyDivision.frozen(living)) ? 1.0F : partialTick;
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = RENDERER_RENDER), index = 4)
    private MultiBufferSource rangi$eraseBuffers(MultiBufferSource buffers) {
        float t = rangi$current();
        if (t >= 0.0F) {
            return EraseBuffers.wrap(buffers, t);
        }
        float[] stone = RANGI$STONE.peek();
        MultiBufferSource out = stone != null && stone.length > 0 ? io.github.miguellopesdel.rangi.client.PetrifyBuffers.wrap(buffers, stone) : buffers;
        Entity current = RANGI$ENTITY.peek();
        if (current != null && io.github.miguellopesdel.rangi.client.ClientAuthorities.excluded(current)) {
            out = io.github.miguellopesdel.rangi.client.GhostBuffers.wrap(out, current.tickCount);
        }
        Object[] divided = RANGI$DIVIDED.peek();
        if (divided != null && divided.length == 4) {
            out = io.github.miguellopesdel.rangi.client.DivisionBuffers.wrap(out, (Matrix4f) divided[0], (org.joml.Vector3f) divided[1],
                    (Float) divided[2], (org.joml.Vector3f[]) divided[3]);
        }
        return io.github.miguellopesdel.rangi.client.GripContact.wrap(current, out);
    }

    @Unique
    private static float rangi$current() {
        Float t = RANGI$ERASE.peek();
        return t == null ? -1.0F : t;
    }
}
