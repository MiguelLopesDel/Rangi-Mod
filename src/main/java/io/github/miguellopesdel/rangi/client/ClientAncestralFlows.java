package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.AncestralAbsorbPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * What an ancestral tree absorbs, made visible: a root grows from the spot toward the seed along a
 * sagging curve, then what it took (the block itself in small pieces, water, lava, or a creature's
 * life) travels along it into the seed, and the root withers back.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientAncestralFlows {
    private static final int LIFE = 50, MAX = 96;
    private static final List<Flow> FLOWS = new ArrayList<>();
    /** Giant foraging roots, per tree: from its trunk's foot to where it feeds, while it feeds. */
    private static final java.util.Map<Long, GiantRoot> ROOTS = new java.util.HashMap<>();

    private record GiantRoot(Vec3 from, Vec3 to, Vec3 bend, long until) {
        Vec3 at(double f) {
            double u = 1 - f;
            var level=Minecraft.getInstance().level;double time=level==null?0:level.getGameTime();
            double sway=Math.sin(time*.045+from.x*.01)*Math.sin(f*Math.PI)*.65;
            return from.scale(u * u).add(bend.scale(2 * u * f)).add(to.scale(f * f)).add(sway,Math.cos(time*.035)*Math.sin(f*Math.PI)*.3,sway*.5);
        }

        net.minecraft.world.phys.AABB box() {
            return new net.minecraft.world.phys.AABB(from, to).minmax(new net.minecraft.world.phys.AABB(bend, bend)).inflate(3);
        }
    }

    public static void root(io.github.miguellopesdel.rangi.network.AncestralRootPacket packet) {
        if (!packet.on()) {
            ROOTS.remove(packet.tree());
            return;
        }
        var level = Minecraft.getInstance().level;
        long now = level == null ? 0 : level.getGameTime();
        // the root arches up out of the ground and dives into the patch it strips
        double arch = Math.min(28, packet.from().distanceTo(packet.to()) * .22);
        Vec3 bend = packet.from().add(packet.to()).scale(.5).add(0, arch, 0);
        ROOTS.put(packet.tree(), new GiantRoot(packet.from(), packet.to(), bend, now + 100));
    }

    private static final class Flow {
        final Vec3 from, to, bend;
        final int kind;
        final BlockState state;
        int age;

        Flow(AncestralAbsorbPacket p) {
            from = p.from();
            to = p.to();
            kind = p.kind();
            state = p.kind() == 0 ? Block.stateById(p.state()) : null;
            // the root sags below the straight line, the more the longer it is
            double sag = Math.min(12, from.distanceTo(to) * .25);
            bend = from.add(to).scale(.5).add(0, -sag, 0);
        }

        /** The space the root sweeps through (to skip it when it is out of view). */
        net.minecraft.world.phys.AABB box() {
            return new net.minecraft.world.phys.AABB(from, to).minmax(new net.minecraft.world.phys.AABB(bend, bend)).inflate(1);
        }

        Vec3 at(double f) {
            double u = 1 - f;
            var level=Minecraft.getInstance().level;double time=level==null?0:level.getGameTime();
            double sway=Math.sin(time*.045+from.x*.01)*Math.sin(f*Math.PI)*.65;
            return from.scale(u * u).add(bend.scale(2 * u * f)).add(to.scale(f * f)).add(sway,Math.cos(time*.035)*Math.sin(f*Math.PI)*.3,sway*.5);
        }
    }

    private ClientAncestralFlows() {
    }

    /** Under an ancestral crown, motes of light drift down out of it around the player. */
    private static void motes() {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.isPaused() || player.tickCount % 2 != 0 || !AncestralClientState.underTree(player.blockPosition())) {
            return;
        }
        var random = player.getRandom();
        for (int i = 0; i < 3; i++) {
            double x = player.getX() + (random.nextDouble() - .5) * 40, z = player.getZ() + (random.nextDouble() - .5) * 40;
            double y = player.getY() + 6 + random.nextDouble() * 22;
            if (!mc.level.getBlockState(net.minecraft.core.BlockPos.containing(x, y, z)).isAir()) {
                continue;
            }
            var type = random.nextInt(3) == 0 ? net.minecraft.core.particles.ParticleTypes.END_ROD
                    : random.nextBoolean() ? net.minecraft.core.particles.ParticleTypes.GLOW : net.minecraft.core.particles.ParticleTypes.SPORE_BLOSSOM_AIR;
            mc.level.addParticle(type, x, y, z, (random.nextDouble() - .5) * .02, -.03 - random.nextDouble() * .03, (random.nextDouble() - .5) * .02);
        }
    }

    public static void accept(AncestralAbsorbPacket packet) {
        if (FLOWS.size() >= MAX) {
            FLOWS.remove(0);
        }
        FLOWS.add(new Flow(packet));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (Minecraft.getInstance().level == null) {
            FLOWS.clear();
            ROOTS.clear();
            return;
        }
        long now = Minecraft.getInstance().level.getGameTime();
        ROOTS.values().removeIf(r -> r.until() < now);
        motes();
        for (Iterator<Flow> it = FLOWS.iterator(); it.hasNext(); ) {
            if (++it.next().age >= LIFE) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        giants(event);
        if (FLOWS.isEmpty()) {
            return;
        }
        // only the roots in view (decided before anything is drawn: the shared buffer must never be
        // left half-built, or the next renderer to use it fails)
        var frustum = event.getFrustum();
        List<Flow> seen = new ArrayList<>();
        for (Flow f : FLOWS) {
            if (frustum == null || frustum.isVisible(f.box())) {
                seen.add(f);
            }
        }
        if (seen.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        float partial = event.getPartialTick();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        // the roots: ribbons facing the camera, growing out, then withering back
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Flow f : seen) {
            double life = (f.age + partial) / LIFE;
            double grown = Math.min(1, life / .3);
            int alpha = (int) (230 * Math.min(1, (1 - life) / .25));
            ribbon(b, m, f, grown, cam, alpha);
        }
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        // what travels along them, once the root has reached the seed's way
        var buffers = mc.renderBuffers().bufferSource();
        for (Flow f : seen) {
            double life = (f.age + partial) / LIFE;
            if (life < .3) {
                continue;
            }
            for (int k = 0; k < 4; k++) {
                double along = (life - .3) / .7 * 1.25 - k * .08;
                if (along < 0 || along > 1) {
                    continue;
                }
                Vec3 p = f.at(along);
                pose.pushPose();
                pose.translate(p.x - .15, p.y - .15, p.z - .15);
                pose.scale(.3F, .3F, .3F);
                if (f.state != null) {
                    mc.getBlockRenderer().renderSingleBlock(f.state, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                } else {
                    cube(pose.last().pose(), buffers, f.kind);
                }
                pose.popPose();
            }
        }
        buffers.endBatch();
        pose.popPose();
    }

    /**
     * The giant roots: a thick arching root with a few lesser strands twined round it, and pulses
     * of amber sap running along it toward the tree.
     */
    private static void giants(RenderLevelStageEvent event) {
        if (ROOTS.isEmpty()) {
            return;
        }
        var frustum = event.getFrustum();
        List<GiantRoot> seen = new ArrayList<>();
        for (GiantRoot r : ROOTS.values()) {
            if (frustum == null || frustum.isVisible(r.box())) {
                seen.add(r);
            }
        }
        if (seen.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float time = Minecraft.getInstance().level.getGameTime() + event.getPartialTick();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (GiantRoot r : seen) {
            int steps = 48;
            for (int strand = 0; strand < 4; strand++) {
                double width = strand == 0 ? 1.6 : .45;
                double twist = strand * Math.PI * 2 / 3;
                Vec3 prev = strandPoint(r, 0, strand, twist, time);
                for (int i = 1; i <= steps; i++) {
                    double f = i / (double) steps;
                    Vec3 next = strandPoint(r, f, strand, twist, time);
                    Vec3 side = next.subtract(prev).cross(prev.subtract(cam)).normalize().scale(width * (1.15 - .55 * f));
                    // bark, lit by pulses of sap that run toward the tree
                    double pulse = Math.pow(Math.max(0, Math.sin((f * 6 + time * .12) * Math.PI)), 12);
                    float red = (float) (.28 + .7 * pulse), green = (float) (.18 + .45 * pulse), blue = (float) (.10 + .08 * pulse);
                    quad(b, m, prev, next, side, red, green, blue, 1F);
                    prev = next;
                }
            }
        }
        BufferUploader.drawWithShader(b.end());
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        pose.popPose();
    }

    /** A point of one strand: the main root, or a lesser one twining round it. */
    private static Vec3 strandPoint(GiantRoot r, double f, int strand, double twist, float time) {
        Vec3 p = r.at(1 - f); // drawn from the patch back to the tree, so the sap runs toward it
        if (strand == 0) {
            return p;
        }
        double a = f * 18 + twist + time * .01;
        return p.add(Math.cos(a) * 1.4, Math.sin(a) * 1.4, Math.sin(a + 1) * 1.4);
    }

    private static void quad(BufferBuilder b, Matrix4f m, Vec3 prev, Vec3 next, Vec3 side, float r, float g, float bl, float a) {
        b.vertex(m, (float) (prev.x - side.x), (float) (prev.y - side.y), (float) (prev.z - side.z)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (prev.x + side.x), (float) (prev.y + side.y), (float) (prev.z + side.z)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (next.x + side.x), (float) (next.y + side.y), (float) (next.z + side.z)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (next.x - side.x), (float) (next.y - side.y), (float) (next.z - side.z)).color(r, g, bl, a).endVertex();
    }

    private static void ribbon(BufferBuilder b, Matrix4f m, Flow f, double grown, Vec3 cam, int alpha) {
        int steps = 20;
        Vec3 prev = f.at(0);
        for (int i = 1; i <= steps; i++) {
            double t = grown * i / steps;
            Vec3 next = f.at(t);
            Vec3 dir = next.subtract(prev);
            Vec3 side = dir.cross(prev.subtract(cam)).normalize().scale(.09 + .05 * (1 - t)); // thicker near the spot it reached for
            float r = 70 / 255F, g = 44 / 255F, bl = 26 / 255F, a = alpha / 255F;
            b.vertex(m, (float) (prev.x - side.x), (float) (prev.y - side.y), (float) (prev.z - side.z)).color(r, g, bl, a).endVertex();
            b.vertex(m, (float) (prev.x + side.x), (float) (prev.y + side.y), (float) (prev.z + side.z)).color(r, g, bl, a).endVertex();
            b.vertex(m, (float) (next.x + side.x), (float) (next.y + side.y), (float) (next.z + side.z)).color(r, g, bl, a).endVertex();
            b.vertex(m, (float) (next.x - side.x), (float) (next.y - side.y), (float) (next.z - side.z)).color(r, g, bl, a).endVertex();
            prev = next;
        }
    }

    /** Water, lava or life: a small glowing cube of its colour. */
    private static void cube(Matrix4f m, net.minecraft.client.renderer.MultiBufferSource buffers, int kind) {
        int color = kind == 1 ? 0x3A6BFF : kind == 2 ? 0xFF6A10 : 0xC0102A;
        float r = (color >> 16 & 255) / 255F, g = (color >> 8 & 255) / 255F, bl = (color & 255) / 255F;
        var v = buffers.getBuffer(net.minecraft.client.renderer.RenderType.debugQuads());
        float[][] faces = {
                {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1}, {0, 1, 0, 0, 1, 1, 1, 1, 1, 1, 1, 0},
                {0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 0, 0}, {0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1},
                {0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 0}, {1, 0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1}};
        for (float[] f : faces) {
            for (int i = 0; i < 12; i += 3) {
                v.vertex(m, f[i], f[i + 1], f[i + 2]).color(r, g, bl, .9F).endVertex();
            }
        }
    }
}
