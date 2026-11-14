package io.github.miguellopesdel.rangi.heart;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Rebirth: the heart's way out of a broken state. Instead of letting himself die (and instead of
 * dying, as the hearts would never allow), the user spends one heart and goes through death's
 * processing without death itself: the game rebuilds him the way it does on respawn (a fresh
 * player on the server, a full resync on his client, and every mod told "a new life begins",
 * which is where they clear what they attached to the old one), with nothing lost: inventory,
 * experience, spawn point, place and dimension all come back. Like a death, effects are cleared.
 *
 * Its second form goes through death itself as well: before the new life, the death event fires
 * for the old body, so every mod that keeps score of deaths (and ends what a death ends) sees one.
 * Nothing is lost there either: Rangi's own protections and penalties stay out of it.
 */
public final class Rebirth {
    /** Pressing R twice within this long is needed (a single press only arms it). */
    private static final long CONFIRM_TICKS = 60;
    private static final Map<UUID, Long> ARMED = new HashMap<>();
    /** Players whose rebirth is passing through the death event right now. */
    private static final Set<UUID> DYING = new HashSet<>();

    private Rebirth() {
    }

    /** Whether this player's death event is a rebirth's (not a real death: nothing may stop or take from it). */
    public static boolean dying(Entity entity) {
        return entity instanceof ServerPlayer && DYING.contains(entity.getUUID());
    }

    /** R with the Heart selected: arm, then confirm (the selected rebirth, with or without death). */
    public static void request(ServerPlayer player) {
        request(player, Hearts.variant(player) == Hearts.REBIRTH_DEATH);
    }

    public static void request(ServerPlayer player, boolean throughDeath) {
        long now = player.server.getTickCount();
        Long armed = ARMED.get(player.getUUID());
        List<HeartBond> bonds = HeartRegistry.get(player.server).bondsOf(player.getUUID());
        if (bonds.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.rebirth_no_heart").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (armed == null || now - armed > CONFIRM_TICKS) {
            ARMED.put(player.getUUID(), now);
            player.displayClientMessage(Component.translatable("rangi.message.rebirth_confirm").withStyle(ChatFormatting.DARK_PURPLE), true);
            return;
        }
        ARMED.remove(player.getUUID());
        rebirth(player, bonds, throughDeath);
    }

    static ServerPlayer rebirth(ServerPlayer player, List<HeartBond> bonds) {
        return rebirth(player, bonds, false);
    }

    static ServerPlayer rebirth(ServerPlayer player, List<HeartBond> bonds, boolean throughDeath) {
        var server = player.server;
        // One heart is consumed: the weakest bond is spent, its bearer set free.
        HeartBond spent = bonds.stream().min(Comparator.comparingDouble(b -> b.heart)).orElseThrow();
        HeartRegistry.get(server).remove(spent.bearer);
        LivingEntity bearer = Hearts.find(server, spent);
        if (bearer != null) {
            Hearts.unmark(bearer);
            Hearts.syncHeart(bearer, null, spent.owner);
        }
        // Where he is and what he has: none of it is lost.
        ResourceKey<Level> dimension = player.level().dimension();
        Vec3 at = player.position();
        float yaw = player.getYRot(), pitch = player.getXRot();
        ResourceKey<Level> spawnDimension = player.getRespawnDimension();
        BlockPos spawn = player.getRespawnPosition();
        float spawnAngle = player.getRespawnAngle();
        boolean spawnForced = player.isRespawnForced();
        int level = player.experienceLevel;
        float progress = player.experienceProgress;
        int total = player.totalExperience;
        if (player.isPassenger()) {
            player.stopRiding();
        }
        if (throughDeath) {
            // The old body dies as far as every listener can tell; whatever cancels it, the rebirth goes on.
            DYING.add(player.getUUID());
            try {
                HeartGuard.absolute(() -> ForgeHooks.onLivingDeath(player, player.damageSources().generic()));
            } finally {
                DYING.remove(player.getUUID());
            }
        }
        // No spawn point while respawning, so a respawn anchor's charge is never spent on this.
        player.setRespawnPosition(Level.OVERWORLD, null, 0.0F, false, false);

        // Made anew keeping everything (as out of the End): every mod copies what it keeps on the player too
        // (accessory and pack slots), which on a death's copy it would drop with the body, and no body is
        // dropped here, so it would be lost.
        ServerPlayer fresh = server.getPlayerList().respawn(player, true);
        // The connection must now speak for the new body (vanilla's own respawn does this right
        // after the call); otherwise every packet keeps driving the old one, already removed.
        fresh.connection.player = fresh;

        fresh.getInventory().replaceWith(player.getInventory());
        // (a new body: whole, and fed, as a respawn's)
        fresh.getFoodData().setFoodLevel(20);
        fresh.getFoodData().setSaturation(5.0F);
        fresh.getFoodData().setExhaustion(0.0F);
        fresh.setHealth(fresh.getMaxHealth());
        fresh.experienceProgress = progress;
        fresh.totalExperience = total;
        fresh.setExperienceLevels(level);
        fresh.setRespawnPosition(spawnDimension, spawn, spawnAngle, spawnForced, false);
        ServerLevel back = server.getLevel(dimension);
        if (back != null) {
            fresh.teleportTo(back, at.x, at.y, at.z, yaw, pitch);
        }
        fresh.inventoryMenu.sendAllDataToRemote();
        Hearts.sendState(fresh);
        fresh.serverLevel().playSound(null, at.x, at.y, at.z, SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.8F, 0.6F);
        fresh.displayClientMessage(Component.translatable("rangi.message.rebirth_done", spent.name).withStyle(ChatFormatting.DARK_PURPLE), false);
        return fresh;
    }
}
