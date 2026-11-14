package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.ability.LaunchMode;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.heart.HeartRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import io.github.miguellopesdel.rangi.heart.Hearts;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The Launch ability: touch a block, tear it out of time, carry it, fire it. */
public final class Launch {
    /** "Touching": the normal block interaction reach. */
    private static final double REACH = 5.0;
    private static final int MAX_BLOCKS = 64;
    private static final int MAX_RADIUS = 5;

    private Launch() {
    }

    /**
     * Attack mode: a melee blow is dealt from outside the flow of time, so no invulnerability
     * (frames, the invulnerable flag, a boss's immunity phase, a mod cancelling it) stops it.
     */
    public static net.minecraft.world.damagesource.DamageSource strike(net.minecraft.world.entity.player.Player attacker,
                                                                      net.minecraft.world.damagesource.DamageSource source) {
        if (attacker.level().isClientSide() || !attackMode(attacker)) {
            return source;
        }
        return new net.minecraft.world.damagesource.DamageSource(attacker.level().registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                .getHolderOrThrow(io.github.miguellopesdel.rangi.registry.ModDamageTypes.LAUNCH_STRIKE), attacker, attacker);
    }

    // ------------------------------------------------------------------ the out-of-time strike
    //
    // In attack mode a cloud of particles is held frozen out of the flow of time, where it builds up
    // momentum exactly like a held Launch body, and the next blow releases it into the target with
    // nothing in the world able to slow it (the same equations, see LaunchedObjectEntity):
    //   mass      m = STRIKE_MASS                  (the whole cloud: 24 motes of matter)
    //   momentum  p = F * t + 0.5 * m              (t = ticks frozen since the last blow)
    //   energy    E = p^2 / (2 m)                  (kinetic, released frictionless)
    //   damage    2 + E                            (no cap; the weapon does not matter)
    //   push      dv = p / m_target                (momentum transfer, target mass ~ its volume)

    /** Mass of the frozen particle cloud (block-mass units: an ordinary block is 1 to 6). */
    public static final double STRIKE_MASS = 0.1;
    /** Ticks each player's particles have been frozen and charging (server). */
    private static final java.util.Map<java.util.UUID, Integer> CHARGE = new java.util.HashMap<>();

    public static boolean attackMode(net.minecraft.world.entity.player.Player p) {
        return RangiPowers.can(p, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH) && RangiPowers.selected(p) == io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH
                && RangiPowers.launchMode(p) == LaunchMode.ATTACK;
    }

    public static double strikeMomentum(int ticks) {
        return LaunchedObjectEntity.FORCE * ticks + LaunchedObjectEntity.BASE_PUSH * STRIKE_MASS;
    }

    public static double strikeEnergy(int ticks) {
        double p = strikeMomentum(ticks);
        return p * p / (2.0 * STRIKE_MASS);
    }

    /** Sets how long the cloud has been charging (tests, commands). */
    public static void setCharge(net.minecraft.world.entity.player.Player player, int ticks) {
        CHARGE.put(player.getUUID(), Math.max(0, ticks));
    }

    /** Player tick: the frozen particles keep building momentum while attack mode is on. */
    public static void tickCharge(ServerPlayer player) {
        if (attackMode(player)) {
            CHARGE.merge(player.getUUID(), 1, Integer::sum);
        } else {
            CHARGE.remove(player.getUUID());
        }
    }

    /** The blow releases the whole cloud: its kinetic energy is the damage. Charging starts over. */
    public static float releaseStrike(net.minecraft.world.entity.player.Player attacker, net.minecraft.world.entity.Entity target) {
        int ticks = CHARGE.getOrDefault(attacker.getUUID(), 0);
        CHARGE.put(attacker.getUUID(), 0);
        double p = strikeMomentum(ticks);
        double energy = strikeEnergy(ticks);
        // momentum transfer: the lighter the target, the harder it flies
        double targetMass = Math.max(0.3, target.getBbWidth() * target.getBbWidth() * target.getBbHeight());
        double dv = Math.min(12.0, p / targetMass);
        net.minecraft.world.phys.Vec3 dir = target.getBoundingBox().getCenter().subtract(attacker.getEyePosition()).normalize();
        target.push(dir.x * dv, dir.y * dv + Math.min(0.4, dv * 0.1), dir.z * dv);
        target.hurtMarked = true;
        return (float) Math.min(Float.MAX_VALUE, 2.0 + energy);
    }

