package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rangi's Limbo: entered and left only through Rangi's power. Every other way in (portals,
 * /tp, other mods' teleporters) is refused while {@link #PERMITTED} does not contain the entity.
 */
public final class Limbo {
    private static final String RETURN = "rangi:limbo_return";
    /** Entities currently being moved in or out by us. */
    static final Set<UUID> PERMITTED = ConcurrentHashMap.newKeySet();

    private Limbo() {
    }

    public static boolean isLimbo(Level level) {
        return level.dimension() == ModWorldgen.LIMBO;
    }

    /** V with the Limbo ability: enter, or go back to where you came from. */
    public static void toggle(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LIMBO)) {
            player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (isLimbo(player.level())) {
            leave(player);
        } else {
            enter(player);
        }
    }

    /** Into the Limbo at a chosen place (remembering where you came from, if you were outside it). */
    public static void enterAt(ServerPlayer player, ServerLevel limbo, net.minecraft.world.phys.Vec3 at) {
        if (!isLimbo(player.level())) rememberReturn(player);
        teleport(player, limbo, at.x, at.y, at.z, player.getYRot(), player.getXRot());
    }

    static void enter(ServerPlayer player) {
        ServerLevel limbo = player.server.getLevel(ModWorldgen.LIMBO);
        if (limbo == null) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_missing").withStyle(ChatFormatting.RED), true);
            return;
        }
        rememberReturn(player);
        goHome(player, limbo);
    }

    private static void rememberReturn(ServerPlayer player) {
        CompoundTag back = new CompoundTag();
        back.putString("dim", player.level().dimension().location().toString());
        back.putDouble("x", player.getX());
        back.putDouble("y", player.getY());
        back.putDouble("z", player.getZ());
        back.putFloat("yaw", player.getYRot());
        back.putFloat("pitch", player.getXRot());
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put(RETURN, back);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    static void leave(ServerPlayer player) {
        CompoundTag back = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(RETURN);
        ServerLevel target = null;
        if (back.contains("dim")) {
            target = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(back.getString("dim"))));
        }
        if (target == null || isLimbo(target)) {
            target = player.server.overworld();
            var spawn = target.getSharedSpawnPos();
            teleport(player, target, spawn.getX() + 0.5, spawn.getY() + 1, spawn.getZ() + 0.5, player.getYRot(), player.getXRot());
            return;
        }
        teleport(player, target, back.getDouble("x"), back.getDouble("y"), back.getDouble("z"), back.getFloat("yaw"), back.getFloat("pitch"));
    }

    /** To the home Citadel's platform, south of the central spire. */
    public static void goHome(ServerPlayer player, ServerLevel limbo) {
        long[] home = LimboData.get(player.server).home();
        var spawn = LimboStructures.spawn();
        double x = home[0] + spawn.getX() + 0.5;
        double z = home[1] + spawn.getZ() + 0.5;
        limbo.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4); // make sure it exists
        teleport(player, limbo, x, spawn.getY(), z, LimboStructures.spawnYaw(), 0.0F);
    }

    /** A new Citadel far out in the void, which becomes home. */
    public static void replica(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LIMBO)) {
            player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (!LimboArchitecture.CITADEL_ENABLED && LimboStructures.count() == 0) {
            player.displayClientMessage(Component.translatable("rangi.message.limbo_layout_empty")
                    .withStyle(ChatFormatting.YELLOW), false);
            return;
        }
        long[] origin = LimboData.get(player.server).addReplica();
        player.displayClientMessage(Component.translatable("rangi.message.limbo_replica", origin[0], origin[1])
                .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        ServerLevel limbo = player.server.getLevel(ModWorldgen.LIMBO);
        if (limbo != null && isLimbo(player.level())) {
            goHome(player, limbo);
        }
    }

    static void teleport(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        PERMITTED.add(player.getUUID());
        try {
            player.teleportTo(level, x, y, z, yaw, pitch);
        } finally {
            PERMITTED.remove(player.getUUID());
        }
        level.playSound(null, x, y, z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /**
     * Carries any entity (player, creature, item...) to a place, across dimensions if need be,
     * with the Limbo's leave: its gates let it through because Rangi is the one carrying it.
     * Returns the entity as it arrives (another instance, when a non-player changes dimension).
     */
    public static Entity carry(Entity entity, ServerLevel to, net.minecraft.world.phys.Vec3 at, float yaw, float pitch) {
        PERMITTED.add(entity.getUUID());
        try {
            if (entity instanceof ServerPlayer player) {
                player.teleportTo(to, at.x, at.y, at.z, yaw, pitch);
                return player;
            }
            if (entity.level() == to) {
                entity.teleportTo(at.x, at.y, at.z);
                entity.setYRot(yaw);
                return entity;
            }
            return entity.changeDimension(to, new net.minecraftforge.common.util.ITeleporter() {
                @Override
                public net.minecraft.world.level.portal.PortalInfo getPortalInfo(Entity e, ServerLevel dest,
                        java.util.function.Function<ServerLevel, net.minecraft.world.level.portal.PortalInfo> fallback) {
                    return new net.minecraft.world.level.portal.PortalInfo(at, net.minecraft.world.phys.Vec3.ZERO, yaw, pitch);
                }

                @Override
                public boolean playTeleportSound(ServerPlayer player, ServerLevel from, ServerLevel dest) {
                    return false;
                }
            });
        } finally {
            PERMITTED.remove(entity.getUUID());
        }
    }

    /** Where you came into the Limbo from (dimension and position), or null. */
    static CompoundTag returnPoint(ServerPlayer player) {
        CompoundTag back = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(RETURN);
        return back.contains("dim") ? back : null;
    }

    /** Leaves to a chosen place instead of where you came from. */
    static void leaveTo(ServerPlayer player, ServerLevel target, net.minecraft.world.phys.Vec3 at) {
        teleport(player, target, at.x, at.y, at.z, player.getYRot(), player.getXRot());
    }

    public static boolean permitted(Entity entity) {
        return PERMITTED.contains(entity.getUUID());
    }
}
