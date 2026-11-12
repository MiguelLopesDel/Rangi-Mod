package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Lumps of what a crushed piece was made of, thrown out of it as it gives: little blocks of it (drawn as the
 * block itself is, made small), flying out the way they are squeezed out, tumbling, falling, striking the
 * ground and bouncing, sliding to rest there and crumbling away. Only seen (nothing in the world): the
 * crushing, felt. A few hundred at most at once, the oldest giving way to the new.
 */
final class CrushDebris {
    /** The most at once; how long one lasts at most (ticks); how fast things fall (blocks a second, each second). */
    private static final int MOST = 320, LIFE = 70;
    private static final double GRAVITY = 26, DRAG = 0.6;

    private static final class Lump {
        final BlockState state;
        double x, y, z, vx, vy, vz;
        float ax, ay, az, wx, wy, wz;
        final float size;
        final int life;
        double age;
        boolean resting;

        Lump(BlockState state, Vec3 at, Vec3 v, float size, int life, Random r) {
            this.state = state;
            x = at.x;
            y = at.y;
            z = at.z;
            vx = v.x;
            vy = v.y;
            vz = v.z;
            this.size = size;
            this.life = life;
            ax = r.nextFloat() * 360;
            ay = r.nextFloat() * 360;
            az = r.nextFloat() * 360;
            wx = (r.nextFloat() - 0.5F) * 900;
            wy = (r.nextFloat() - 0.5F) * 900;
            wz = (r.nextFloat() - 0.5F) * 900;
        }
    }

    private static final List<Lump> LUMPS = new ArrayList<>();
    private static final Random RANDOM = new Random();
    private static long last = -1;
    private static Object world;

    private CrushDebris() {
    }

    /** A lump of a block, thrown from where it was (blocks a second, as it flies off). */
    static void throwOff(BlockState state, Vec3 at, Vec3 velocity, float size) {
        if (state.isAir()) return;
        if (LUMPS.size() >= MOST) LUMPS.remove(0);
        LUMPS.add(new Lump(state, at, velocity, size, (int) (LIFE * (0.6 + 0.4 * RANDOM.nextDouble())), RANDOM));
    }

    static Random random() {
        return RANDOM;
    }

    /** Moved on as far as the time since they were last drawn, and drawn. */
    static void render(PoseStack pose, Camera camera) {
        var mc = Minecraft.getInstance();
        if (mc.level != world) {
            world = mc.level;
            LUMPS.clear();
        }
        if (LUMPS.isEmpty() || mc.level == null) {
            last = -1;
            return;
        }
        long now = net.minecraft.Util.getMillis();
        double dt = last < 0 ? 0 : Math.min(0.1, (now - last) / 1000.0);
        last = now;
        if (mc.isPaused()) dt = 0;
        Vec3 cam = camera.getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        var dispatcher = mc.getBlockRenderer();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Iterator<Lump> it = LUMPS.iterator(); it.hasNext(); ) {
            Lump l = it.next();
            l.age += dt * 20;
            if (l.age > l.life) {
                it.remove();
                continue;
            }
            if (!l.resting && dt > 0) step(l, dt, mc.level, at);
            // crumbling away at the last
            float left = (float) Math.min(1, (l.life - l.age) / 12.0);
            float s = l.size * left;
            if (s <= 0.01F || cam.distanceToSqr(l.x, l.y, l.z) > 160 * 160) continue;
            pose.pushPose();
            pose.translate(l.x - cam.x, l.y - cam.y, l.z - cam.z);
            pose.mulPose(Axis.XP.rotationDegrees(l.ax));
            pose.mulPose(Axis.YP.rotationDegrees(l.ay));
            pose.mulPose(Axis.ZP.rotationDegrees(l.az));
            pose.scale(s, s, s);
            pose.translate(-0.5, -0.5, -0.5);
            at.set(l.x, l.y, l.z);
            int light = LevelRenderer.getLightColor(mc.level, at);
            try {
                dispatcher.renderSingleBlock(l.state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            } catch (RuntimeException odd) {
                it.remove(); // (a block that will not be drawn so)
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** Flown on so long: falling, held back by the air a little, turning; striking the ground, bouncing, sliding to rest. */
    private static void step(Lump l, double dt, net.minecraft.world.level.Level level, BlockPos.MutableBlockPos at) {
        l.vy -= GRAVITY * dt;
        double drag = Math.exp(-DRAG * dt);
        l.vx *= drag;
        l.vz *= drag;
        double nx = l.x + l.vx * dt, ny = l.y + l.vy * dt, nz = l.z + l.vz * dt;
        double half = l.size * 0.5;
        at.set(nx, ny - half, nz);
        if (l.vy < 0 && solid(level, at)) {
            // on the ground: bounced back up a little, slowed, turning less
            ny = at.getY() + 1 + half;
            l.vy = -l.vy * 0.32;
            l.vx *= 0.55;
            l.vz *= 0.55;
            l.wx *= 0.5;
            l.wy *= 0.5;
            l.wz *= 0.5;
            if (Math.abs(l.vy) < 1.2 && l.vx * l.vx + l.vz * l.vz < 0.5) {
                l.resting = true;
                l.vy = 0;
                // (lying flat as it settles)
                l.ax = Math.round(l.ax / 90) * 90F;
                l.az = Math.round(l.az / 90) * 90F;
            }
        } else {
            at.set(nx, ny, nz);
            if (solid(level, at)) {
                // into a wall: turned back off it
                l.vx = -l.vx * 0.3;
                l.vz = -l.vz * 0.3;
                nx = l.x;
                nz = l.z;
            }
        }
        l.x = nx;
        l.y = ny;
        l.z = nz;
        l.ax += l.wx * dt;
        l.ay += l.wy * dt;
        l.az += l.wz * dt;
    }

    private static boolean solid(net.minecraft.world.level.Level level, BlockPos at) {
        BlockState s = level.getBlockState(at);
        return !s.isAir() && !s.getCollisionShape(level, at).isEmpty();
    }
}
