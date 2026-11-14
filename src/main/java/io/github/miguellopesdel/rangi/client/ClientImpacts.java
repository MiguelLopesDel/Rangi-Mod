package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.network.UprootImpactPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * What a thrown mass striking the ground looks like: no fire (it is rock, not a star), but earth and stone
 * thrown up in a curtain from where it struck; a wave of dust racing out over the ground, following the
 * lie of the land, as wide as the blast; a column of dust rising and hanging over it; and the ground
 * shaking where the wave passes (however far off one is, when it gets there).
 */
public final class ClientImpacts {
    private static final class Impact {
        final Vec3 at;
        final float radius;
        final BlockState[] states;
        final int span;
        int age;
        boolean felt;

        Impact(Vec3 at, float radius, BlockState[] states) {
            this.at = at;
            this.radius = radius;
            this.states = states;
            // the wave crosses the blast in some seconds, longer the wider it is
            this.span = (int) Mth.clamp(radius / 12, 16, 80);
        }
    }

    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static boolean listening;

    private ClientImpacts() {
    }

    public static void accept(UprootImpactPacket packet) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(ClientImpacts::tick);
        }
        BlockState[] states = new BlockState[Math.max(1, packet.states().length)];
        states[0] = Blocks.DIRT.defaultBlockState();
        for (int i = 0; i < packet.states().length; i++) states[i] = Block.stateById(packet.states()[i]);
        IMPACTS.add(new Impact(packet.at(), packet.radius(), states));
    }

    /** The strikes of a world left behind with it. */
    public static void forget() {
        IMPACTS.clear();
    }

    private static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) {
            if (mc.level == null) IMPACTS.clear();
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        RandomSource r = mc.level.random;
        IMPACTS.removeIf(i -> i.age > i.span + 100);
        for (Impact i : IMPACTS) {
            int t = i.age++;
            // the curtain of earth and stone thrown up where it struck
            if (t < 12) {
                int n = (int) Mth.clamp(i.radius * 0.6, 40, 260);
                for (int k = 0; k < n; k++) {
                    double a = r.nextDouble() * Mth.TWO_PI, d = r.nextDouble() * i.radius * 0.2;
                    double out = 0.6 + r.nextDouble() * Math.min(4, i.radius / 60), up = 1.2 + r.nextDouble() * Math.min(6, 1 + i.radius / 50);
                    BlockState s = i.states[r.nextInt(i.states.length)];
                    mc.level.addAlwaysVisibleParticle(new BlockParticleOption(ParticleTypes.BLOCK, s), true,
                            i.at.x + Math.cos(a) * d, i.at.y + 1, i.at.z + Math.sin(a) * d, Math.cos(a) * out, up, Math.sin(a) * out);
                }
            }
            // the wave of dust racing out over the ground
            if (t <= i.span) {
                double f = t / (double) i.span, front = i.radius * (1 - (1 - f) * (1 - f));
                int n = (int) Mth.clamp(front / 3, 16, 180);
                for (int k = 0; k < n; k++) {
                    double a = (k + r.nextDouble()) * Mth.TWO_PI / n;
                    double x = i.at.x + Math.cos(a) * front, z = i.at.z + Math.sin(a) * front;
                    int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
                    double y = Math.max(ground, mc.level.getMinBuildHeight()) + 0.5;
                    mc.level.addAlwaysVisibleParticle(ParticleTypes.EXPLOSION, true, x, y + r.nextDouble() * 2, z, 0, 0, 0);
                    mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z,
                            Math.cos(a) * 0.25, 0.02 + r.nextDouble() * 0.05, Math.sin(a) * 0.25);
                    if (k % 3 == 0) mc.level.addAlwaysVisibleParticle(new BlockParticleOption(ParticleTypes.BLOCK, i.states[r.nextInt(i.states.length)]), true,
                            x, y + 0.5, z, Math.cos(a) * 0.5, 0.6 + r.nextDouble() * 0.8, Math.sin(a) * 0.5);
                }
                // felt where it passes (the eye shakes when the wave gets to it, however far off)
                double d = Math.hypot(eye.x - i.at.x, eye.z - i.at.z);
                if (!i.felt && d <= front + 4) {
                    i.felt = true;
                    float strength = (float) Mth.clamp(i.radius / 120 * (1 - 0.6 * d / Math.max(1, i.radius * 1.6)), 0.3, 3.0);
                    ClientShake.kick(eye, strength);
                }
            }
            // the column of dust rising over where it struck, and hanging there
            if (t < i.span + 80 && t % 2 == 0) {
                int n = (int) Mth.clamp(i.radius / 15, 4, 40);
                double spread = i.radius * 0.12;
                for (int k = 0; k < n; k++)
                    mc.level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true,
                            i.at.x + (r.nextDouble() - 0.5) * spread * 2, i.at.y + r.nextDouble() * 6, i.at.z + (r.nextDouble() - 0.5) * spread * 2,
                            0, 0.08 + r.nextDouble() * 0.12, 0);
            }
        }
    }
}
