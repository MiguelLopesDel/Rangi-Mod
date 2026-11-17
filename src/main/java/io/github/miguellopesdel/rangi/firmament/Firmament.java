package io.github.miguellopesdel.rangi.firmament;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.authority.BodyDivision;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.FirmamentPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Authority of the Firmament: the sky obeys. A rift torn open over the world shows the space
 * behind it; lightning of its own falls where you aim (from the rift, when it is open); meteors
 * burn across the sky and crater the ground; the sun and moon race to the next turn of the day;
 * an aurora hangs over the whole dimension. The server decides and hurts; every sight is drawn
 * by the clients from what it tells them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Firmament {
    public static final int RIFT = 0, LIGHTNING = 1, METEORS = 2, TIME = 3, AURORA = 4, MODES = 5;
    /** How far the crosshair reaches when choosing where the sky strikes. */
    public static final double REACH = 512.0;
    /** A bolt takes half of what the target can take at most, and never less than this. Armour does not help. */
    private static final float BOLT_FLOOR = 300.0F, BOLT_SHARE = 0.5F;
    /** A meteor: up to three times the target's whole health at the centre, fading to the edge of its reach. */
    private static final float METEOR_FLOOR = 600.0F, METEOR_SHARE = 3.0F;
    private static final double BOLT_RADIUS = 3.5;
    private static final int STORM_RADIUS = 32, STORM_MAX = 16;
    private static final int METEOR_COUNT = 7, METEOR_SPREAD = 60, METEOR_TRAVEL = 50;
    /** The giant: a crater nearly a kilometre across, from a rock hundreds of blocks wide. */
    private static final int GIANT_CRATER = 1600, GIANT_TRAVEL = 150;
    private static final float GIANT_ROCK = 220.0F;
    private static final int TIME_SWEEP = 80;
    private static final int PALETTES = 4;

    /** An open rift: where it hangs, and the seed that shapes its tear (the same on every client). */
    public record Rift(ResourceKey<Level> dimension, Vec3 pos, long seed) { }

    /** Every open rift, by whose it is. */
    static Map<UUID, Rift> rifts() {
        return RIFTS;
    }

    /** Delayed work on the server thread (meteors landing, a storm's bolts one after another). */
    private record Delayed(int at, Runnable action) { }

    private record Sweep(long from, long to, int start, int duration) { }

    private static final Map<UUID, Rift> RIFTS = new HashMap<>();
    /** Aurora per dimension: {on, palette}. */
    private static final Map<ResourceKey<Level>, int[]> AURORAS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Sweep> SWEEPS = new HashMap<>();
    private static final List<Delayed> DELAYED = new ArrayList<>();
    private static int now;

    private Firmament() {
    }

    // ------------------------------------------------------------------ modes

    public static int mode(net.minecraft.world.entity.player.Player player) {
        return Math.floorMod(RangiPowers.mode(player, RangiAbility.FIRMAMENT), MODES);
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = (mode(player) + 1) % MODES;
        RangiPowers.setMode(player, RangiAbility.FIRMAMENT, mode);
        player.displayClientMessage(Component.translatable("rangi.message.firmament_mode",
                Component.translatable("rangi.firmament." + mode)).withStyle(ChatFormatting.AQUA), true);
    }

    /** V. */
    public static void use(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        LimboProtection.push(player);
        try {
            switch (mode(player)) {
                case RIFT -> openRift(player);
                case LIGHTNING -> strike(player, aim(player), true);
                case METEORS -> meteorShower(player);
                case TIME -> sweepTime(player, player.isShiftKeyDown());
                case AURORA -> toggleAurora(player);
                default -> { }
            }
        } finally {
            LimboProtection.pop();
        }
    }

    /** R. */
    public static void secondary(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        LimboProtection.push(player);
        try {
            switch (mode(player)) {
                case RIFT -> closeRift(player, true);
                case LIGHTNING -> storm(player);
                case METEORS -> giantMeteor(player);
                case TIME -> cycleWeather(player);
                case AURORA -> nextPalette(player);
                default -> { }
            }
        } finally {
            LimboProtection.pop();
        }
    }

    /** Where the crosshair stops, brought down onto the ground when it ends in the air over loaded land. */
    private static Vec3 aim(ServerPlayer player) {
        Vec3 point = Targeting.point(player, REACH);
        ServerLevel level = player.serverLevel();
        BlockPos at = BlockPos.containing(point);
        if (level.hasChunkAt(at) && level.getBlockState(at.below()).isAir()) {
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ());
            if (ground < point.y) point = new Vec3(point.x, ground, point.z);
        }
        return point;
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withStyle(ChatFormatting.AQUA), true);
    }

    private static void broadcast(ServerLevel level, FirmamentPacket packet) {
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), packet);
    }

    private static long idOf(UUID owner) {
        return owner.getMostSignificantBits() ^ owner.getLeastSignificantBits();
    }

    // ------------------------------------------------------------------ the rift

    private static void openRift(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 aim = aim(player);
        if (Hyperspace.isSpace(level)) {
            tell(player, "rangi.message.firmament_rift_in_space");
            return;
        }
        Vec3 pos = new Vec3(aim.x, Hyperspace.RIFT_HEIGHT, aim.z);
        if (RIFTS.containsKey(player.getUUID())) closeRift(player, false);
        long seed = level.random.nextLong();
        RIFTS.put(player.getUUID(), new Rift(level.dimension(), pos, seed));
        broadcast(level, FirmamentPacket.riftOpen(idOf(player.getUUID()), pos, seed));
        ServerLevel space = player.server.getLevel(Hyperspace.SPACE);
        if (space != null) broadcast(space, FirmamentPacket.riftReturn(idOf(player.getUUID()), new Vec3(pos.x, Hyperspace.RETURN_Y, pos.z), seed));
        level.playSound(null, player.blockPosition(), SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.7F, 0.6F);
        tell(player, "rangi.message.firmament_rift_open");
    }

    private static void closeRift(ServerPlayer player, boolean say) {
        Rift rift = RIFTS.remove(player.getUUID());
        if (rift == null) {
            if (say) tell(player, "rangi.message.firmament_no_rift");
            return;
        }
        ServerLevel level = player.server.getLevel(rift.dimension());
        if (level != null) broadcast(level, FirmamentPacket.riftClose(idOf(player.getUUID())));
        ServerLevel space = player.server.getLevel(Hyperspace.SPACE);
        if (space != null) broadcast(space, FirmamentPacket.riftClose(idOf(player.getUUID())));
        if (say) {
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.0F, 0.5F);
            tell(player, "rangi.message.firmament_rift_closed");
        }
    }

    /** Where the sky's blows come from: the caster's rift if it hangs near, else high over the target. */
    private static Vec3 origin(ServerPlayer player, Vec3 target, RandomSource random, double height) {
        Rift rift = RIFTS.get(player.getUUID());
        if (rift != null && rift.dimension() == player.level().dimension()
                && Math.hypot(rift.pos().x - target.x, rift.pos().z - target.z) < Hyperspace.HALF_LENGTH) {
            Vec3 toward = rift.pos().subtract(target);
            double up = Math.min(toward.y, height);
            return target.add(toward.x * up / toward.y, up, toward.z * up / toward.y)
                    .add(random.nextGaussian() * 6, 0, random.nextGaussian() * 6);
        }
        return target.add(random.nextGaussian() * 18, height, random.nextGaussian() * 18);
    }

    // ------------------------------------------------------------------ lightning

    static void strike(ServerPlayer player, Vec3 target, boolean loud) {
        ServerLevel level = player.serverLevel();
        Vec3 from = origin(player, target, level.random, 220);
        broadcast(level, FirmamentPacket.bolt(from, target, level.random.nextLong()));
        for (Entity e : level.getEntities(player, new AABB(target, target).inflate(BOLT_RADIUS))) {
            if (!(e instanceof LivingEntity living) || !living.isAlive()) continue;
            living.invulnerableTime = 0;
            living.hurt(player.damageSources().indirectMagic(player, player), Math.max(BOLT_FLOOR, living.getMaxHealth() * BOLT_SHARE));
            living.setSecondsOnFire(8);
        }
        BlockPos at = BlockPos.containing(target);
        if (level.getBlockState(at).isAir() && LimboProtection.allowed(level, at, player)) {
            BlockState fire = BaseFireBlock.getState(level, at);
            if (fire.canSurvive(level, at)) level.setBlockAndUpdate(at, fire);
        }
        level.playSound(null, target.x, target.y, target.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER,
                loud ? 10000.0F : 4000.0F, 0.8F + level.random.nextFloat() * 0.2F);
        level.playSound(null, target.x, target.y, target.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 2.0F,
                0.5F + level.random.nextFloat() * 0.2F);
    }

    /** One bolt for every enemy around the aim, a little apart in time. */
    private static void storm(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 aim = aim(player);
        List<LivingEntity> foes = level.getEntitiesOfClass(LivingEntity.class, new AABB(aim, aim).inflate(STORM_RADIUS),
                e -> e instanceof Enemy && e.isAlive() && e != player);
        if (foes.isEmpty()) {
            tell(player, "rangi.message.firmament_no_foes");
            return;
        }
        int i = 0;
        for (LivingEntity foe : foes) {
            if (i >= STORM_MAX) break;
            UUID owner = player.getUUID();
            later(i * 3, () -> {
                ServerPlayer caster = level.getServer().getPlayerList().getPlayer(owner);
                // (only while both are still in the world the storm was called in: a bolt falls where its caster is)
                if (caster != null && foe.isAlive() && caster.level() == level && foe.level() == level)
                    strike(caster, foe.position(), false);
            });
            i++;
        }
        tell(player, "rangi.message.firmament_storm", Math.min(foes.size(), STORM_MAX));
    }

    // ------------------------------------------------------------------ meteors

    private static void meteorShower(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 aim = aim(player);
        for (int i = 0; i < METEOR_COUNT; i++) {
            double a = level.random.nextDouble() * Mth.TWO_PI, r = Math.sqrt(level.random.nextDouble()) * METEOR_SPREAD;
            Vec3 target = ground(level, aim.add(Math.cos(a) * r, 0, Math.sin(a) * r));
            int crater = 28 + level.random.nextInt(17);
            launch(player, target, crater, crater * 0.3F, i * 9, METEOR_TRAVEL);
        }
        tell(player, "rangi.message.firmament_meteors");
    }

    private static void giantMeteor(ServerPlayer player) {
        launch(player, ground(player.serverLevel(), aim(player)), GIANT_CRATER, GIANT_ROCK, 0, GIANT_TRAVEL);
        tell(player, "rangi.message.firmament_giant");
    }

    private static Vec3 ground(ServerLevel level, Vec3 p) {
        BlockPos at = BlockPos.containing(p);
        if (!level.hasChunkAt(at)) return p;
        return new Vec3(p.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ()), p.z);
    }

    /** A meteor appears after the delay and lands after the travel time, digging a crater of that radius. */
    private static void launch(ServerPlayer player, Vec3 target, int crater, float size, int delay, int travel) {
        ServerLevel level = player.serverLevel();
        UUID owner = player.getUUID();
        long seed = level.random.nextLong();
        later(delay, () -> {
            ServerPlayer caster = level.getServer().getPlayerList().getPlayer(owner);
            RandomSource random = RandomSource.create(seed);
            // bigger rocks come from farther away, so they cross more of the sky
            double height = Math.max(260, size * 9);
            Vec3 from;
            if (caster != null && caster.level() == level) {
                from = origin(caster, target, random, height);
            } else {
                double az = random.nextDouble() * Mth.TWO_PI;
                from = target.add(Math.cos(az) * height * 0.7, height, Math.sin(az) * height * 0.7);
            }
            // a slant, so it streaks across the sky instead of dropping straight
            double az = random.nextDouble() * Mth.TWO_PI;
            from = from.add(Math.cos(az) * height * 0.5, 0, Math.sin(az) * height * 0.5);
            broadcast(level, FirmamentPacket.meteor(from, target, travel, size, seed));
            later(travel, () -> impact(level, owner, target, crater));
        });
    }

    /**
     * The meteor lands: the crater opens outward from the impact (written straight into the chunk
     * sections over the next ticks), the ground around is thrown into the air, and everything
     * caught near is struck down and flung away. The caller is spared.
     */
    static void impact(ServerLevel level, UUID owner, Vec3 at, int radius) {
        ServerPlayer caster = level.getServer().getPlayerList().getPlayer(owner);
        Entity actor = caster != null && caster.level() == level ? caster : null;
        // the Limbo's protected ground is not dug straight through
        if (!io.github.miguellopesdel.rangi.limbo.Limbo.isLimbo(level)) {
            CraterCarver.start(level, BlockPos.containing(at), radius, Math.max(10, radius / 8));
        }
        double reach = radius * 1.3;
        for (Entity e : level.getEntities(actor, new AABB(at, at).inflate(reach), x -> x instanceof LivingEntity)) {
            if (e.getUUID().equals(owner)) continue;
            LivingEntity living = (LivingEntity) e;
            double near = 1 - Math.min(1, e.position().distanceTo(at) / reach);
            float damage = (float) Math.max(METEOR_FLOOR * near, living.getMaxHealth() * METEOR_SHARE * near);
            living.invulnerableTime = 0;
            living.hurt(actor != null ? level.damageSources().indirectMagic(actor, actor) : level.damageSources().magic(), Math.max(damage, 20.0F));
            if (near > 0.5 && living.isAlive()) {
                // the inner half of the crater: nothing there survives
                living.invulnerableTime = 0;
                living.hurt(level.damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            }
            Vec3 away = e.position().subtract(at);
            double push = Math.max(0.5, 3.0 * (1 - away.length() / (radius * 1.3)));
            away = away.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : away.normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(away.x * push, 0.8 + push * 0.5, away.z * push));
            e.hurtMarked = true;
            living.setSecondsOnFire(10);
        }
        debris(level, at, radius, actor);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.WEATHER, Math.max(8.0F, radius), 0.5F);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 10000.0F, 0.5F);
        broadcast(level, FirmamentPacket.impact(at, radius));
    }

    /** The ground thrown up around the crater, flying out and landing where it falls. */
    private static void debris(ServerLevel level, Vec3 at, int radius, Entity actor) {
        RandomSource random = level.random;
        int pieces = Math.min(120, radius * 2);
        for (int i = 0; i < pieces; i++) {
            double a = random.nextDouble() * Mth.TWO_PI, r = radius * (0.85 + random.nextDouble() * 0.3);
            int x = Mth.floor(at.x + Math.cos(a) * r), z = Mth.floor(at.z + Math.sin(a) * r);
            if (!level.hasChunkAt(new BlockPos(x, 0, z))) continue; // never load or generate land for a clod
            BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1 - random.nextInt(2), z);
            BlockState state = level.getBlockState(p);
            if (state.isAir() || state.getDestroySpeed(level, p) < 0 || state.hasBlockEntity() || !state.getFluidState().isEmpty()) continue;
            if (!LimboProtection.allowed(level, p, actor)) continue;
            FallingBlockEntity piece = FallingBlockEntity.fall(level, p, state);
            piece.dropItem = false;
            double speed = (0.5 + random.nextDouble() * 0.8) * Math.min(4.0, 1 + radius / 60.0);
            piece.setDeltaMovement(Math.cos(a) * speed, 0.8 + random.nextDouble() * 1.2 * Math.min(3.0, 1 + radius / 80.0), Math.sin(a) * speed);
            piece.hurtMarked = true;
        }
    }

    // ------------------------------------------------------------------ time and weather

    private static void sweepTime(ServerPlayer player, boolean back) {
        ServerLevel level = player.serverLevel();
        if (level.dimensionType().hasFixedTime()) {
            tell(player, "rangi.message.firmament_no_time");
            return;
        }
        long from = level.getDayTime();
        long day = Math.floorMod(from, 24000L), start = from - day;
        long to;
        if (back) to = from - 12000L;
        else to = day < 12000L ? start + 13000L : start + 24000L + 1000L;
        SWEEPS.put(level.dimension(), new Sweep(from, to, now, TIME_SWEEP));
        broadcast(level, FirmamentPacket.time(from, to, TIME_SWEEP));
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, back ? 0.5F : 1.5F);
        tell(player, back ? "rangi.message.firmament_time_back" : (day < 12000L ? "rangi.message.firmament_to_night" : "rangi.message.firmament_to_day"));
    }

    private static void cycleWeather(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        String key;
        if (level.isThundering()) {
            level.setWeatherParameters(12000, 0, false, false);
            key = "rangi.message.firmament_clear";
        } else if (level.isRaining()) {
            level.setWeatherParameters(0, 12000, true, true);
            key = "rangi.message.firmament_thunder";
        } else {
            level.setWeatherParameters(0, 12000, true, false);
            key = "rangi.message.firmament_rain";
        }
        tell(player, key);
    }

    // ------------------------------------------------------------------ aurora

    private static int[] aurora(ResourceKey<Level> dim) {
        return AURORAS.computeIfAbsent(dim, k -> new int[]{0, 0});
    }

    private static void toggleAurora(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int[] a = aurora(level.dimension());
        a[0] = a[0] == 0 ? 1 : 0;
        broadcast(level, FirmamentPacket.aurora(a[0] == 1, a[1]));
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.5F, a[0] == 1 ? 1.2F : 0.6F);
        tell(player, a[0] == 1 ? "rangi.message.firmament_aurora_on" : "rangi.message.firmament_aurora_off");
    }

    private static void nextPalette(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int[] a = aurora(level.dimension());
        a[1] = (a[1] + 1) % PALETTES;
        if (a[0] == 0) a[0] = 1;
        broadcast(level, FirmamentPacket.aurora(true, a[1]));
        tell(player, "rangi.message.firmament_palette", Component.translatable("rangi.firmament.palette." + a[1]));
    }

    // ------------------------------------------------------------------ ticking and syncing

    private static void later(int ticks, Runnable action) {
        DELAYED.add(new Delayed(now + Math.max(0, ticks), action));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        now++;
        if (!DELAYED.isEmpty()) {
            List<Delayed> due = new ArrayList<>();
            for (Iterator<Delayed> it = DELAYED.iterator(); it.hasNext(); ) {
                Delayed d = it.next();
                if (d.at() <= now) {
                    due.add(d);
                    it.remove();
                }
            }
            for (Delayed d : due) d.action().run();
        }
        if (!SWEEPS.isEmpty()) {
            MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            for (Iterator<Map.Entry<ResourceKey<Level>, Sweep>> it = SWEEPS.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<ResourceKey<Level>, Sweep> e = it.next();
                ServerLevel level = server == null ? null : server.getLevel(e.getKey());
                Sweep s = e.getValue();
                float f = Mth.clamp((now - s.start()) / (float) s.duration(), 0.0F, 1.0F);
                if (level != null) level.setDayTime(s.from() + (long) ((s.to() - s.from()) * ease(f)));
                if (f >= 1.0F) it.remove();
            }
        }
    }

    /** Slow at both ends, fast in the middle: the sky speeds up and settles. */
    public static float ease(float f) {
        return f * f * (3.0F - 2.0F * f);
    }

    /** Someone arriving in a dimension learns what its sky is showing. */
    private static void sync(ServerPlayer player) {
        ResourceKey<Level> dim = player.level().dimension();
        for (Map.Entry<UUID, Rift> e : RIFTS.entrySet()) {
            if (e.getValue().dimension() == dim) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                        FirmamentPacket.riftOpen(idOf(e.getKey()), e.getValue().pos(), e.getValue().seed()));
            }
        }
        if (dim == Hyperspace.SPACE) syncReturns(player);
        int[] a = AURORAS.get(dim);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), FirmamentPacket.aurora(a != null && a[0] == 1, a == null ? 0 : a[1]));
    }

    /** Someone out in the space sees the ways back: one under every open rift. */
    static void syncReturns(ServerPlayer player) {
        for (Map.Entry<UUID, Rift> e : RIFTS.entrySet()) {
            Vec3 p = e.getValue().pos();
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    FirmamentPacket.riftReturn(idOf(e.getKey()), new Vec3(p.x, Hyperspace.RETURN_Y, p.z), e.getValue().seed()));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    /** Back from death, perhaps in another world: its sky told as on any other arrival. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) closeRift(player, false);
    }

    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        RIFTS.clear();
        AURORAS.clear();
        SWEEPS.clear();
        DELAYED.clear();
    }
}
