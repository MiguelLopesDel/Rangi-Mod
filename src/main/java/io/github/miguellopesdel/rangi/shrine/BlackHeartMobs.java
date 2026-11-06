package io.github.miguellopesdel.rangi.shrine;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.BlackHeartMobPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModShrine;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

/**
 * Black-hearted creatures: rare monsters that carry a fragment of a black soul. They turn toward
 * the nearest shrine and trail its light that way; killed, they leave the fragment.
 *
 * <p>They come for one player at a time: each fragment that player takes makes the next one come
 * sooner (see {@link #spawnChance}), until the player finds a heart.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class BlackHeartMobs {
    public static final String TAG = "rangi:black_heart";
    private static final String FOR = "rangi:black_heart_for";
    private static final String TARGET = "rangi:black_heart_target";
    /** How often each player gets a chance of one coming. */
    public static final int CHECK_TICKS = 600;
    private static final int MAX_NEAR = 2;
    private static final Vector3f PURPLE = new Vector3f(0.55F, 0.1F, 0.9F);
    private static final UUID HEALTH_ID = UUID.fromString("1b8f7a33-62c4-4d5b-9b0e-3f4c0e2d8a71");
    private static final List<EntityType<? extends Mob>> KINDS = List.of(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER);

    private BlackHeartMobs() {
    }

    /**
     * Chance, per check (every 30 s), that one comes for a player with this many fragments:
     * about once in half an hour with none, and quadratically sooner with each fragment
     * (1: ~9 min, 2: ~4 min, 3: ~2.5 min, ... at most 60%, about once a minute).
     */
    public static double spawnChance(int fragments) {
        double f = Math.max(0, fragments);
        return Math.min(0.6, (1 + f) * (1 + f) / 60.0);
    }

    public static boolean isBlackHearted(Entity e) {
        return e.getPersistentData().getBoolean(TAG);
    }

    /** Turns a mob into a black-hearted one (for the given player). */
    public static void mark(Mob mob, UUID forPlayer) {
        CompoundTag data = mob.getPersistentData();
        data.putBoolean(TAG, true);
        if (forPlayer != null) {
            data.putUUID(FOR, forPlayer);
        }
        // a black hood: keeps the undead from burning in the sun, never drops
        ItemStack hood = new ItemStack(Items.LEATHER_HELMET);
        ((DyeableLeatherItem) Items.LEATHER_HELMET).setColor(hood, 0x1A1420);
        hood.getOrCreateTag().putBoolean("Unbreakable", true);
        mob.setItemSlot(EquipmentSlot.HEAD, hood);
        mob.setDropChance(EquipmentSlot.HEAD, 0.0F);
        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(HEALTH_ID) == null) {
            health.addPermanentModifier(new AttributeModifier(HEALTH_ID, "rangi black heart", 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
            mob.setHealth(mob.getMaxHealth());
        }
    }

    // ------------------------------------------------------------------ coming for a player

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % CHECK_TICKS != 0 || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD || level.getDifficulty() == Difficulty.PEACEFUL || Shrines.holdsPackage(player)) {
            return;
        }
        if (level.random.nextDouble() >= spawnChance(RangiPowers.fragments(player))) {
            return;
        }
        int near = level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(96), BlackHeartMobs::isBlackHearted).size();
        if (near < MAX_NEAR) {
            spawnFor(level, player);
        }
    }

    /** One comes for the player, 24 to 40 blocks away on open ground. Returns it, or null. */
    public static Mob spawnFor(ServerLevel level, ServerPlayer player) {
        for (int attempt = 0; attempt < 12; attempt++) {
            double a = level.random.nextDouble() * Mth.TWO_PI;
            double d = 24 + level.random.nextDouble() * 16;
            int x = Mth.floor(player.getX() + Math.cos(a) * d), z = Mth.floor(player.getZ() + Math.sin(a) * d);
            if (!level.hasChunkAt(new BlockPos(x, 0, z))) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos at = new BlockPos(x, y, z);
            if (!level.getBlockState(at.below()).isSolid() || !level.getFluidState(at).isEmpty() || Math.abs(y - player.getY()) > 24) {
                continue;
            }
            EntityType<? extends Mob> kind = KINDS.get(level.random.nextInt(KINDS.size()));
            Mob mob = kind.create(level);
            if (mob == null) {
                return null;
            }
            mob.moveTo(x + 0.5, y, z + 0.5, level.random.nextFloat() * 360F, 0);
            if (!level.noCollision(mob)) {
                continue;
            }
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null, null);
            mark(mob, player.getUUID());
            level.addFreshEntity(mob);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 1.5F, 0.6F);
            return mob;
        }
        return null;
    }

    // ------------------------------------------------------------------ pointing the way

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide() || mob.tickCount % 10 != 0 || !isBlackHearted(mob)) {
            return;
        }
        ServerLevel level = (ServerLevel) mob.level();
        BlockPos shrine = target(level, mob);
        if (shrine == null) {
            return;
        }
        Vec3 chest = mob.position().add(0, mob.getBbHeight() * 0.6, 0);
        Vec3 dir = new Vec3(shrine.getX() + 0.5 - chest.x, 0, shrine.getZ() + 0.5 - chest.z).normalize();
        // with no one to fight, it stands looking toward its heart
        if (mob.getTarget() == null) {
            mob.getLookControl().setLookAt(chest.x + dir.x * 16, mob.getEyeY(), chest.z + dir.z * 16);
        }
        for (int i = 1; i <= 6; i++) {
            Vec3 p = chest.add(dir.scale(0.35 * i + mob.getBbWidth() * 0.5));
            level.sendParticles(new DustParticleOptions(PURPLE, 0.7F), p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
        }
        if (mob.tickCount % 40 == 0) {
            level.sendParticles(ParticleTypes.SCULK_SOUL, chest.x, chest.y, chest.z, 1, 0.1, 0.1, 0.1, 0.02);
        }
    }

    /** The shrine this one points at, worked out once and kept on it. */
    private static BlockPos target(ServerLevel level, Mob mob) {
        CompoundTag data = mob.getPersistentData();
        if (data.contains(TARGET) && mob.tickCount % 1200 != 0) {
            return BlockPos.of(data.getLong(TARGET));
        }
        BlockPos found = Shrines.nearest(level, mob.blockPosition()).orElse(null);
        if (found == null) {
            data.remove(TARGET);
            return null;
        }
        data.putLong(TARGET, found.asLong());
        return found;
    }

    // ------------------------------------------------------------------ the fragment

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide() || !isBlackHearted(mob)
                || !(event.getSource().getEntity() instanceof ServerPlayer killer)) {
            return;
        }
        mob.spawnAtLocation(new ItemStack(ModShrine.BLACK_SOUL_FRAGMENT.get()));
        RangiPowers.addFragment(killer);
        ServerLevel level = (ServerLevel) mob.level();
        level.sendParticles(ParticleTypes.SCULK_SOUL, mob.getX(), mob.getY() + mob.getBbHeight() * 0.6, mob.getZ(), 20, 0.3, 0.3, 0.3, 0.05);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.HOSTILE, 0.8F, 1.4F);
        if (!Shrines.holdsPackage(killer)) {
            killer.displayClientMessage(Component.translatable("rangi.message.fragment_taken", RangiPowers.fragments(killer))
                    .withStyle(ChatFormatting.DARK_PURPLE), true);
        }
    }

    // ------------------------------------------------------------------ client sync

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && isBlackHearted(event.getTarget())) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new BlackHeartMobPacket(event.getTarget().getId()));
        }
    }

    /** For tests: black-hearted mobs near a point. */
    public static List<Mob> near(ServerLevel level, Vec3 at, double radius) {
        return level.getEntitiesOfClass(Mob.class, new AABB(at, at).inflate(radius), BlackHeartMobs::isBlackHearted);
    }
}
