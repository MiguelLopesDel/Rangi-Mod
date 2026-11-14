package io.github.miguellopesdel.rangi.impact;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.ImpactPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * What a great impact does to the world about it, past its crater: the air it drives out goes out as a wall at
 * the speed of sound, and where it passes, what lives is struck and thrown by how hard it still is there, and
 * what is frail gives (glass shatters, leaves are stripped, plants flattened, torches and snow blown off, fires
 * blown out), as far as it has the strength for. What is seen and heard of it (the flash, the shaking that
 * comes first through the ground, the boom when the air reaches one) each client works out for itself.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Impacts {
    /** Whether great impacts break frail blocks far about (a world's own rule). */
    public static final GameRules.Key<GameRules.BooleanValue> BREAKS =
            GameRules.register("rangiImpactBreaksBlocks", GameRules.Category.MISC, GameRules.BooleanValue.create(true));
    /** Below this (psi) a passing blast does nothing at all; glass gives from this; the rest that is frail from this. */
    static final double FELT = 0.3, GLASS = 1, FRAIL = 3;
    /** Chunks looked through for frail blocks a tick, at most (the rest wait their turn). */
    private static final int CHUNKS_PER_TICK = 24;

    /** Called at start up, so that the rule is known before any world is. */
    public static void init() {
    }

    private static final class Blast {
        final ServerLevel level;
        final Vec3 at;
        final double energy, reach, dusty, dustTime, over;
        final long start;
        final UUID owner;
        double passed;
        final ArrayDeque<long[]> chunks = new ArrayDeque<>();

        Blast(ServerLevel level, Vec3 at, double energy, UUID owner) {
            this.level = level;
            this.at = at;
            this.energy = energy;
            this.reach = ImpactPhysics.reach(energy, FELT);
            this.dusty = ImpactPhysics.dusty(energy);
            this.dustTime = ImpactPhysics.dustTime(energy);
            // (over once the front has gone as far as it is felt and the air behind it has settled, and the dust)
            this.over = Math.max(reach / ImpactPhysics.SOUND + 3 * ImpactPhysics.outward(energy, reach), dustTime);
            this.start = level.getGameTime();
            this.owner = owner;
        }
    }

    private static final List<Blast> BLASTS = new ArrayList<>();

    private Impacts() {
    }

    /**
     * Something struck the ground there with so much energy (J), opening a crater so wide, made of these: its blast
     * goes out, rocks are thrown out of it, its dust goes up to darken the sky about it for days; every client told.
     */
    public static void begin(ServerLevel level, Vec3 at, double energy, double crater, List<BlockState> made, ServerPlayer owner) {
        if (energy <= 0) return;
        Ejecta.launch(level, at, energy, crater, made, owner);
        Climate.add(level, at, energy);
        BLASTS.add(new Blast(level, at, energy, owner == null ? null : owner.getUUID()));
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), new ImpactPacket(at, energy, level.getGameTime()));
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || BLASTS.isEmpty()) return;
        for (Iterator<Blast> it = BLASTS.iterator(); it.hasNext(); ) {
            Blast b = it.next();
            if (b.level != level) continue;
            double now = Math.min(b.reach, (level.getGameTime() - b.start) * ImpactPhysics.SOUND);
            if (now > b.passed) {
                strike(level, b, b.passed, now);
                band(b, b.passed, now);
                b.passed = now;
            }
            frail(level, b);
            linger(level, b, level.getGameTime() - b.start);
            if (b.passed >= b.reach && b.chunks.isEmpty() && level.getGameTime() - b.start > b.over) it.remove();
        }
    }

    /** What lives between the two distances is struck and thrown, as hard as the blast still is there. */
    private static void strike(ServerLevel level, Blast b, double from, double to) {
        ServerPlayer owner = b.owner == null ? null : level.getServer().getPlayerList().getPlayer(b.owner);
        // (a copy: what is struck may die, drop things or be thrown elsewhere, and the world's own list must not
        // change under the walk through it)
        List<Entity> all = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e != null) all.add(e);
        for (Entity e : all) {
            if (e == null || !e.isAlive() || e == owner || e.isSpectator()) continue;
            Vec3 off = e.position().subtract(b.at);
            double d = off.length();
            if (d <= from || d > to) continue;
            double p = ImpactPhysics.overpressure(b.energy, d);
            if (p < FELT) continue;
            Vec3 away = d < 1e-3 ? new Vec3(0, 1, 0) : new Vec3(off.x / d, 0, off.z / d);
            double push = Math.min(4.0, p * 0.12);
            e.setDeltaMovement(e.getDeltaMovement().add(away.scale(push)).add(0, Math.min(1.5, push * 0.35), 0));
            e.hurtMarked = true;
            if (e instanceof LivingEntity living && p > 1) {
                living.invulnerableTime = 0;
                living.hurt(level.damageSources().explosion(null, owner), (float) Math.min(400, (p - 1) * 3));
            }
        }
    }

    /**
     * What the blast goes on doing after its front: where it has passed, the air goes on driving outward a few
     * seconds (a gale that drags and strikes), then comes back the other way, weaker, twice as long; and about the
     * strike, the dust and falling debris lie thick a long while (choking, struck by what falls), the air drawn in
     * toward the column rising there. Whoever comes in later still meets whatever is still going on where they are.
     */
    private static void linger(ServerLevel level, Blast b, long t) {
        if (t < 2) return;
        ServerPlayer owner = b.owner == null ? null : level.getServer().getPlayerList().getPlayer(b.owner);
        double front = t * ImpactPhysics.SOUND;
        boolean dusty = t < b.dustTime;
        List<Entity> all = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e != null) all.add(e);
        for (Entity e : all) {
            if (!e.isAlive() || e == owner || e.isSpectator() || e instanceof net.minecraft.world.entity.player.Player pl && pl.isCreative()) continue;
            Vec3 off = e.position().subtract(b.at);
            double d = Math.hypot(off.x, off.z);
            if (d > Math.min(front, b.reach)) continue;
            Vec3 away = d < 1e-3 ? new Vec3(1, 0, 0) : new Vec3(off.x / d, 0, off.z / d);
            double since = t - d / ImpactPhysics.SOUND, out = ImpactPhysics.outward(b.energy, d);
            double gale = ImpactPhysics.wind(b.energy, d) / 20; // (blocks a tick)
            Vec3 blow = Vec3.ZERO;
            if (since > 1 && since < out) { // the air still driving outward, dying away
                double left = 1 - since / out;
                blow = away.scale(Math.min(2.5, gale * 0.08) * left * left);
                if (e instanceof LivingEntity living && t % 10 == 0 && gale > 2)
                    living.hurt(level.damageSources().explosion(null, owner), (float) Math.min(20, gale * 0.4 * left));
            } else if (since >= out && since < out * 3) { // and coming back, weaker
                double left = 1 - (since - out) / (out * 2);
                blow = away.scale(-Math.min(0.6, gale * 0.02) * left);
            }
            if (dusty && d < b.dusty) {
                double thick = 1 - t / b.dustTime;
                // drawn in toward the column rising over the strike
                blow = blow.add(away.scale(-0.04 * thick));
                if (e instanceof LivingEntity living && t % 20 == 0) {
                    living.hurt(level.damageSources().inWall(), (float) (1 + 2 * thick)); // (choking on it)
                    if (level.random.nextFloat() < 0.15F * thick) // (struck by what falls)
                        living.hurt(level.damageSources().fallingBlock(null), (float) (4 + 8 * level.random.nextFloat()));
                }
            }
            if (blow.lengthSqr() > 1e-6) {
                e.setDeltaMovement(e.getDeltaMovement().scale(0.8).add(blow));
                e.hurtMarked = true;
            }
        }
    }

    /**
     * The chunks the blast front has just reached (only as far as it can still break glass), to be looked through
     * for what is frail, if the world allows it: found along the ring it swept, not over all the square about it.
     */
    private static void band(Blast b, double from, double to) {
        if (!b.level.getGameRules().getBoolean(BREAKS)) return;
        double glass = ImpactPhysics.reach(b.energy, GLASS);
        if (from >= glass) return;
        to = Math.min(to, glass);
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (double r = Math.max(0, from); r <= to + 8; r += 8) {
            double step = Math.min(Math.PI / 4, 8 / Math.max(8, r));
            for (double a = 0; a < Math.PI * 2; a += step) {
                int x = (int) Math.floor(b.at.x + Math.cos(a) * r) >> 4, z = (int) Math.floor(b.at.z + Math.sin(a) * r) >> 4;
                long key = ChunkPos.asLong(x, z);
                if (!seen.add(key) || b.level.getChunkSource().getChunkNow(x, z) == null) continue;
                double mx = (x << 4) + 8 - b.at.x, mz = (z << 4) + 8 - b.at.z;
                b.chunks.add(new long[]{key, (long) Math.sqrt(mx * mx + mz * mz)});
            }
        }
    }

    /** Some of the chunks waiting: what is frail in them given way, as the blast is there. */
    private static void frail(ServerLevel level, Blast b) {
        ServerPlayer owner = b.owner == null ? null : level.getServer().getPlayerList().getPlayer(b.owner);
        for (int n = 0; n < CHUNKS_PER_TICK && !b.chunks.isEmpty(); n++) {
            long[] next = b.chunks.poll();
            ChunkPos pos = new ChunkPos(next[0]);
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue; // (not loaded: nothing there to break)
            double p = ImpactPhysics.overpressure(b.energy, next[1]);
            BlockPos middle = pos.getMiddleBlockPosition(level.getSeaLevel());
            if (owner != null && !LimboProtection.allowed(level, middle, owner)) continue;
            LevelChunkSection[] sections = chunk.getSections();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection s = sections[i];
                if (s == null || s.hasOnlyAir() || !s.maybeHas(st -> gives(st, p))) continue;
                int bottom = chunk.getSectionYFromSectionIndex(i) << 4;
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        for (int x = 0; x < 16; x++) {
                            BlockState st = s.getBlockState(x, y, z);
                            if (!gives(st, p)) continue;
                            at.set(pos.getMinBlockX() + x, bottom + y, pos.getMinBlockZ() + z);
                            if (level.random.nextInt(6) == 0) level.levelEvent(2001, at, Block.getId(st));
                            level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
                        }
            }
        }
    }

    /** Whether a block gives way to a blast this hard (psi). */
    static boolean gives(BlockState s, double psi) {
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (psi >= GLASS && (s.is(net.minecraftforge.common.Tags.Blocks.GLASS) || s.is(net.minecraftforge.common.Tags.Blocks.GLASS_PANES))) return true;
        if (psi < FRAIL) return false;
        return s.is(BlockTags.LEAVES) || s.is(BlockTags.FLOWERS) || s.getBlock() instanceof TorchBlock || s.getBlock() instanceof SnowLayerBlock
                || s.getBlock() instanceof BaseFireBlock || s.is(BlockTags.REPLACEABLE_BY_TREES) && !s.is(BlockTags.LEAVES);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        BLASTS.clear();
    }
}
