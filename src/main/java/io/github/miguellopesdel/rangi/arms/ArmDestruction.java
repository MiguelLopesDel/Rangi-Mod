package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Bounded server-thread carving. Jobs retain section cursors, never millions of block positions. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class ArmDestruction {
    private static final ArrayDeque<Job> JOBS = new ArrayDeque<>();
    private static final int MAX_JOBS = 16, CELL_BUDGET = 24576, BREAK_BUDGET = 2048;
    private static final long TIME_BUDGET = 4_000_000L;
    private ArmDestruction() { }

    public static boolean start(ServerPlayer player, ArmShape shape) {
        // (a fist is quick: a few may still be cutting their way while the next flies; a sweep, one at a time)
        long own = JOBS.stream().filter(j -> j.owner.equals(player.getUUID())).count();
        if (JOBS.size() >= MAX_JOBS || own >= (shape.mode() == 0 ? 3 : 1)) return false;
        JOBS.add(new Job(player, shape));
        return true;
    }
    public static void cancel(UUID owner) { JOBS.removeIf(j -> j.owner.equals(owner)); }
    public static void clear() { JOBS.clear(); }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || JOBS.isEmpty()) return;
        long deadline = System.nanoTime() + TIME_BUDGET;
        int cells = CELL_BUDGET, breaks = BREAK_BUDGET, turns = JOBS.size();
        // Round robin: one player's large cut cannot starve everybody else's attack.
        while (turns-- > 0 && cells > 0 && breaks > 0 && System.nanoTime() < deadline) {
            Job job = JOBS.removeFirst();
            ServerPlayer player = job.level.getServer().getPlayerList().getPlayer(job.owner);
            if (player == null || player.serverLevel() != job.level || !player.isAlive()
                    || !RangiPowers.can(player, RangiAbility.ARMS)) continue;
            job.entities(player);
            int[] spent = job.carve(player, Math.min(cells, 8192), Math.min(breaks, 1024), deadline);
            cells -= spent[0]; breaks -= spent[1];
            if (job.section < job.sections.size() || job.age() < job.shape.duration()) JOBS.addLast(job);
        }
    }

    private static final class Job {
        final UUID owner;
        final ServerLevel level;
        final ArmShape shape;
        final long started;
        final ArrayList<SectionPos> sections = new ArrayList<>();
        final Set<UUID> hit = new HashSet<>();
        int section, cell;

        Job(ServerPlayer player, ArmShape shape) {
            owner = player.getUUID(); level = player.serverLevel(); this.shape = shape;
            started = level.getGameTime();
            AABB bounds = shape.bounds();
            int minY = Math.max(level.getMinSection(), Mth.floor(bounds.minY) >> 4);
            int maxY = Math.min(level.getMaxSection() - 1, Mth.floor(bounds.maxY) >> 4);
            for (int x = Mth.floor(bounds.minX) >> 4; x <= Mth.floor(bounds.maxX) >> 4; x++)
                for (int z = Mth.floor(bounds.minZ) >> 4; z <= Mth.floor(bounds.maxZ) >> 4; z++) {
                    var chunk = level.getChunkSource().getChunkNow(x, z);
                    if (chunk == null) continue;
                    for (int y = minY; y <= maxY; y++) {
                        if (chunk.getSection(chunk.getSectionIndexFromSectionY(y)).hasOnlyAir()) continue;
                        SectionPos pos = SectionPos.of(x, y, z);
                        if (shape.intersects(new AABB(pos.minBlockX(), pos.minBlockY(), pos.minBlockZ(),
                                pos.minBlockX() + 16, pos.minBlockY() + 16, pos.minBlockZ() + 16))) sections.add(pos);
                    }
                }
            sections.sort(Comparator.comparingDouble(s -> {
                Vec3 d = new Vec3(s.minBlockX() + 8, s.minBlockY() + 8, s.minBlockZ() + 8).subtract(shape.origin());
                return shape.mode() == 0 ? d.dot(shape.forward()) : Math.atan2(d.dot(shape.right()), d.dot(shape.forward()));
            }));
        }

        int age() { return (int) (level.getGameTime() - started); }

        void entities(ServerPlayer player) {
            // Finishing the terrain queue must not turn an old swing into a persistent damage zone.
            if (age() > shape.duration()) return;
            double progress = Mth.clamp((age() - 4.0) / Math.max(1, shape.duration() - 8.0), 0, 1);
            // a fist: out the whole way in two ticks, once drawn back
            if (shape.mode() == 0) progress = Mth.clamp((age() - shape.windUp()) / 2.0, 0, 1);
            if (age() < shape.windUp()) return;
            if (shape.mode() == 0 && age() == shape.windUp()) launched(player);
            // whatever shields another (see ArmTargets) is struck as it is, as the blow goes through it
            for (Entity crystal : level.getEntities((Entity) null, shape.bounds(), e -> ArmTargets.crystal(e) && e.isAlive() && !hit.contains(e.getUUID()))) {
                Vec3 at = crystal.getBoundingBox().getCenter();
                if (!shape.contains(at, Math.max(crystal.getBbWidth(), crystal.getBbHeight()) * 0.5)) continue;
                Vec3 delta = at.subtract(shape.origin());
                if (shape.mode() == 0 && delta.dot(shape.forward()) > progress * shape.reach() + 3) continue;
                if (shape.mode() != 0 && Math.atan2(delta.dot(shape.right()), delta.dot(shape.forward()))
                        > -shape.halfAngle() + 2 * shape.halfAngle() * progress) continue;
                hit.add(crystal.getUUID());
                ArmTargets.strikeCrystal(player, crystal, shape.damage());
            }
            for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, shape.bounds(), e ->
                    e != player && e.isAlive() && !e.isSpectator() && !hit.contains(e.getUUID()))) {
                if (target instanceof ServerPlayer other && !player.canHarmPlayer(other)) continue;
                Vec3 at = target.getBoundingBox().getCenter();
                if (!shape.contains(at, Math.max(target.getBbWidth(), target.getBbHeight()) * 0.5)) continue;
                Vec3 delta = at.subtract(shape.origin());
                if (shape.mode() == 0 && delta.dot(shape.forward()) > progress * shape.reach() + 3) continue;
                if (shape.mode() != 0 && Math.atan2(delta.dot(shape.right()), delta.dot(shape.forward()))
                        > -shape.halfAngle() + 2 * shape.halfAngle() * progress) continue;
                hit.add(target.getUUID());
                target.invulnerableTime = 0;
                if (ArmLoot.hurt(player, target, shape.damage(target.getMaxHealth()))) {
                    if (shape.mode() == 0) struck(at);
                    Vec3 push = delta.normalize().scale(shape.mode() == 2 ? 4 : shape.mode() == 0 ? 3.5 : 2);
                    target.push(push.x, Math.max(0.5, push.y), push.z);
                    target.hurtMarked = true;
                }
            }
        }

        /** A fist let fly: the air torn along its way (rings of it, one after another), and the crack of it. */
        void launched(ServerPlayer player) {
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, net.minecraft.sounds.SoundSource.PLAYERS, 2.4F, 0.5F);
            level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, net.minecraft.sounds.SoundSource.PLAYERS, 1.6F, 0.45F);
            for (int i = 1; i <= 5; i++) {
                Vec3 at = shape.origin().add(shape.forward().scale(shape.reach() * i / 6.0));
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SONIC_BOOM, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            }
        }

        /** Something struck by a fist: a burst where it was struck, and the blow heard there. */
        void struck(Vec3 at) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, at.x, at.y, at.z, 2, 0.3, 0.3, 0.3, 0);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, at.x, at.y, at.z, 24, 0.8, 0.8, 0.8, 0.25);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, at.x, at.y, at.z, 20, 0.6, 0.6, 0.6, 0.6);
            level.playSound(null, BlockPos.containing(at), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_CRIT, net.minecraft.sounds.SoundSource.PLAYERS, 2.0F, 0.6F);
            level.playSound(null, BlockPos.containing(at), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.3F);
        }

        int[] carve(ServerPlayer player, int maxCells, int maxBreaks, long deadline) {
            if (age() < shape.windUp() || !player.mayBuild() || player.isSpectator()) {
                if (!player.mayBuild() || player.isSpectator()) section = sections.size();
                return new int[]{0, 0};
            }
            int scanned = 0, broken = 0;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            LimboProtection.push(player);
            try (TerrainBatch batch = new TerrainBatch(level)) {
                while (section < sections.size() && scanned < maxCells && broken < maxBreaks) {
                    if ((scanned & 127) == 0 && System.nanoTime() >= deadline) break;
                    SectionPos s = sections.get(section);
                    var chunk = level.getChunkSource().getChunkNow(s.x(), s.z());
                    if (chunk == null || chunk.getSection(chunk.getSectionIndexFromSectionY(s.y())).hasOnlyAir()) {
                        section++; cell = 0; continue;
                    }
                    int index = cell++;
                    if (cell == 4096) { cell = 0; section++; }
                    scanned++;
                    pos.set(s.minBlockX() + (index & 15), s.minBlockY() + (index >> 8),
                            s.minBlockZ() + ((index >> 4) & 15));
                    if (!shape.contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 0.5)
                            || !level.getWorldBorder().isWithinBounds(pos)) continue;
                    var state = batch.state(pos);
                    if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0 // (only ever broken on purpose)
                            || !LimboProtection.allowed(level, pos, player) || !level.mayInteract(player, pos)
                            || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) continue;
                    var event = new BlockEvent.BreakEvent(level, pos.immutable(), state, player);
                    if (MinecraftForge.EVENT_BUS.post(event)) continue;
                    // No block drops or break-particle storms; containers keep their normal removal path.
                    if (batch.remove(pos, state, player)) broken++;
                }
            } finally { LimboProtection.pop(); }
            return new int[]{scanned, broken};
        }
    }
}
