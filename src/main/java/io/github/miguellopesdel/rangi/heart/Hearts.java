package io.github.miguellopesdel.rangi.heart;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.AbilityStatePacket;
import io.github.miguellopesdel.rangi.network.HeartLinkFxPacket;
import io.github.miguellopesdel.rangi.network.HeartSyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

/** The Heart ability: placing Rangi's heart in creatures and players. */
public final class Hearts {
    /** Marker on the bearer (players: under PlayerPersisted, so it survives respawn). */
    public static final String TAG = "rangi:heart";
    /** Damage types that ignore defence or protection; editable data tag. */
    public static final TagKey<DamageType> SUPERIOR = TagKey.create(Registries.DAMAGE_TYPE, Rangi.id("superior"));
    public static final ResourceKey<DamageType> TRANSFER = ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("heart_transfer"));
    public static final ResourceKey<DamageType> TRANSFER_SUPERIOR =
            ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("heart_transfer_superior"));
    private static final double LINK_RANGE = 64.0;
    private static final float PLAYER_HEALTH_LIMIT = 0.15F;
    private static final float ATTACKER_HEALTH_LIMIT = 0.25F;
    static final Vector3f PURPLE = new Vector3f(0.67F, 0.16F, 1.0F);

    private Hearts() {
    }

    // ------------------------------------------------------------------ marker

    public static boolean isBearer(Entity entity) {
        return marker(entity).hasUUID(TAG);
    }

    private static CompoundTag marker(Entity entity) {
        return entity instanceof Player
                ? entity.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                : entity.getPersistentData();
    }

    static void mark(Entity entity, UUID owner) {
        if (entity instanceof Player) {
            CompoundTag persisted = entity.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            persisted.putUUID(TAG, owner);
            entity.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        } else {
            entity.getPersistentData().putUUID(TAG, owner);
        }
    }

    static void unmark(Entity entity) {
        if (entity instanceof Player) {
            CompoundTag persisted = entity.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
            persisted.remove(TAG);
            entity.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        } else {
            entity.getPersistentData().remove(TAG);
        }
    }

    // ------------------------------------------------------------------ linking

    /** Places the caster's heart in the creature or player under the crosshair. */
    public static void link(ServerPlayer caster) {
        if (!RangiPowers.can(caster, io.github.miguellopesdel.rangi.ability.RangiAbility.HEART)) {
            caster.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        LivingEntity target = crosshairTarget(caster);
        if (target == null) {
            caster.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        // She cannot die, so a heart in her would make its owner unkillable: only her companion may plant one
        if (target instanceof io.github.miguellopesdel.rangi.mistress.ArmsMistress her && her.owner() != caster) {
            caster.displayClientMessage(Component.translatable("rangi.message.heart_refused_amaya", target.getDisplayName())
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        // Players need to be below 15% health; creatures attacking you below 25%
        float ratio = target.getHealth() / Math.max(target.getMaxHealth(), 1.0E-4F);
        float limit = target instanceof Player ? PLAYER_HEALTH_LIMIT : isAttacking(target, caster) ? ATTACKER_HEALTH_LIMIT : 1.01F;
        if (ratio >= limit) {
            caster.displayClientMessage(Component.translatable("rangi.message.heart_needs_weaker", target.getDisplayName(),
                    Math.round(limit * 100)).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        HeartRegistry registry = HeartRegistry.get(caster.server);
        if (isBearer(target) || registry.bond(target.getUUID()) != null) {
            caster.displayClientMessage(Component.translatable("rangi.message.heart_taken", target.getDisplayName())
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        boolean owned = !(target instanceof Player) && Ownership.isOwnedBy(target, caster.getUUID());
        HeartBond bond = new HeartBond(target.getUUID(), caster.getUUID(), target instanceof Player, owned,
                target.level().dimension(), caster.getMaxHealth(), target.getName().getString());
        registry.add(bond);
        mark(target, caster.getUUID());
        if (target instanceof Mob mob) {
            mob.setPersistenceRequired();
        }
        // Only the caster sees it: the animation, the label, the messages
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> caster), new HeartLinkFxPacket(target.getId()));
        caster.displayClientMessage(Component.translatable(owned ? "rangi.message.heart_linked_owned" : "rangi.message.heart_linked",
                target.getDisplayName()).withStyle(ChatFormatting.LIGHT_PURPLE), true);
        syncHeart(target, bond);
        sendState(caster);
    }

    private static LivingEntity crosshairTarget(ServerPlayer caster) {
        Vec3 from = caster.getEyePosition();
        Vec3 end = from.add(caster.getLookAngle().scale(LINK_RANGE));
        Vec3 blockHit = caster.level().clip(new net.minecraft.world.level.ClipContext(from, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, caster)).getLocation();
        double reach = from.distanceTo(blockHit);
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        AABB area = caster.getBoundingBox().expandTowards(caster.getLookAngle().scale(LINK_RANGE)).inflate(2.0);
        for (Entity e : caster.level().getEntities(caster, area, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator())) {
            var hit = e.getBoundingBox().inflate(0.3).clip(from, end);
            if (hit.isPresent()) {
                double d = from.distanceTo(hit.get());
                if (d <= reach + 0.5 && d < bestDist) {
                    bestDist = d;
                    best = (LivingEntity) e;
                }
            }
        }
        return best;
    }

    /** A mob that is hunting the caster, hit them recently, or is angry at them. */
    private static boolean isAttacking(LivingEntity target, ServerPlayer caster) {
        if (target instanceof Mob mob && mob.getTarget() == caster) {
            return true;
        }
        if (caster.getLastHurtByMob() == target && caster.tickCount - caster.getLastHurtByMobTimestamp() < 200) {
            return true;
        }
        return target instanceof net.minecraft.world.entity.NeutralMob neutral
                && caster.getUUID().equals(neutral.getPersistentAngerTarget());
    }

    // ------------------------------------------------------------------ the variants

    /** The Heart's variants on the wheel: plant (damage divided), plant (to a single bearer), pull out, rebirth, rebirth through death. */
    public static final int PLANT_DIVIDE = 0, PLANT_SINGLE = 1, PULL_OUT = 2, REBIRTH = 3, REBIRTH_DEATH = 4, VARIANTS = 5;
    /** What V does (kept in the ability's generic mode): plant, pull out, rebirth or rebirth through death. */
    private static final int DO_PLANT = 0, DO_PULL_OUT = 1, DO_REBIRTH = 2, DO_REBIRTH_DEATH = 3;

    /** The variant in effect: planting shows how damage is spread (the heart mode). */
    public static int variant(Player player) {
        int action = RangiPowers.mode(player, io.github.miguellopesdel.rangi.ability.RangiAbility.HEART);
        return action == DO_PULL_OUT ? PULL_OUT : action == DO_REBIRTH ? REBIRTH : action == DO_REBIRTH_DEATH ? REBIRTH_DEATH
                : RangiPowers.heartMode(player).ordinal();
    }

    /** Picks a variant directly (the wheel), with its message. */
    public static void selectVariant(ServerPlayer player, int variant) {
        var heart = io.github.miguellopesdel.rangi.ability.RangiAbility.HEART;
        switch (variant) {
            case PLANT_DIVIDE, PLANT_SINGLE -> {
                RangiPowers.setMode(player, heart, DO_PLANT);
                RangiPowers.setHeartMode(player, io.github.miguellopesdel.rangi.ability.HeartMode.byId(variant));
            }
            case PULL_OUT -> RangiPowers.setMode(player, heart, DO_PULL_OUT);
            case REBIRTH -> RangiPowers.setMode(player, heart, DO_REBIRTH);
            case REBIRTH_DEATH -> RangiPowers.setMode(player, heart, DO_REBIRTH_DEATH);
            default -> {
                return;
            }
        }
        player.displayClientMessage(Component.translatable("rangi.message.heart_mode",
                Component.translatable("rangi.heart_variant." + variant)).withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** V. */
    public static void use(ServerPlayer player) {
        switch (variant(player)) {
            case PULL_OUT -> pullOut(player);
            case REBIRTH -> Rebirth.request(player, false);
            case REBIRTH_DEATH -> Rebirth.request(player, true);
            default -> link(player);
        }
    }

    /** Pulls your heart back out of the creature or player under the crosshair. */
    public static void pullOut(ServerPlayer caster) {
        LivingEntity target = crosshairTarget(caster);
        if (target == null) {
            caster.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (!pullOut(caster, target)) {
            caster.displayClientMessage(Component.translatable("rangi.message.heart_not_yours", target.getDisplayName()).withStyle(ChatFormatting.GRAY), true);
        }
    }

    /** Pulls your heart out of this bearer. Returns false when it does not carry yours. */
    public static boolean pullOut(ServerPlayer caster, LivingEntity target) {
        HeartRegistry registry = HeartRegistry.get(caster.server);
        HeartBond bond = registry.bond(target.getUUID());
        if (bond == null || !bond.owner.equals(caster.getUUID())) {
            return false;
        }
        registry.remove(target.getUUID());
        unmark(target);
        syncHeart(target, null, caster.getUUID());
        var level = caster.serverLevel();
        var c = target.getBoundingBox().getCenter();
        level.sendParticles(new DustParticleOptions(PURPLE, 1.2F), c.x, c.y, c.z, 24, 0.3, 0.4, 0.3, 0.0);
        level.playSound(null, c.x, c.y, c.z, net.minecraft.sounds.SoundEvents.WARDEN_HEARTBEAT, net.minecraft.sounds.SoundSource.PLAYERS, 1.5F, 0.6F);
        caster.displayClientMessage(Component.translatable("rangi.message.heart_pulled_out", target.getDisplayName()).withStyle(ChatFormatting.LIGHT_PURPLE), true);
        sendState(caster);
        return true;
    }

    public static void cycleMode(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.HEART)) {
            return;
        }
        selectVariant(player, (variant(player) + 1) % VARIANTS);
    }

    // ------------------------------------------------------------------ lookup and sync

    /** The bearer entity if it is loaded (any dimension) or online, else null. */
    public static LivingEntity find(MinecraftServer server, HeartBond bond) {
        if (bond.player) {
            return server.getPlayerList().getPlayer(bond.bearer);
        }
        ServerLevel level = server.getLevel(bond.dimension);
        return level != null && level.getEntity(bond.bearer) instanceof LivingEntity living ? living : null;
    }

    /** Only the heart's owner ever learns about it. */
    public static void syncHeart(Entity bearer, HeartBond bond) {
        syncHeart(bearer, bond, bond != null ? bond.owner : null);
    }

    public static void syncHeart(Entity bearer, HeartBond bond, UUID owner) {
        MinecraftServer server = bearer.getServer();
        ServerPlayer player = server != null && owner != null ? server.getPlayerList().getPlayer(owner) : null;
        if (player == null) {
            return;
        }
        HeartSyncPacket packet = bond == null
                ? HeartSyncPacket.remove(bearer.getId())
                : new HeartSyncPacket(bearer.getId(), bond.heart, bond.maxHeart, false);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void sendState(ServerPlayer player) {
        List<HeartBond> bonds = HeartRegistry.get(player.server).bondsOf(player.getUUID());
        int owned = (int) bonds.stream().filter(b -> b.owned).count();
        // the selection must be an ability the player holds (some only hold a few)
        if (RangiPowers.has(player) && !RangiPowers.can(player, RangiPowers.selected(player))) {
            for (var a : io.github.miguellopesdel.rangi.ability.RangiAbility.values()) {
                if (RangiPowers.can(player, a)) {
                    RangiPowers.select(player, a);
                    break;
                }
            }
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new AbilityStatePacket(
                RangiPowers.has(player) ? RangiPowers.selected(player).ordinal() : -1, RangiPowers.grantedMask(player), RangiPowers.eyeMode(player).ordinal(),
                RangiPowers.heartMode(player).ordinal(), RangiPowers.launchMode(player).ordinal(), bonds.size(), owned,
                RangiPowers.petrifyMode(player).ordinal(), RangiPowers.lawRule(player).ordinal(),
                java.util.Arrays.stream(io.github.miguellopesdel.rangi.ability.RangiAbility.values()).mapToInt(a -> RangiPowers.mode(player, a)).toArray(),
                RangiPowers.timeFlight(player)));
    }
}
