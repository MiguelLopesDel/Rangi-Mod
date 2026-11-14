package io.github.miguellopesdel.rangi.impact;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.arms.Ballistics;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.EjectaPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Rocks a great impact throws out: up and away from about the strike, each on its own arc, the slower ones landing
 * near, the fastest far off; where one comes down (in the world that is loaded) it strikes, opening a small crater
 * and striking what is there. Every client is told of them all at once, and flies them the same way itself.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Ejecta {
    /** How fast rocks leave (blocks a tick): some thirty to a hundred and forty metres a second. */
    static final double SLOWEST = 1.5, FASTEST = 7.0;

    private static final class Rock {
        final ServerLevel level;
        Vec3 pos, vel;
        final float size;
        final BlockState state;
        final UUID owner;
        int delay;

        Rock(ServerLevel level, Vec3 pos, Vec3 vel, float size, BlockState state, UUID owner, int delay) {
            this.level = level;
            this.pos = pos;
            this.vel = vel;
            this.size = size;
            this.state = state;
            this.owner = owner;
            this.delay = delay;
        }
    }

    private static final List<Rock> ROCKS = new ArrayList<>();

    private Ejecta() {
    }

    /** Rocks thrown out from a strike there, of what it was made of, from as wide about it as its crater. */
    public static void launch(ServerLevel level, Vec3 at, double energy, double crater, List<BlockState> made, ServerPlayer owner) {
        int n = ImpactPhysics.ejecta(energy);
        var r = level.random;
        EjectaPacket.Rock[] told = new EjectaPacket.Rock[n];
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2, out = Math.sqrt(r.nextDouble()) * crater * 0.4;
            Vec3 from = at.add(Math.cos(a) * out, 2, Math.sin(a) * out);
            // (most leave slowly and land near; a few fly far)
            double speed = SLOWEST + (FASTEST - SLOWEST) * Math.pow(r.nextDouble(), 2);
            double up = Math.toRadians(35 + r.nextDouble() * 30), turn = a + (r.nextDouble() - 0.5) * 0.6;
            Vec3 vel = new Vec3(Math.cos(turn) * Math.cos(up), Math.sin(up), Math.sin(turn) * Math.cos(up)).scale(speed);
            float size = 0.6F + r.nextFloat() * 2.2F;
            BlockState state = made.isEmpty() ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState() : made.get(r.nextInt(made.size()));
            int delay = r.nextInt(40);
            ROCKS.add(new Rock(level, from, vel, size, state, owner == null ? null : owner.getUUID(), delay));
            told[i] = new EjectaPacket.Rock(from, vel, size, Block.getId(state), delay);
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), new EjectaPacket(told));
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || ROCKS.isEmpty()) return;
        for (Iterator<Rock> it = ROCKS.iterator(); it.hasNext(); ) {
            Rock rock = it.next();
            if (rock.level != level) continue;
            if (rock.delay > 0) {
                rock.delay--;
                continue;
            }
            rock.pos = rock.pos.add(rock.vel);
            rock.vel = rock.vel.add(0, -Ballistics.G, 0);
            int x = (int) Math.floor(rock.pos.x), z = (int) Math.floor(rock.pos.z);
            if (rock.pos.y < level.getMinBuildHeight()) {
                it.remove();
                continue;
            }
            if (rock.vel.y > 0) continue;
            if (!level.hasChunk(x >> 4, z >> 4)) {
                it.remove(); // (come down where the world is not loaded: unseen, and nothing there to strike)
                continue;
            }
            if (rock.pos.y <= level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)) {
                land(level, rock);
                it.remove();
            }
        }
    }

    /** A rock come down: a small crater where it struck, what was there struck, and its pieces about. */
    private static void land(ServerLevel level, Rock rock) {
        ServerPlayer owner = rock.owner == null ? null : level.getServer().getPlayerList().getPlayer(rock.owner);
        Vec3 at = rock.pos;
        BlockPos pos = BlockPos.containing(at);
        int radius = Math.max(2, Math.round(rock.size * 2));
        if (owner == null || LimboProtection.allowed(level, pos, owner))
            io.github.miguellopesdel.rangi.firmament.CraterCarver.startImpact(level, pos, radius);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, rock.state), at.x, at.y + 0.5, at.z, 30, radius * 0.5, 0.5, radius * 0.5, 0.3);
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
        level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 1.5F + rock.size, 0.6F);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(radius * 1.5))) {
            if (e == owner) continue;
            double d = e.position().distanceTo(at), near = 1 - Math.min(1, d / (radius * 1.5));
            e.hurt(level.damageSources().fallingBlock(null), (float) (6 + 14 * rock.size * near));
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        ROCKS.clear();
    }
}
