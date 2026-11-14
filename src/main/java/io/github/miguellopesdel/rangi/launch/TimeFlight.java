package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.FlightStatePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Time-flight, server side. While airborne the player has no collision at all (so nothing
 * slows it down) and tears out the blocks in its way. Past hyper speed the client flies a
 * virtual position instead ("transit"): the body waits where it was, so no chunk on the route
 * is ever loaded, and is moved to the destination when the transit ends.
 */
public final class TimeFlight {
    /** Client side answer for players on a client world, installed by the client setup. */
    public static volatile Predicate<Player> clientPhasing = p -> false;
    /** Blocks torn out per player per tick, so a long frame never turns into a lag spike. */
    private static final int BREAK_BUDGET = 512;
    /** Blocks per tick that get the full break effect (particles); the rest just vanish. */
    private static final int EFFECT_BUDGET = 6;

    private static final Map<UUID, Boolean> sent = new HashMap<>();
    private static final Map<UUID, Boolean> wasPhasing = new HashMap<>();
    private static final Map<UUID, Vec3> lastPos = new HashMap<>();
    /** Players in transit -> whether they were invisible before it began. */
    private static final Map<UUID, Boolean> transit = new HashMap<>();
    /** When each transit began, and where (the farthest it can end is what that much flight covers). */
    private static final Map<UUID, Long> transitBorn = new HashMap<>();
    private static final Map<UUID, Vec3> transitFrom = new HashMap<>();
    /** The flight in transit, as the flying side runs it: the speed it starts at, grows by each tick and tops out at. */
    private static final double TRANSIT_START = 8.0, TRANSIT_GROWTH = 1.05, TRANSIT_TOP = 2000.0;
    /** Ticks allowed beyond those counted here (packets late or early by a little). */
    private static final int TRANSIT_SLACK = 20;

    private TimeFlight() {
    }

    /** Whether this player currently ignores block collision (both sides). */
    public static boolean phasing(Player player) {
        if (player.isSpectator()) {
            return false;
        }
        if (player.level().isClientSide()) {
            return clientPhasing.test(player);
        }
        return RangiPowers.timeFlight(player) && player.getAbilities().flying;
    }

    public static boolean inTransit(Player player) {
        return transit.containsKey(player.getUUID());
    }

    /** Server tick: broadcast changes, clear the route, and get out of a block flight ended in. */
    public static void tick(ServerPlayer player) {
        boolean now = phasing(player);
        Boolean before = sent.put(player.getUUID(), now);
        if (before == null || before != now) {
            broadcast(player, now);
        }
        if (!now && inTransit(player)) {
            endTransit(player, null); // flight switched off server side mid-transit
        }
        Boolean was = wasPhasing.put(player.getUUID(), now);
        if (Boolean.TRUE.equals(was) && !now) {
            surface(player);
        }
        Vec3 here = player.position();
        Vec3 previous = lastPos.put(player.getUUID(), here);
        if (now && !inTransit(player)) {
            sweep(player, previous == null ? here : previous, here);
        }
    }

