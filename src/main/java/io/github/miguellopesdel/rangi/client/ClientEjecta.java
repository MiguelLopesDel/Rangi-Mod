package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.arms.Ballistics;
import io.github.miguellopesdel.rangi.network.EjectaPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The rocks a great impact throws out, as this client sees them: flown the very way the server flies them, each a
 * tumbling block trailing dust, until it comes down.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientEjecta {
    private static final class Rock {
        Vec3 pos, prev, vel;
        final float size, spin;
        final BlockState state;
        int delay, age;

        Rock(EjectaPacket.Rock r, float spin) {
            pos = prev = r.from();
            vel = r.vel();
            size = r.size();
            state = Block.stateById(r.state());
            delay = r.delay();
            this.spin = spin;
        }
    }

    private static final List<Rock> ROCKS = new ArrayList<>();
    private static Object world;

    private ClientEjecta() {
    }

    /** For the debug screen: how many rocks are in the air. */
    static int flying() {
        return ROCKS.size();
    }

    public static void accept(EjectaPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) {
            ROCKS.clear();
            world = mc.level;
        }
        for (EjectaPacket.Rock r : packet.rocks()) ROCKS.add(new Rock(r, (float) (Math.random() * 0.4 + 0.1)));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ROCKS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || world != mc.level) {
            ROCKS.clear();
            return;
        }
        for (Iterator<Rock> it = ROCKS.iterator(); it.hasNext(); ) {
            Rock r = it.next();
            if (r.delay > 0) {
                r.delay--;
                continue;
            }
            r.prev = r.pos;
            r.pos = r.pos.add(r.vel);
            r.vel = r.vel.add(0, -Ballistics.G, 0);
            r.age++;
            mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, r.pos.x, r.pos.y, r.pos.z, 0, 0.01, 0);
            if (r.age % 3 == 0) mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, r.state), r.pos.x, r.pos.y, r.pos.z, 0, 0, 0);
            int x = (int) Math.floor(r.pos.x), z = (int) Math.floor(r.pos.z);
            boolean down = r.vel.y < 0 && (r.pos.y < mc.level.getMinBuildHeight()
                    || !mc.level.hasChunk(x >> 4, z >> 4) && r.age > 600
                    || mc.level.hasChunk(x >> 4, z >> 4) && r.pos.y <= mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z));
            if (down) it.remove();
        }
    }

    /** Each rock in flight, a block tumbling as big as it is. */
    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || ROCKS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick();
        var buffers = mc.renderBuffers().bufferSource();
        var blocks = mc.getBlockRenderer();
        for (Rock r : ROCKS) {
            if (r.delay > 0) continue;
            Vec3 p = r.prev.lerp(r.pos, partial);
            if (p.distanceToSqr(cam) > 512 * 512) continue;
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
            float turn = (r.age + partial) * r.spin;
            pose.pushPose();
            pose.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            pose.mulPose(Axis.YP.rotation(turn));
            pose.mulPose(Axis.XP.rotation(turn * 0.7F));
            pose.scale(r.size, r.size, r.size);
            pose.translate(-0.5, -0.5, -0.5);
            blocks.renderSingleBlock(r.state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        buffers.endBatch();
    }
}