    /** Everyone near sees the frozen particles leave the fist and pass through the target. */
    public static void strikeEffect(net.minecraft.world.entity.player.Player attacker, net.minecraft.world.entity.Entity target, double energy) {
        if (!(attacker instanceof ServerPlayer player)) {
            return;
        }
        io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new io.github.miguellopesdel.rangi.network.LaunchStrikePacket(player.getId(), target.getId(), (float) energy));
        ServerLevel level = player.serverLevel();
        level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2F, 2.0F);
        level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.7F, 1.8F);
    }

    // ------------------------------------------------------------------ volley
    //
    // Everything the user touches around them (the touch reach, REACH) is torn out of time at once:
    // up to VOLLEY_MAX single blocks rise and circle the user, each charging on its own like any
    // held body, until V hurls them all at the point under the crosshair.

    public static final int VOLLEY_MAX = 24;

    /** V in volley mode: pull everything you touch around you, or hurl what is circling you. */
    public static void volley(ServerPlayer player) {
        List<LaunchedObjectEntity> held = allHeld(player);
        if (!held.isEmpty()) {
            Vec3 aim = io.github.miguellopesdel.rangi.ability.Targeting.point(player, 128.0);
            for (LaunchedObjectEntity body : held) {
                body.launchAt(player, aim);
            }
            return;
        }
        ServerLevel level = player.serverLevel();
        List<BlockPos> blocks = volleyBlocks(level, player);
        if (blocks.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.launch_touch").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        int slot = 0;
        io.github.miguellopesdel.rangi.limbo.LimboProtection.push(player);
        try {
            for (BlockPos pos : blocks) {
                BlockState state = level.getBlockState(pos);
                LaunchedObjectEntity body = LaunchedObjectEntity.create(player, List.of(pos), Vec3.atCenterOf(pos));
                if (!level.removeBlock(pos, false)) {
                    body.discard();
                    continue;
                }
                body.orbit(slot++, blocks.size());
                level.addFreshEntity(body);
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
                        pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.3, 0.3, 0.3, 0.05);
            }
        } finally {
            io.github.miguellopesdel.rangi.limbo.LimboProtection.pop();
        }
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 1.0, player.getZ(), 60, 2.0, 1.0, 2.0, 0.15);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.2F, 1.4F);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.PLAYERS, 0.8F, 0.6F);
    }

    /**
     * The blocks the volley takes: grabbable ones within touching reach of the user, on the
     * surface (open to the air), never the ground right under the user's feet.
     */
    static List<BlockPos> volleyBlocks(ServerLevel level, ServerPlayer player) {
        Vec3 body = player.position().add(0, player.getBbHeight() / 2.0, 0);
        BlockPos feet = player.blockPosition();
        int r = (int) Math.ceil(REACH);
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body).offset(-r, -r, -r), BlockPos.containing(body).offset(r, r, r))) {
            if (Vec3.atCenterOf(pos).distanceTo(body) > REACH) {
                continue;
            }
            if (Math.abs(pos.getX() - feet.getX()) <= 1 && Math.abs(pos.getZ() - feet.getZ()) <= 1 && pos.getY() < feet.getY()) {
                continue; // the user's own footing stays
            }
            if (!grabbable(level, pos) || !exposed(level, pos)
                    || !io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, player)) {
                continue;
            }
            found.add(pos.immutable());
        }
        // a scattered handful from all around, not just the nearest patch
        java.util.Collections.shuffle(found, new java.util.Random(level.random.nextLong()));
        return found.size() > VOLLEY_MAX ? new ArrayList<>(found.subList(0, VOLLEY_MAX)) : found;
    }

    private static boolean exposed(ServerLevel level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockState next = level.getBlockState(pos.relative(d));
            if (next.isAir() || next.canBeReplaced()) {
                return true;
            }
        }
        return false;
    }

    /** V: grab what you touch, or fire what you are holding. */
    public static void use(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH)) {
            player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (RangiPowers.launchMode(player) == LaunchMode.ATTACK) {
            player.displayClientMessage(Component.translatable("rangi.message.launch_attack").withStyle(ChatFormatting.AQUA), true);
            return;
        }
        if (RangiPowers.launchMode(player) == LaunchMode.BODY_LOCK) {
            BodyLock.toggle(player);
            return;
        }
        if (RangiPowers.launchMode(player) == LaunchMode.FROZEN_AIR) {
            AirCuts.begin(player); // gathers air while V is held, cuts on release
            return;
        }
        // Using the power on something else lets the players it was holding go.
        freeHeldPlayers(player);
        if (RangiPowers.launchMode(player) == LaunchMode.SELF) {
            toggleFlight(player);
            return;
        }
        if (RangiPowers.launchMode(player) == LaunchMode.VOLLEY) {
            volley(player);
            return;
        }
        LaunchedObjectEntity held = held(player);
        if (held != null) {
            held.launch(player);
            return;
        }
        if (grabCreature(player)) {
            return;
        }
        grab(player);
    }

    /** A creature or player you are touching (closer than any block in the way). */
    private static boolean grabCreature(ServerPlayer player) {
        Vec3 from = player.getEyePosition();
        Vec3 end = from.add(player.getLookAngle().scale(REACH));
        HitResult block = player.pick(REACH, 1.0F, false);
        double limit = block.getType() == HitResult.Type.MISS ? REACH : from.distanceTo(block.getLocation());
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        AABB area = player.getBoundingBox().expandTowards(player.getLookAngle().scale(REACH)).inflate(1.5);
        for (Entity e : player.level().getEntities(player, area, e -> e instanceof LivingEntity && e.isAlive()
                && !e.isSpectator() && !(e.getVehicle() instanceof LaunchedObjectEntity))) {
            var hit = e.getBoundingBox().inflate(0.3).clip(from, end);
            if (hit.isPresent()) {
                double d = from.distanceTo(hit.get());
                if (d <= limit + 0.3 && d < bestDist) {
                    bestDist = d;
                    best = (LivingEntity) e;
                }
            }
        }
        if (best == null) {
            return false;
        }
        if (LaunchedObjectEntity.carry(player, best) != null) {
            Vec3 c = best.getBoundingBox().getCenter();
            player.serverLevel().sendParticles(ParticleTypes.REVERSE_PORTAL, c.x, c.y, c.z, 30, 0.5, 0.6, 0.5, 0.1);
            player.serverLevel().playSound(null, c.x, c.y, c.z, SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
        return true;
    }

    // ------------------------------------------------------------------ flight

    /** Taking yourself out of the flow of time: flight. Needs at least one heart bearer. */
    private static void toggleFlight(ServerPlayer player) {
        if (RangiPowers.timeFlight(player)) {
            setFlight(player, false);
            player.displayClientMessage(Component.translatable("rangi.message.flight_off").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (HeartRegistry.get(player.server).bondsOf(player.getUUID()).isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.flight_needs_bearer").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        setFlight(player, true);
        player.displayClientMessage(Component.translatable("rangi.message.flight_on").withStyle(ChatFormatting.AQUA), true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE,
                SoundSource.PLAYERS, 0.8F, 1.8F);
    }

    /**
     * Grants or removes flight. The flag lives in the player's saved data (not in memory), so
     * it is always taken back exactly when we gave it, even across restarts.
     */
    public static void setFlight(ServerPlayer player, boolean on) {
        RangiPowers.setTimeFlight(player, on);
        var abilities = player.getAbilities();
        if (on) {
            abilities.mayfly = true;
            abilities.flying = true;
        } else if (!player.isCreative() && !player.isSpectator()) {
            abilities.mayfly = false;
            abilities.flying = false;
        }
        player.onUpdateAbilities();
        io.github.miguellopesdel.rangi.heart.Hearts.sendState(player); // the client keeps the flight too
    }

    /**
     * Called every player tick: keeps flight granted. Once on, it survives dimension changes,
     * respawns and switching abilities; it only ends when switched off or the power is lost.
     * (Heart bearers are needed to switch it on, not to keep it.)
     */
    public static void tickFlight(ServerPlayer player) {
        if (!RangiPowers.timeFlight(player)) {
            return;
        }
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH)) {
            setFlight(player, false);
            player.displayClientMessage(Component.translatable("rangi.message.flight_lost").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (!player.getAbilities().mayfly && !io.github.miguellopesdel.rangi.law.LawEvents.grounded(player)) {
            player.getAbilities().mayfly = true; // respawn / dimension change reset it
            player.onUpdateAbilities();
        }
        player.fallDistance = 0.0F;
        if (player.getAbilities().flying && !TimeFlight.inTransit(player) && player.tickCount % 3 == 0) {
            player.serverLevel().sendParticles(ParticleTypes.REVERSE_PORTAL, player.getX(), player.getY() + 0.2, player.getZ(),
                    2, 0.3, 0.1, 0.3, 0.01);
        }
    }

    /**
     * Whether the Launch's flight is in force for this player and must survive others taking it
     * (both sides: the client learns it from the ability state). Rangi's own no-flight law wins.
     */
    public static boolean keepsFlight(net.minecraft.world.entity.player.Player player) {
        if (player.isCreative() || player.isSpectator()) return false;
        if (player.level().isClientSide()) {
            // only the local player's own flight matters here; the server corrects everyone else
            return player.isLocalPlayer() && io.github.miguellopesdel.rangi.client.ClientAbilityState.timeFlight();
        }
        return RangiPowers.timeFlight(player) && RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH)
                && !io.github.miguellopesdel.rangi.law.LawEvents.grounded(player);
    }

    /** After a respawn or a dimension change the player is airborne again, as it was. */
    public static void restoreFlight(ServerPlayer player) {
        if (RangiPowers.timeFlight(player) && RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH)) {
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
    }

    /** Every player the user is holding (or has launched) out of time is let go. */
    private static void freeHeldPlayers(ServerPlayer player) {
        for (var level : player.server.getAllLevels()) {
            for (LaunchedObjectEntity body : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(LaunchedObjectEntity.class),
                    e -> e.isOwnedBy(player) && e.carried() instanceof ServerPlayer)) {
                body.free((ServerPlayer) body.carried());
            }
        }
    }

    /** R: let it go back into the flow of time (it simply falls). */
    public static void release(ServerPlayer player) {
        for (LaunchedObjectEntity held : allHeld(player)) {
            held.release();
        }
    }

    public static void cycleMode(ServerPlayer player) {
        var mode = RangiPowers.launchMode(player).next();
        RangiPowers.setLaunchMode(player, mode);
        player.displayClientMessage(Component.translatable("rangi.message.launch_mode", mode.displayName())
                .withStyle(ChatFormatting.AQUA), true);
        Hearts.sendState(player);
    }

    /** Everything the player is holding out of time right now (a volley holds many). */
    public static List<LaunchedObjectEntity> allHeld(ServerPlayer player) {
        return new ArrayList<>(player.serverLevel().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(LaunchedObjectEntity.class),
                e -> e.isOwnedBy(player) && !e.isFlying() && e.isAlive()));
    }

    private static LaunchedObjectEntity held(ServerPlayer player) {
        for (LaunchedObjectEntity e : player.serverLevel().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(LaunchedObjectEntity.class),
                e -> e.isOwnedBy(player) && !e.isFlying() && e.isAlive())) {
            return e;
        }
        return null;
    }

    private static void grab(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        // Liquids count too: aim at a source block (flowing liquid falls through to what is behind it)
        HitResult hit = player.pick(REACH, 1.0F, true);
        if (hit instanceof BlockHitResult fluidHit && hit.getType() != HitResult.Type.MISS
                && !isFluidSource(level, fluidHit.getBlockPos())) {
            hit = player.pick(REACH, 1.0F, false);
        }
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() == HitResult.Type.MISS) {
            player.displayClientMessage(Component.translatable("rangi.message.launch_touch").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockPos start = blockHit.getBlockPos();
        boolean fluid = isFluidSource(level, start);
        if (!fluid && !grabbable(level, start)) {
            player.displayClientMessage(Component.translatable("rangi.message.launch_cannot").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        List<BlockPos> blocks = switch (RangiPowers.launchMode(player)) {
            case BLOCK -> List.of(start);
            case STRUCTURE -> fluid ? connectedFluid(level, start) : connected(level, start);
            case SELF, ATTACK, VOLLEY, FROZEN_AIR, BODY_LOCK -> List.of(start);
        };
        if (blocks.stream().anyMatch(pos -> !io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, player))) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_protected"), true);
            return;
        }
        Vec3 centre = Vec3.ZERO;
        for (BlockPos pos : blocks) {
            centre = centre.add(Vec3.atCenterOf(pos));
        }
        centre = centre.scale(1.0 / blocks.size());
        LaunchedObjectEntity body = LaunchedObjectEntity.create(player, blocks, centre);
        List<BlockPos> removed = new ArrayList<>();
        java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originals = new java.util.HashMap<>();
        blocks.forEach(pos -> originals.put(pos, level.getBlockState(pos)));
        boolean success = true;
        io.github.miguellopesdel.rangi.limbo.LimboProtection.push(player);
        try {
            // taken out all together, telling nothing round about until the whole of it is gone: one at a time, a
            // support going first would pop what hangs on it (a torch, a plant, a door's other half), and the grab
            // fail on the spot it emptied
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            int quiet = net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;
            for (BlockPos pos : blocks) {
                if (!level.setBlock(pos, air, quiet)) { success = false; break; }
                removed.add(pos);
            }
            if (!success) {
                for (BlockPos pos : removed) level.setBlock(pos, originals.get(pos), quiet);
            }
            // then the world about it hears of it (what hung on it from outside falls as it would)
            for (BlockPos pos : removed) {
                (success ? air : originals.get(pos)).updateNeighbourShapes(level, pos, net.minecraft.world.level.block.Block.UPDATE_ALL);
                level.blockUpdated(pos, (success ? air : originals.get(pos)).getBlock());
            }
        } finally { io.github.miguellopesdel.rangi.limbo.LimboProtection.pop(); }
        if (!success) { body.discard(); return; }
        if (fluid) {
            level.playSound(null, centre.x, centre.y, centre.z, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
        level.addFreshEntity(body);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, centre.x, centre.y, centre.z, 30, 0.5, 0.5, 0.5, 0.1);
        level.playSound(null, centre.x, centre.y, centre.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.8F);
        level.playSound(null, centre.x, centre.y, centre.z, SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /** Everything connected to the touched block (faces), within limits. */
    private static List<BlockPos> connected(ServerLevel level, BlockPos start) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && out.size() < MAX_BLOCKS) {
            BlockPos pos = queue.poll();
            out.add(pos);
            for (Direction d : Direction.values()) {
                BlockPos next = pos.relative(d);
                if (seen.add(next) && next.distManhattan(start) <= MAX_RADIUS * 2 && next.closerThan(start, MAX_RADIUS + 0.5)
                        && grabbable(level, next)) {
                    queue.add(next);
                }
            }
        }
        return out;
    }

    /** Source blocks of the same liquid connected to the touched one, within limits. */
    private static List<BlockPos> connectedFluid(ServerLevel level, BlockPos start) {
        var type = level.getFluidState(start).getType();
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && out.size() < MAX_BLOCKS) {
            BlockPos pos = queue.poll();
            out.add(pos);
            for (Direction d : Direction.values()) {
                BlockPos next = pos.relative(d);
                if (seen.add(next) && next.closerThan(start, MAX_RADIUS + 0.5) && isFluidSource(level, next)
                        && level.getFluidState(next).getType().isSame(type)) {
                    queue.add(next);
                }
            }
        }
        return out;
    }

    /** A liquid source block (water, lava, modded fluids), not a waterlogged block. */
    static boolean isFluidSource(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof LiquidBlock && state.getFluidState().isSource();
    }

    /** Solid, breakable, no block entity (chests...), not a fluid. */
    private static boolean grabbable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !state.hasBlockEntity() && !(state.getBlock() instanceof LiquidBlock)
                && state.getDestroySpeed(level, pos) >= 0.0F;
    }
}
