package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.network.ApproachPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Authority of Approach: the distance between the user and anything it can see shrinks. Not a
 * teleport: space contracts, and whatever moves crosses it (every block of the way, in a few
 * ticks). Only for destinations in plain sight.
 * <ul>
 *   <li>go: the user arrives in front of what it sees;</li>
 *   <li>bring: what it sees arrives in front of the user;</li>
 *   <li>collide: two marked creatures meet halfway, hard.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Approach {
    public static final int GO = 0, BRING = 1, COLLIDE = 2, MODES = 3;
    public static final double RANGE = 256.0;
    private static final int STEPS = 6;

    /** One contraction under way: who moves, from where to where, how far along. */
    private static final class Move {
        final UUID entity;
        final Vec3 from, to;
        int step;
        final UUID partner;

        Move(UUID entity, Vec3 from, Vec3 to, UUID partner) {
            this.entity = entity;
            this.from = from;
            this.to = to;
            this.partner = partner;
        }
    }

    private static final List<Move> MOVES = new CopyOnWriteArrayList<>();
    private static final Map<UUID, UUID> MARKED = new HashMap<>();
    /** Who space is folding for, and until when (game time, with a short settling margin). */
    private static final Map<UUID, Long> FOLDING = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int SETTLE = 10;

    /** Server side: whether space is folding around this entity right now. */
    public static boolean folding(Entity e) {
        Long until = FOLDING.get(e.getUUID());
        if (until == null) {
            return false;
        }
        if (e.level().getGameTime() > until) {
            FOLDING.remove(e.getUUID());
            return false;
        }
        return true;
    }

    private Approach() {
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = (RangiPowers.mode(player, RangiAbility.APPROACH) + 1) % MODES;
        RangiPowers.setMode(player, RangiAbility.APPROACH, mode);
        player.displayClientMessage(Component.translatable("rangi.message.approach_mode",
                Component.translatable("rangi.approach." + mode)).withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** V: contract the space between you and what you see. */
    public static void use(ServerPlayer player) {
        int mode = RangiPowers.mode(player, RangiAbility.APPROACH);
        HitResult hit = Targeting.pick(player, RANGE, true);
        if (hit.getType() == HitResult.Type.MISS) {
            player.displayClientMessage(Component.translatable("rangi.message.approach_unseen").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Entity seen = null;
        if (hit instanceof EntityHitResult e) {
            seen = e.getEntity() instanceof PartEntity<?> part ? part.getParent() : e.getEntity();
        }
        switch (mode) {
            case GO -> {
                Vec3 dir = hit.getLocation().subtract(player.getEyePosition()).normalize();
                double gap = seen != null ? seen.getBbWidth() / 2 + 1.2 : 1.2;
                Vec3 to = hit.getLocation().subtract(dir.scale(gap)).subtract(0, player.getEyeHeight() * 0.5, 0);
                start(player, player, to, null);
            }
            case BRING -> {
                if (seen == null) {
                    player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
                    return;
                }
                Vec3 front = player.getEyePosition().add(player.getLookAngle().scale(2.0 + seen.getBbWidth())).subtract(0, seen.getBbHeight() / 2, 0);
                start(player, seen, front, null);
            }
            default -> {
                if (!(seen instanceof LivingEntity living)) {
                    player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
                    return;
                }
                UUID first = MARKED.remove(player.getUUID());
                Entity other = first == null ? null : player.serverLevel().getEntity(first);
                if (other == null || other == living) {
                    MARKED.put(player.getUUID(), living.getUUID());
                    player.displayClientMessage(Component.translatable("rangi.message.approach_marked", living.getDisplayName())
                            .withStyle(ChatFormatting.LIGHT_PURPLE), true);
                    return;
                }
                Vec3 mid = other.position().add(living.position()).scale(0.5);
                start(player, other, mid, living.getUUID());
                start(player, living, mid, other.getUUID());
            }
        }
    }

    private static void start(ServerPlayer user, Entity who, Vec3 to, UUID partner) {
        contract(who, to, partner);
    }

    /** Space folds: who crosses to "to" over a few ticks (with a partner, they collide on arrival). */
    static void contract(Entity who, Vec3 to, UUID partner) {
        MOVES.removeIf(m -> m.entity.equals(who.getUUID()));
        MOVES.add(new Move(who.getUUID(), who.position(), to, partner));
        ServerLevel level = (ServerLevel) who.level();
        FOLDING.put(who.getUUID(), level.getGameTime() + STEPS + SETTLE);
        level.playSound(null, who.getX(), who.getY(), who.getZ(), SoundEvents.ILLUSIONER_PREPARE_MIRROR, SoundSource.PLAYERS, 1.0F, 1.8F);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> who), new ApproachPacket(who.getId(), STEPS));
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (Move m : MOVES) {
            Entity e = level.getEntity(m.entity);
            if (e == null) {
                continue;
            }
            if (!e.isAlive()) {
                MOVES.remove(m);
                continue;
            }
            m.step++;
            // eased: the space folds fast, then settles
            double t = 1 - Math.pow(1 - m.step / (double) STEPS, 3);
            Vec3 at = m.from.lerp(m.to, t);
            if (e instanceof ServerPlayer p) {
                p.connection.teleport(at.x, at.y, at.z, p.getYRot(), p.getXRot());
            } else {
                e.moveTo(at.x, at.y, at.z, e.getYRot(), e.getXRot());
                e.setDeltaMovement(Vec3.ZERO);
                e.hurtMarked = true;
            }
            e.fallDistance = 0.0F;
            if (m.step >= STEPS) {
                MOVES.remove(m);
                if (m.partner != null) {
                    impact(level, e, m.from.distanceTo(m.to));
                }
            }
        }
    }

    /** The two collided creatures: the longer the folded distance, the harder the meeting. */
    private static void impact(ServerLevel level, Entity e, double distance) {
        if (e instanceof LivingEntity living) {
            living.hurt(level.damageSources().flyIntoWall(), (float) Math.min(40.0, 4.0 + distance * 0.35));
            living.knockback(1.2, level.getRandom().nextDouble() - 0.5, level.getRandom().nextDouble() - 0.5);
        }
        level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.8F, 0.8F);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, e.getX(), e.getY() + e.getBbHeight() / 2, e.getZ(), 1, 0, 0, 0, 0);
    }

    /** The world closing: nothing of this one carries into the next opened (what is under way stops with the world). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        MOVES.clear(); MARKED.clear(); FOLDING.clear();
    }
}
