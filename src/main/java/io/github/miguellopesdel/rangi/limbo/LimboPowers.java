package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.LimboMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Limbo's variants (see {@link LimboMode}): crossing with your own or by a shortcut, a way into
 * any dimension, exile, the fail-safe refuge. The rift and the archive live in their own classes.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LimboPowers {
    /** How far from home the exiled are left (blocks), unless you want them at home. */
    public static final int EXILE_DISTANCE = 12000;
    /** World blocks per Limbo block on a shortcut. */
    public static final int SHORTCUT_SCALE = 16;
    /** The refuge's recharge: five minutes. */
    public static final int REFUGE_COOLDOWN = 5 * 60 * 20;
    private static final double ENTOURAGE_RADIUS = 10.0;
    private static final String EXILE = "rangi:exile";
    /** The tag an exiled creature carries (where it was taken from, and whose exile it is). */
    public static final String EXILE_TAG = EXILE;
    private static final String REFUGE = "rangi:limbo_refuge";
    private static final String REFUGE_AT = "rangi:limbo_refuge_at";

    private LimboPowers() {
    }

    public static LimboMode mode(Player player) {
        return LimboMode.byId(RangiPowers.mode(player, RangiAbility.LIMBO));
    }

    public static void cycleMode(ServerPlayer player) {
        LimboMode next = LimboMode.byId((mode(player).ordinal() + 1) % LimboMode.values().length);
        RangiPowers.setMode(player, RangiAbility.LIMBO, next.ordinal());
        player.displayClientMessage(Component.translatable("rangi.message.limbo_mode",
                Component.translatable("rangi.limbo_mode." + next.name().toLowerCase())).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** V. */
    public static void use(ServerPlayer player) {
        switch (mode(player)) {
            case CROSS -> Limbo.toggle(player);
            case ENTOURAGE -> crossWithEntourage(player);
            case SHORTCUT -> shortcut(player);
            case PORTAL -> portalMenu(player);
            case EXILE -> exileAimed(player);
            case RIFT -> LimboRift.open(player);
            case ARCHIVE -> LimboArchive.mark(player);
            case MANIFEST -> LimboArchive.manifest(player);
            case REFUGE -> toggleRefuge(player);
        }
    }

    /** R. */
    public static void secondary(ServerPlayer player) {
        switch (mode(player)) {
            case EXILE -> bringBackExiles(player);
            case ARCHIVE -> LimboArchive.cancel(player);
            default -> {
            }
        }
    }

    private static boolean inLimbo(Entity e) {
        return Limbo.isLimbo(e.level());
    }

    // ------------------------------------------------------------------ crossing with your own

    /** Those who come along: your pets, what you lead or ride, and players crouching beside you. */
    static List<Entity> entourage(ServerPlayer player) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : player.level().getEntities(player, player.getBoundingBox().inflate(ENTOURAGE_RADIUS), Entity::isAlive)) {
            boolean own = e instanceof OwnableEntity pet && player.getUUID().equals(pet.getOwnerUUID())
                    || e instanceof Mob mob && mob.getLeashHolder() == player
                    || player.getVehicle() == e
                    || e instanceof ServerPlayer other && other.isShiftKeyDown() && !other.isSpectator();
            if (own) {
                out.add(e);
            }
        }
        return out;
    }

    static void crossWithEntourage(ServerPlayer player) {
        List<Entity> along = entourage(player);
        List<Vec3> offsets = new ArrayList<>();
        for (Entity e : along) {
            Vec3 d = e.position().subtract(player.position());
            offsets.add(d.lengthSqr() > 9 ? d.normalize().scale(3) : d); // gathered close around you
        }
        ResourceKey<Level> before = player.level().dimension();
        Limbo.toggle(player);
        if (player.level().dimension() == before) {
            return; // did not cross
        }
        ServerLevel there = player.serverLevel();
        for (int i = 0; i < along.size(); i++) {
            Entity e = along.get(i);
            if (e.isAlive() && e.level().dimension() == before) {
                Limbo.carry(e, there, player.position().add(offsets.get(i).x, 0.1, offsets.get(i).z), e.getYRot(), e.getXRot());
            }
        }
        if (!along.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_entourage", along.size()).withStyle(ChatFormatting.DARK_PURPLE), true);
        }
    }

    // ------------------------------------------------------------------ shortcut

    /**
     * Where a shortcut leads: from the place you came in by, as far again for every step you took
     * in the Limbo away from home, times {@link #SHORTCUT_SCALE}.
     */
    public static Vec3 shortcutExit(Vec3 cameFrom, Vec3 inLimbo, Vec3 home) {
        return new Vec3(cameFrom.x + (inLimbo.x - home.x) * SHORTCUT_SCALE, cameFrom.y, cameFrom.z + (inLimbo.z - home.z) * SHORTCUT_SCALE);
    }

    static Vec3 homePoint(ServerPlayer player) {
        long[] home = LimboData.get(player.server).home();
        BlockPos spawn = LimboStructures.spawn();
        return new Vec3(home[0] + spawn.getX() + 0.5, spawn.getY(), home[1] + spawn.getZ() + 0.5);
    }

    static void shortcut(ServerPlayer player) {
        if (!inLimbo(player)) {
            Limbo.toggle(player); // in by the usual way: the shortcut is the way out
            return;
        }
        CompoundTag back = Limbo.returnPoint(player);
        ServerLevel target = back == null ? null
                : player.server.getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, ResourceLocation.tryParse(back.getString("dim"))));
        if (target == null || Limbo.isLimbo(target)) {
            Limbo.toggle(player);
            return;
        }
        Vec3 exit = shortcutExit(new Vec3(back.getDouble("x"), back.getDouble("y"), back.getDouble("z")), player.position(), homePoint(player));
        Vec3 at = safeSpot(target, Mth.floor(exit.x), Mth.floor(exit.z));
        Limbo.leaveTo(player, target, at);
        player.displayClientMessage(Component.translatable("rangi.message.limbo_shortcut", (int) at.x, (int) at.z).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /**
     * A place to stand in a dimension, near a column: the surface (or, under a ceiling like the
     * Nether's, the first open floor from below). Over lava or in nothing, an obsidian step.
     */
    public static Vec3 safeSpot(ServerLevel level, int x, int z) {
        var border = level.getWorldBorder();
        x = Mth.clamp(x, (int) border.getMinX() + 2, (int) border.getMaxX() - 2);
        z = Mth.clamp(z, (int) border.getMinZ() + 2, (int) border.getMaxZ() - 2);
        level.getChunk(x >> 4, z >> 4); // load (or make) the place
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int y;
        if (level.dimensionType().hasCeiling()) {
            y = Integer.MIN_VALUE;
            int top = level.getMinBuildHeight() + level.dimensionType().logicalHeight() - 3;
            for (int at = level.getMinBuildHeight() + 1; at < top; at++) {
                if (standable(level, p.set(x, at - 1, z)) && open(level, p.set(x, at, z)) && open(level, p.set(x, at + 1, z))) {
                    y = at;
                    break;
                }
            }
            if (y == Integer.MIN_VALUE) {
                y = level.getMinBuildHeight() + 64;
            }
        } else {
            y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y <= level.getMinBuildHeight()) {
                y = Math.max(level.getSeaLevel(), level.getMinBuildHeight() + 1) + 1;
            }
        }
        BlockPos below = new BlockPos(x, y - 1, z);
        if (!standable(level, below)) {
            level.setBlock(below, Blocks.OBSIDIAN.defaultBlockState(), 3); // a step over lava, water or nothing
        }
        for (int dy = 0; dy < 2; dy++) {
            BlockPos head = new BlockPos(x, y + dy, z);
            if (!open(level, head)) {
                level.destroyBlock(head, true);
            }
        }
        return new Vec3(x + 0.5, y, z + 0.5);
    }

    private static boolean standable(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return !s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty();
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty();
    }

    // ------------------------------------------------------------------ a way into any dimension

    static void portalMenu(ServerPlayer player) {
        if (!inLimbo(player)) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_portal_outside").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        List<String> dims = new ArrayList<>();
        for (ResourceKey<Level> key : player.server.levelKeys()) {
            if (key != ModWorldgen.LIMBO) {
                dims.add(key.location().toString());
            }
        }
        io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new io.github.miguellopesdel.rangi.network.LimboPortalListPacket(dims));
    }

    /** Opens the way into a dimension and steps through it. */
    public static void portalTo(ServerPlayer player, String dimension) {
        if (!inLimbo(player) || !RangiPowers.can(player, RangiAbility.LIMBO) || mode(player) != LimboMode.PORTAL) {
            return;
        }
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        ServerLevel target = id == null ? null : player.server.getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, id));
        if (target == null || Limbo.isLimbo(target)) {
            return;
        }
        Vec3 at;
        if (target.dimension() == Level.END) {
            ServerLevel.makeObsidianPlatform(target);
            BlockPos p = ServerLevel.END_SPAWN_POINT;
            at = new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        } else {
            BlockPos spawn = target.getSharedSpawnPos();
            at = safeSpot(target, spawn.getX(), spawn.getZ());
        }
        LimboRift.flash(player.serverLevel(), player.position().add(player.getLookAngle().multiply(1, 0, 1).normalize().scale(1.5)).add(0, 1.2, 0),
                player.getYRot(), 30);
        Limbo.leaveTo(player, target, at);
        player.displayClientMessage(Component.translatable("rangi.message.limbo_portal", dimension).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    // ------------------------------------------------------------------ exile

    /** The exile ground of this world's Limbo: a bare platform far out from home, made if missing. */
    public static Vec3 exileGround(ServerLevel limbo, UUID owner) {
        long[] home = LimboData.get(limbo.getServer()).home();
        double angle = (owner.getLeastSignificantBits() & 0xFFFF) / 65536.0 * Mth.TWO_PI;
        int x = (int) (home[0] + Math.cos(angle) * EXILE_DISTANCE), z = (int) (home[1] + Math.sin(angle) * EXILE_DISTANCE);
        int y = 64;
        // the exile ground stays loaded, like a prison: those left there go on living (and dying)
        // there, and can always be found to be brought back
        for (int cx = (x - 3) >> 4; cx <= (x + 3) >> 4; cx++) {
            for (int cz = (z - 3) >> 4; cz <= (z + 3) >> 4; cz++) {
                limbo.setChunkForced(cx, cz, true);
            }
        }
        limbo.getChunk(x >> 4, z >> 4);
        LimboProtection.internal(() -> {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos p = new BlockPos(x + dx, y - 1, z + dz);
                    if (limbo.getBlockState(p).isAir()) {
                        limbo.setBlock(p, (Math.abs(dx) == 3 || Math.abs(dz) == 3 ? Blocks.CRYING_OBSIDIAN : Blocks.POLISHED_BLACKSTONE).defaultBlockState(), 2);
                    }
                }
            }
        });
        return new Vec3(x + 0.5, y, z + 0.5);
    }

    static void exileAimed(ServerPlayer player) {
        LivingEntity target = Targeting.creature(player, 32.0);
        if (target == null) {
            // nothing aimed at: look over the ones already exiled instead
            LimboExiles.sendList(player);
            return;
        }
        // crouching: you want them at your home, not out on the exile ground
        if (exile(player, target, player.isShiftKeyDown()) != null) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_exiled", target.getDisplayName()).withStyle(ChatFormatting.DARK_PURPLE), true);
        }
    }

    /**
     * Throws an entity into the Limbo (far out on the exile ground, or at your home), remembering
     * where it came from so you can bring it back. Returns it as it arrives there, or null.
     */
    public static Entity exile(ServerPlayer owner, Entity target, boolean toHome) {
        ServerLevel limbo = owner.server.getLevel(ModWorldgen.LIMBO);
        if (limbo == null || target == owner || !target.isAlive()) {
            return null;
        }
        CompoundTag from = new CompoundTag();
        from.putUUID("owner", owner.getUUID());
        from.putString("dim", target.level().dimension().location().toString());
        from.putDouble("x", target.getX());
        from.putDouble("y", target.getY());
        from.putDouble("z", target.getZ());
        if (!target.getPersistentData().contains(EXILE)) {
            target.getPersistentData().put(EXILE, from); // the first place it was taken from
        }
        Vec3 ground = toHome ? homePoint(owner) : exileGround(limbo, owner.getUUID());
        Vec3 at = ground.add(limbo.random.nextInt(5) - 2, 0, limbo.random.nextInt(5) - 2);
        Vec3 was = target.position().add(0, target.getBbHeight() / 2, 0);
        ServerLevel wasLevel = (ServerLevel) target.level();
        Entity arrived = Limbo.carry(target, limbo, at, target.getYRot(), target.getXRot());
        if (arrived == null) {
            return null;
        }
        if (arrived instanceof Mob mob) {
            mob.setPersistenceRequired(); // left there, it does not simply vanish
        }
        CompoundTag first = arrived.getPersistentData().getCompound(EXILE);
        LimboExiles.remember(owner, arrived, toHome, first.getString("dim"),
                new Vec3(first.getDouble("x"), first.getDouble("y"), first.getDouble("z")));
        wasLevel.sendParticles(ParticleTypes.REVERSE_PORTAL, was.x, was.y, was.z, 40, 0.4, 0.6, 0.4, 0.2);
        wasLevel.playSound(null, was.x, was.y, was.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), SoundSource.PLAYERS, 1.0F, 0.5F);
        return arrived;
    }

    /** How far R in exile mode reaches when choosing where the exiles come back. */
    private static final double RELEASE_REACH = 64.0;

    /** R in exile mode: everyone you exiled comes back out where you are aiming (even from unloaded ground). */
    static void bringBackExiles(ServerPlayer player) {
        int back = LimboExiles.bringAll(player);
        player.displayClientMessage(Component.translatable("rangi.message.limbo_exiles_back", back).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** The exile screen's "bring them all". */
    public static void secondaryBringAll(ServerPlayer player) {
        bringBackExiles(player);
    }

    public static Vec3 releasePointOf(ServerPlayer player) {
        return releasePoint(player);
    }

    public static Vec3 freeSpotFor(ServerLevel level, Entity e, Vec3 aim) {
        return freeSpot(level, e, aim);
    }

    /** Where the player is aiming: on top of the block face looked at, or the end of the reach in the air. */
    private static Vec3 releasePoint(ServerPlayer player) {
        net.minecraft.world.phys.HitResult hit = player.pick(RELEASE_REACH, 1.0F, false);
        if (hit instanceof net.minecraft.world.phys.BlockHitResult block && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return Vec3.atBottomCenterOf(block.getBlockPos().relative(block.getDirection()));
        }
        return hit.getLocation();
    }

    /** A spot near the aim where this entity fits (spread a little, raised out of blocks), else the aim itself. */
    private static Vec3 freeSpot(ServerLevel level, Entity e, Vec3 aim) {
        Vec3 near = aim.add(level.random.nextInt(5) - 2, 0, level.random.nextInt(5) - 2);
        for (Vec3 base : new Vec3[]{near, aim}) {
            for (int up = 0; up <= 6; up++) {
                Vec3 at = base.add(0, up, 0);
                if (level.noCollision(e.getDimensions(e.getPose()).makeBoundingBox(at))) {
                    return at;
                }
            }
        }
        return aim;
    }

    /** Whether this entity is someone's exile. */
    public static boolean exiled(Entity e) {
        return e.getPersistentData().contains(EXILE);
    }

    // ------------------------------------------------------------------ refuge

    private static CompoundTag kept(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    public static boolean refuge(Player player) {
        return kept(player).getBoolean(REFUGE);
    }

    public static void setRefuge(Player player, boolean on) {
        CompoundTag kept = kept(player);
        kept.putBoolean(REFUGE, on);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, kept);
    }

    static void toggleRefuge(ServerPlayer player) {
        boolean on = !refuge(player);
        setRefuge(player, on);
        player.displayClientMessage(Component.translatable(on ? "rangi.message.limbo_refuge_on" : "rangi.message.limbo_refuge_off")
                .withStyle(on ? ChatFormatting.DARK_PURPLE : ChatFormatting.GRAY), true);
    }

    /** Ticks until the refuge can save again (0: ready). */
    public static long refugeWait(ServerPlayer player) {
        // never used: ready (not "used at the world's first tick", which in a new world would still be recharging)
        if (!kept(player).contains(REFUGE_AT)) return 0;
        long at = kept(player).getLong(REFUGE_AT);
        return Math.max(0, at + REFUGE_COOLDOWN - player.server.overworld().getGameTime());
    }

    /**
     * A death outside the Limbo, with the refuge on and recharged: it does not happen; the Limbo
     * pulls you in instead, at half a heart. (Absolute damage, the Cosmic Eye's, still kills.)
     */
    public static boolean trySave(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
        if (!consumeRefuge(player, source)) {
            return false;
        }
        // after the death is turned away, not in the middle of it
        player.server.tell(new net.minecraft.server.TickTask(player.server.getTickCount(), () -> {
            if (player.isAlive() && !Limbo.isLimbo(player.level())) {
                Limbo.enter(player);
                player.displayClientMessage(Component.translatable("rangi.message.limbo_refuge_saved").withStyle(ChatFormatting.DARK_PURPLE), false);
            }
        }));
        return true;
    }

    /** The refuge's part that turns the death away (charge spent, half a heart). Returns whether it could. */
    public static boolean consumeRefuge(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
        if (!refuge(player) || !RangiPowers.can(player, RangiAbility.LIMBO) || Limbo.isLimbo(player.level())
                || source.is(io.github.miguellopesdel.rangi.registry.ModDamageTypes.ABSOLUTE) || refugeWait(player) > 0) {
            return false;
        }
        CompoundTag kept = kept(player);
        kept.putLong(REFUGE_AT, player.server.overworld().getGameTime());
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, kept);
        io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> player.setHealth(1.0F));
        player.clearFire();
        player.fallDistance = 0;
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !io.github.miguellopesdel.rangi.heart.Rebirth.dying(player) && trySave(player, event.getSource())) {
            event.setCanceled(true);
        }
    }
}
