package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.network.ExclusionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authority of Exclusion: an entity taken out of every interaction of the world for a while.
 * It takes and deals no damage, passes through blocks (and does not fall), cannot interact,
 * target or be targeted. Not even the user can hurt it until it is restored.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Exclusion {
    public static final int TICKS = 30 * 20;
    private static final double RANGE = 64.0;

    /** Who excluded it and until when. */
    public record Excluded(UUID owner, long until) {
    }

    private static final Map<UUID, Excluded> EXCLUDED = new ConcurrentHashMap<>();
    private static final String TAG = "rangi:excluded";
    /** Client side: ids of excluded entities (synced). */
    public static final Set<Integer> CLIENT = ConcurrentHashMap.newKeySet();

    private Exclusion() {
    }

    public static boolean excluded(Entity e) {
        return e.level().isClientSide() ? CLIENT.contains(e.getId()) : EXCLUDED.containsKey(e.getUUID());
    }

    /** V: exclude the creature under the crosshair, or restore one you excluded. */
    public static void use(ServerPlayer player) {
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Excluded x = EXCLUDED.get(target.getUUID());
        if (x != null) {
            if (x.owner().equals(player.getUUID())) {
                restore(target);
                player.displayClientMessage(Component.translatable("rangi.message.exclusion_off", target.getDisplayName())
                        .withStyle(ChatFormatting.GRAY), true);
            }
            return;
        }
        exclude(player.getUUID(), target, TICKS);
        player.serverLevel().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.ILLUSIONER_MIRROR_MOVE,
                SoundSource.PLAYERS, 1.0F, 0.6F);
        player.displayClientMessage(Component.translatable("rangi.message.exclusion_on", target.getDisplayName(), TICKS / 20)
                .withStyle(ChatFormatting.GRAY), true);
    }

    public static void exclude(UUID owner, LivingEntity target, int ticks) {
        EXCLUDED.put(target.getUUID(), new Excluded(owner, target.level().getGameTime() + ticks));
        save(target, owner, ticks);
        target.setNoGravity(true);
        if (target instanceof Mob mob) {
            mob.setTarget(null);
        }
        broadcast(target, true);
    }

    private static void save(Entity e, UUID owner, long left) {
        var t = new net.minecraft.nbt.CompoundTag();
        t.putUUID("owner", owner);
        t.putLong("left", left);
        e.getPersistentData().put(TAG, t);
    }

    public static void restore(Entity target) {
        target.getPersistentData().remove(TAG);
        if (EXCLUDED.remove(target.getUUID()) != null) {
            target.setNoGravity(false);
            target.noPhysics = false;
            broadcast(target, false);
            surface(target);
        }
    }

    /** Persistence: an exclusion with no end (or a normal one again). */
    static boolean prolong(Entity target, boolean forever) {
        Excluded x = EXCLUDED.get(target.getUUID());
        if (x == null) {
            return false;
        }
        long until = forever ? Long.MAX_VALUE / 4 : target.level().getGameTime() + TICKS;
        EXCLUDED.put(target.getUUID(), new Excluded(x.owner(), until));
        save(target, x.owner(), until - target.level().getGameTime());
        return true;
    }

    private static void broadcast(Entity e, boolean on) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> e), new ExclusionPacket(e.getId(), on));
    }

    /** Back in the world inside a wall: out to the first free space above. */
    private static void surface(Entity e) {
        var level = e.level();
        for (int dy = 0; dy < 64; dy++) {
            if (level.noCollision(e, e.getBoundingBox().move(0, dy, 0))) {
                if (dy > 0) {
                    if (e instanceof ServerPlayer p) {
                        p.connection.teleport(p.getX(), p.getY() + dy, p.getZ(), p.getYRot(), p.getXRot());
                    } else {
                        e.setPos(e.getX(), e.getY() + dy, e.getZ());
                    }
                }
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        for (var entry : EXCLUDED.entrySet()) {
            Entity e = level.getEntity(entry.getKey());
            if (e == null) {
                continue;
            }
            if (now >= entry.getValue().until() || !e.isAlive()) {
                restore(e);
                continue;
            }
            e.noPhysics = true;
            if (now % 20 == 0) {
                save(e, entry.getValue().owner(), entry.getValue().until() - now);
            }
            Vec3 m = e.getDeltaMovement();
            e.setDeltaMovement(m.x, m.y * 0.5, m.z); // no gravity: it drifts, it does not sink
            if (e instanceof Mob mob && mob.getTarget() != null) {
                mob.setTarget(null);
            }
        }
    }

    // ------------------------------------------------------------------ no interaction at all

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (excluded(event.getEntity()) || attacker != null && excluded(attacker)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        LivingEntity target = event.getNewTarget();
        if (excluded(event.getEntity()) || target != null && excluded(target)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerAttack(AttackEntityEvent event) {
        if (excluded(event.getEntity()) || excluded(event.getTarget())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent event) {
        if (!event.isCancelable()) {
            return;
        }
        boolean target = event instanceof PlayerInteractEvent.EntityInteract ei && excluded(ei.getTarget())
                || event instanceof PlayerInteractEvent.EntityInteractSpecific es && excluded(es.getTarget());
        if (excluded(event.getEntity()) || target) {
            event.setCanceled(true);
        }
    }

    /** Back from a reload: the exclusion picks up where it was (or ends cleanly if its time ran out). */
    @SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (event.getLevel().isClientSide() || !e.getPersistentData().contains(TAG) || EXCLUDED.containsKey(e.getUUID())) {
            return;
        }
        var t = e.getPersistentData().getCompound(TAG);
        long left = t.getLong("left");
        if (left > 0 && e.isAlive()) {
            EXCLUDED.put(e.getUUID(), new Excluded(t.getUUID("owner"), event.getLevel().getGameTime() + left));
            e.setNoGravity(true);
        } else {
            e.getPersistentData().remove(TAG);
            e.setNoGravity(false);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && EXCLUDED.containsKey(event.getTarget().getUUID())) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new ExclusionPacket(event.getTarget().getId(), true));
        }
    }

    /** The world closing: nothing of this one carries into the next opened (kept on the excluded themselves, read back as they load). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        EXCLUDED.clear();
    }
}
