package io.github.miguellopesdel.rangi.impact;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.ImpactPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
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
    /**
     * From this (psi) the blast tears away all that stands on the ground (trees, buildings) and peels the ground
     * itself, the more layers the harder; from this, what is left there catches fire.
     */
    static final double STRIP = 15, BURN = 60;
    /** Torn-off blocks thrown flying a tick, at most; and at most in the air at once. */
    private static final int THROWN_PER_TICK = 40, THROWN_MOST = 600;
    private static final List<net.minecraft.world.entity.item.FallingBlockEntity> THROWN = new ArrayList<>();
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
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), new ImpactPacket(at, energy, crater, level.getGameTime()));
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
        List<LevelChunk> torn = new ArrayList<>();
        List<BlockPos> thrownAt = new ArrayList<>();
        List<BlockState> thrown = new ArrayList<>();
        List<BlockPos> burning = new ArrayList<>();
        for (int n = 0; n < CHUNKS_PER_TICK && !b.chunks.isEmpty(); n++) {
            long[] next = b.chunks.poll();
            ChunkPos pos = new ChunkPos(next[0]);
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) continue; // (not loaded: nothing there to break)
            double p = ImpactPhysics.overpressure(b.energy, next[1]);
            BlockPos middle = pos.getMiddleBlockPosition(level.getSeaLevel());
            if (owner != null && !LimboProtection.allowed(level, middle, owner)) continue;
            if (owner != null && !level.mayInteract(owner, middle)) continue;
            // nearest it, hard enough to tear the land bare: what stands there torn off first (worth more work)
            if (ImpactPhysics.overpressure(b.energy, Math.max(0, next[1] - 12)) >= STRIP) {
                if (strip(level, chunk, b, thrownAt, thrown, burning)) torn.add(chunk);
                n += 2;
            }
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
        io.github.miguellopesdel.rangi.firmament.CraterCarver.relightAndResend(level, torn);
        // what was torn off, flung out along the blast (to come down as a litter of debris about)
        THROWN.removeIf(e -> e.isRemoved());
        for (int i = 0; i < thrownAt.size() && THROWN.size() < THROWN_MOST; i++) {
            BlockPos at = thrownAt.get(i);
            var e = net.minecraft.world.entity.item.FallingBlockEntity.fall(level, at, thrown.get(i));
            e.dropItem = false;
            Vec3 off = Vec3.atCenterOf(at).subtract(b.at);
            double d = Math.max(1, Math.hypot(off.x, off.z));
            double p = ImpactPhysics.overpressure(b.energy, d), push = Math.min(3.0, 0.4 + p / 40);
            e.setDeltaMovement(off.x / d * push, 0.3 + level.random.nextDouble() * Math.min(1.5, p / 60), off.z / d * push);
            e.hurtMarked = true;
            THROWN.add(e);
        }
        // and where it was hottest, what is left burns
        for (BlockPos at : burning)
            if (level.getBlockState(at).isAir() && net.minecraft.world.level.block.BaseFireBlock.canBePlacedAt(level, at, net.minecraft.core.Direction.UP))
                level.setBlock(at, net.minecraft.world.level.block.BaseFireBlock.getState(level, at), 11);
    }

    /**
     * The land laid bare by the blast in a chunk, column by column, as hard as it is there: whatever stands on the
     * ground torn away to the ground (trees, buildings, all of it), and the ground itself peeled by as many layers
     * as the blast has the strength for; water and what cannot be broken stop it, as does anything holding things
     * (left as it is). Written straight into the chunk (it is far too much to do block by block); some of it kept
     * to be thrown flying, and where the blast was fiercest, places to set burning. True if anything changed.
     */
    private static boolean strip(ServerLevel level, LevelChunk chunk, Blast b, List<BlockPos> thrownAt, List<BlockState> thrown, List<BlockPos> burning) {
        LevelChunkSection[] sections = chunk.getSections();
        ChunkPos pos = chunk.getPos();
        int minY = level.getMinBuildHeight();
        boolean changed = false;
        var air = Blocks.AIR.defaultBlockState();
        var random = level.random;
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                int wx = pos.getMinBlockX() + x, wz = pos.getMinBlockZ() + z;
                double d = Math.hypot(wx + 0.5 - b.at.x, wz + 0.5 - b.at.z), p = ImpactPhysics.overpressure(b.energy, d);
                if (p < STRIP) continue;
                int layers = (int) Mth.clamp(1 + 1.5 * Math.log(p / STRIP) / Math.log(2), 1, 12), peeled = 0;
                int top = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                int y = top;
                for (; y >= minY && top - y < 96; y--) {
                    int index = chunk.getSectionIndex(y);
                    if (index < 0 || index >= sections.length) break;
                    LevelChunkSection s = sections[index];
                    if (s == null || s.hasOnlyAir()) continue;
                    BlockState st = s.getBlockState(x, y & 15, z);
                    if (st.isAir()) continue;
                    if (!st.getFluidState().isEmpty() || st.hasBlockEntity() || st.getBlock().defaultDestroyTime() < 0) break;
                    if (ground(st)) {
                        if (peeled >= layers) break;
                        peeled++;
                    }
                    s.setBlockState(x, y & 15, z, air, false);
                    changed = true;
                    if (thrownAt.size() < THROWN_PER_TICK && random.nextInt(14) == 0) {
                        thrownAt.add(new BlockPos(wx, y, wz));
                        thrown.add(st);
                    }
                }
                if (p >= BURN && random.nextInt(18) == 0) burning.add(new BlockPos(wx, y + 1, wz));
            }
        return changed;
    }

    /** Whether a block is of the ground itself (earth, stone, sand, gravel, snow) rather than something standing on it. */
    static boolean ground(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER) || s.is(BlockTags.SAND)
                || s.is(net.minecraftforge.common.Tags.Blocks.GRAVEL) || s.is(net.minecraftforge.common.Tags.Blocks.SANDSTONE)
                || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CLAY) || s.is(Blocks.MUD) || s.is(Blocks.DEEPSLATE);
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
        THROWN.clear();
    }
}
