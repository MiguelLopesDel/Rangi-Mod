package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.network.PrisonSyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimensional Prison: an invisible box around a creature. It keeps moving as it likes inside,
 * but never gets out: walking, flying, knockback, teleports or changing dimension. Ranged attacks
 * are not stopped, so a prisoner can still shoot whoever is outside. Saved on the prisoner.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Prisons {
    private static final String TAG = "rangi:prison";
    public static final double RANGE = 64.0;

    /** One prison: its owner and the box the prisoner cannot leave. */
    public record Prison(UUID owner, AABB box) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("owner", owner);
            t.putDouble("x0", box.minX);
            t.putDouble("y0", box.minY);
            t.putDouble("z0", box.minZ);
            t.putDouble("x1", box.maxX);
            t.putDouble("y1", box.maxY);
            t.putDouble("z1", box.maxZ);
            return t;
        }

        static Prison load(CompoundTag t) {
            return new Prison(t.getUUID("owner"), new AABB(t.getDouble("x0"), t.getDouble("y0"), t.getDouble("z0"),
                    t.getDouble("x1"), t.getDouble("y1"), t.getDouble("z1")));
        }
    }

    /** Prisoners by UUID (loaded ones; unloaded keep the prison in their NBT). */
    private static final Map<UUID, Prison> PRISONS = new ConcurrentHashMap<>();
    /** The dimension each prisoner is held in (for drawing only the owner's current dimension). */
    private static final Map<UUID, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>> WHERE = new ConcurrentHashMap<>();
    /** Owners whose outlines changed and must be resent (flushed once a tick). */
    private static final java.util.Set<UUID> RESYNC = ConcurrentHashMap.newKeySet();

    private Prisons() {
    }

    public static Prison of(Entity e) {
        return PRISONS.get(e.getUUID());
    }

    // ------------------------------------------------------------------ casting

    /** V: imprison the creature under the crosshair, or set free one of yours. */
    public static void use(ServerPlayer player) {
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Prison existing = PRISONS.get(target.getUUID());
        if (existing != null && existing.owner().equals(player.getUUID())) {
            release(target);
            player.displayClientMessage(Component.translatable("rangi.message.prison_released", target.getDisplayName())
                    .withStyle(ChatFormatting.AQUA), true);
        } else {
            imprison(player, target);
            player.displayClientMessage(Component.translatable("rangi.message.prison_on", target.getDisplayName())
                    .withStyle(ChatFormatting.AQUA), true);
        }
        sync(player);
    }

    public static void imprison(ServerPlayer owner, LivingEntity target) {
        double margin = 3.0 + Math.max(target.getBbWidth(), target.getBbHeight()) * 0.5;
        Prison prison = new Prison(owner.getUUID(), target.getBoundingBox().inflate(margin));
        PRISONS.put(target.getUUID(), prison);
        WHERE.put(target.getUUID(), target.level().dimension());
        target.getPersistentData().put(TAG, prison.save());
        owner.serverLevel().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.RESPAWN_ANCHOR_SET_SPAWN,
                SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    public static void release(Entity target) {
        Prison p = PRISONS.remove(target.getUUID());
        WHERE.remove(target.getUUID());
        if (p != null) {
            RESYNC.add(p.owner());
        }
        target.getPersistentData().remove(TAG);
    }

    /** R: every prison you made opens. */
    public static void releaseAll(ServerPlayer player) {
        int n = 0;
        for (var level : player.server.getAllLevels()) {
            for (var entry : List.copyOf(PRISONS.entrySet())) {
                if (entry.getValue().owner().equals(player.getUUID())) {
                    Entity e = level.getEntity(entry.getKey());
                    if (e != null) {
                        release(e);
                        n++;
                    }
                }
            }
        }
        PRISONS.entrySet().removeIf(e -> e.getValue().owner().equals(player.getUUID()));
        player.displayClientMessage(Component.translatable("rangi.message.prison_all", n).withStyle(ChatFormatting.AQUA), true);
        sync(player);
    }

    /** The owner sees the outlines of their prisons (to everyone else they are invisible). */
    public static void sync(ServerPlayer owner) {
        List<AABB> boxes = new ArrayList<>();
        for (var entry : PRISONS.entrySet()) {
            Prison p = entry.getValue();
            if (p.owner().equals(owner.getUUID()) && owner.level().dimension().equals(WHERE.get(entry.getKey()))) {
                boxes.add(p.box());
            }
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> owner), new PrisonSyncPacket(boxes));
    }

    /** Would moving this entity to target take it out of its prison? (teleports, dimension changes) */
    public static boolean holds(Entity e, Vec3 target) {
        Prison p = PRISONS.get(e.getUUID());
        if (p == null) {
            return false;
        }
        return target == null || !p.box().deflate(e.getBbWidth() / 2, 0, e.getBbWidth() / 2).contains(target);
    }

    // ------------------------------------------------------------------ the walls

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (var entry : PRISONS.entrySet()) {
            Entity e = level.getEntity(entry.getKey());
            if (e != null && e.isAlive()) {
                WHERE.put(entry.getKey(), level.dimension());
                contain(e, entry.getValue().box());
            }
        }
        if (level == level.getServer().overworld() && !RESYNC.isEmpty()) {
            for (UUID id : java.util.Set.copyOf(RESYNC)) {
                RESYNC.remove(id);
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(id);
                if (owner != null) {
                    sync(owner);
                }
            }
        }
    }

    /** Puts a body that got (even partly) out back inside, and stops its motion outward. */
    static void contain(Entity e, AABB box) {
        AABB body = e.getBoundingBox();
        double dx = 0, dy = 0, dz = 0;
        if (body.minX < box.minX) dx = box.minX - body.minX; else if (body.maxX > box.maxX) dx = box.maxX - body.maxX;
        if (body.minY < box.minY) dy = box.minY - body.minY; else if (body.maxY > box.maxY) dy = box.maxY - body.maxY;
        if (body.minZ < box.minZ) dz = box.minZ - body.minZ; else if (body.maxZ > box.maxZ) dz = box.maxZ - body.maxZ;
        if (dx == 0 && dy == 0 && dz == 0) {
            return;
        }
        Vec3 m = e.getDeltaMovement();
        double my = dy > 0 ? Math.max(m.y, 0) : dy < 0 ? Math.min(m.y, 0) : m.y;
        e.setDeltaMovement(dx != 0 ? 0 : m.x, my, dz != 0 ? 0 : m.z);
        double x = e.getX() + dx, y = e.getY() + dy, z = e.getZ() + dz;
        if (e instanceof ServerPlayer player) {
            player.connection.teleport(x, y, z, player.getYRot(), player.getXRot());
        } else {
            e.setPos(x, y, z);
            e.hurtMarked = true;
        }
        if (dy > 0) {
            e.fallDistance = 0.0F;
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity().getPersistentData().contains(TAG)) {
            Prison p = Prison.load(event.getEntity().getPersistentData().getCompound(TAG));
            PRISONS.put(event.getEntity().getUUID(), p);
            WHERE.put(event.getEntity().getUUID(), event.getLevel().dimension());
            RESYNC.add(p.owner()); // a prisoner loading back in shows up on its owner's screen again
        }
    }

    @SubscribeEvent
    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        RESYNC.add(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onChangedDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        RESYNC.add(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        RESYNC.add(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide() && PRISONS.containsKey(event.getEntity().getUUID())) {
            release(event.getEntity());
        }
    }

    /** The world closing: nothing of this one carries into the next opened (kept on the prisoners themselves, read back as they load). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        PRISONS.clear(); WHERE.clear(); RESYNC.clear();
    }
}