    public static void broadcast(ServerPlayer player, boolean on) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new FlightStatePacket(player.getId(), on));
    }

    /** A watcher starting to see a flying player must learn about it too. */
    public static void startTracking(ServerPlayer viewer, Player target) {
        if (target instanceof ServerPlayer flier && phasing(flier)) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new FlightStatePacket(flier.getId(), true));
        }
    }

    /** New dimension, respawn or logout: watchers change, so tell them again from scratch. */
    public static void forget(ServerPlayer player) {
        if (inTransit(player)) {
            endTransit(player, null);
        }
        sent.remove(player.getUUID());
        wasPhasing.remove(player.getUUID());
        lastPos.remove(player.getUUID());
    }

    // ------------------------------------------------------------------ transit

    public static void beginTransit(ServerPlayer player) {
        if (!phasing(player) || inTransit(player)) {
            return;
        }
        transit.put(player.getUUID(), player.isInvisible());
        transitBorn.put(player.getUUID(), player.serverLevel().getGameTime());
        transitFrom.put(player.getUUID(), player.position());
        player.setInvisible(true);
        Launch.release(player); // whatever it holds stays here: the body is about to be left behind
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT,
                SoundSource.PLAYERS, 1.0F, 2.0F);
    }

    /** How far a transit flight can go in so many ticks, pressing on all the way. */
    static double transitReach(long ticks) {
        double speed = TRANSIT_START, sum = 0;
        for (long i = 0; i < ticks; i++) {
            speed = Math.min(TRANSIT_TOP, speed * TRANSIT_GROWTH);
            if (speed >= TRANSIT_TOP) return sum + TRANSIT_TOP * (ticks - i);
            sum += speed;
        }
        return sum;
    }

    /** Ends the transit; with a destination, the body is moved there (the only area that loads). */
    public static void endTransit(ServerPlayer player, Vec3 destination) {
        Boolean invisible = transit.remove(player.getUUID());
        Long born = transitBorn.remove(player.getUUID());
        Vec3 from = transitFrom.remove(player.getUUID());
        if (invisible == null) {
            return;
        }
        player.setInvisible(invisible);
        if (destination == null || !Double.isFinite(destination.x) || !Double.isFinite(destination.y)
                || !Double.isFinite(destination.z) || !player.isAlive() || player.isSpectator()) {
            return;
        }
        // no farther than that long a flight could have gone (else a transit begun and ended at once is a jump anywhere)
        if (born != null && from != null) {
            double reach = transitReach(player.serverLevel().getGameTime() - born + TRANSIT_SLACK);
            Vec3 way = destination.subtract(from);
            if (way.length() > reach) destination = from.add(way.normalize().scale(reach));
        }
        ServerLevel level = player.serverLevel();
        var border = level.getWorldBorder();
        double x = Mth.clamp(destination.x, border.getMinX() + 1, border.getMaxX() - 1);
        double z = Mth.clamp(destination.z, border.getMinZ() + 1, border.getMaxZ() - 1);
        // high enough to reach the Firmament's rift and pass it, not so high the numbers run away
        double y = Mth.clamp(destination.y, level.getMinBuildHeight() - 32,
                Math.max(level.getMaxBuildHeight() + 256, io.github.miguellopesdel.rangi.firmament.Hyperspace.RIFT_HEIGHT * 1.5));
        player.connection.teleport(x, y, z, player.getYRot(), player.getXRot());
        lastPos.put(player.getUUID(), player.position());
        level.playSound(null, x, y, z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 0.5F);
    }

    // ------------------------------------------------------------------ route clearing

    /** Tears out what the body swept through between two positions (loaded chunks only). */
    private static void sweep(ServerPlayer player, Vec3 from, Vec3 to) {
        ServerLevel level = player.serverLevel();
        Vec3 motion = to.subtract(from);
        double length = motion.length();
        if (!Double.isFinite(length) || length > 96) {
            from = to; // a teleport, not a flight segment
            motion = Vec3.ZERO;
            length = 0;
        }
        // A little ahead of the body, so the blocks go before it reaches them.
        Vec3 ahead = length > 1e-4 ? motion.scale(0.6 / length) : Vec3.ZERO;
        AABB body = player.getBoundingBox().move(from.subtract(player.position())).inflate(0.05);
        int steps = Math.max(1, (int) Math.ceil(length / 0.5));
        Set<BlockPos> seen = new HashSet<>();
        int broken = 0;
        for (int i = 0; i <= steps && broken < BREAK_BUDGET; i++) {
            AABB box = body.move(motion.scale(i / (double) steps)).expandTowards(ahead);
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                    BlockPos.containing(box.maxX - 1e-6, box.maxY - 1e-6, box.maxZ - 1e-6))) {
                if (broken >= BREAK_BUDGET) {
                    break;
                }
                if (!seen.add(pos.immutable()) || level.isOutsideBuildHeight(pos)
                        || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (!breakable(level, pos, state)) {
                    continue;
                }
                // Claims, the Limbo's protected regions and other mods get their say.
                if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos.immutable(), state, player))) {
                    continue;
                }
                if (broken < EFFECT_BUDGET) {
                    level.destroyBlock(pos, false, player);
                } else {
                    level.removeBlock(pos, false);
                }
                broken++;
            }
        }
        if (broken > 0 && player.tickCount % 4 == 0) {
            level.playSound(null, to.x, to.y, to.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS,
                    Math.min(1.0F, 0.2F + broken * 0.02F), 1.4F + player.getRandom().nextFloat() * 0.3F);
        }
    }

    /**
     * Solid terrain only: never liquids, never unbreakable blocks, and never anything with a
     * block entity (a chest torn out would lose its items). Those are simply flown through.
     */
    private static boolean breakable(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock) && !state.hasBlockEntity()
                && state.getDestroySpeed(level, pos) >= 0.0F;
    }

    /** Flight ended inside the terrain: lift the player to the first free space above. */
    private static void surface(ServerPlayer player) {
        var level = player.serverLevel();
        if (level.noCollision(player, player.getBoundingBox())) {
            return;
        }
        for (int dy = 1; dy <= level.getMaxBuildHeight() - player.getBlockY() + 2; dy++) {
            if (level.noCollision(player, player.getBoundingBox().move(0, dy, 0))) {
                player.teleportTo(player.getX(), player.getY() + dy, player.getZ());
                player.fallDistance = 0.0F;
                return;
            }
        }
    }
}
