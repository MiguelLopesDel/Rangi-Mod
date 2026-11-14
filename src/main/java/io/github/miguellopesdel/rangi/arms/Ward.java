package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The arms watch over whoever has them in hand (selected), even unsummoned:
 *
 * <ul>
 *   <li>a blow that would kill them is foreseen, and a hand comes out of the air between them and
 *       it and takes it instead (anything but what is meant to kill whatever happens: the void, a
 *       command);</li>
 *   <li>brought down to half a heart, the arms come of themselves and close over them in the dome,
 *       keeping everything out for a while (the legion, if it stood, goes back to what it was
 *       doing after; if it did not, it sinks away again).</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Ward {
    /** How long the dome is forced closed; how long after it opens before it can be forced again; how long a warding hand shows. */
    private static final int GUARD_TICKS = 300, REARM = 200, FLASH = 14;
    /** As low as life may go before the arms come by themselves. */
    private static final float LOW = 1.0F;

    /** A hand that took a blow: from which way it came, and when. */
    private record Flash(Vec3 from, long at) { }

    private static final Map<UUID, Flash> FLASHES = new HashMap<>();
    private static final Map<UUID, Long> REARMED = new HashMap<>();
    private static boolean listening;

    private Ward() {
    }

    /**
     * A class added while the game runs is not on the event bus by itself (called from a tick that
     * always runs); registering it twice, after a restart, is ignored.
     */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Ward.class);
    }

    /** The number clients know a warding hand by (apart from a legion's, by the owner's own, and the hand's). */
    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.WARD);
    }

    /** Whether the arms watch over a player now: theirs to use, and in hand. */
    static boolean watching(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && RangiPowers.can(player, RangiAbility.ARMS)
                && RangiPowers.selected(player) == RangiAbility.ARMS;
    }

    // the closed dome's own hearing (kept here, where the event bus is listened to)

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void domeAttacked(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        Legion.attacked(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void domeStill(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && event.level instanceof net.minecraft.server.level.ServerLevel level)
            Legion.stayPut(level);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void domeBlast(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
        Legion.blast(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void domeKnocked(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        Legion.knocked(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void domeBreaking(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        Legion.breaking(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void domePlacing(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event) {
        Legion.placing(event);
    }

    /** A blow that would kill is taken by a hand instead. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damaged(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.isCanceled() || !watching(player)) return;
        DamageSource source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        // absorption is already taken off by now: what is left goes straight to life
        if (event.getAmount() < player.getHealth()) return;
        event.setCanceled(true);
        player.invulnerableTime = 20;
        long now = player.level().getGameTime();
        Vec3 from = source.getSourcePosition();
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        Vec3 way = from == null ? player.getLookAngle() : from.subtract(centre);
        way = way.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : way.normalize();
        FLASHES.put(player.getUUID(), new Flash(way, now));
        ServerLevel level = player.serverLevel();
        Vec3 at = centre.add(way.scale(2.2));
        level.playSound(null, BlockPos.containing(at), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 2.0F, 0.5F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.2F, 0.8F);
        level.sendParticles(ParticleTypes.SQUID_INK, at.x, at.y, at.z, 30, 0.6, 0.6, 0.6, 0.1);
        player.displayClientMessage(Component.translatable("rangi.ward.saved").withStyle(ChatFormatting.DARK_PURPLE), true);
        // it was that close: the arms close over them too
        guard(player, now);
        sync(player, FLASHES.get(player.getUUID()), now);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        long now = player.level().getGameTime();
        Flash flash = FLASHES.get(player.getUUID());
        if (flash != null) {
            // what the hand took does not throw them about either
            if (now - flash.at() <= 1) {
                player.hurtMarked = false;
                player.setDeltaMovement(Vec3.ZERO);
            }
            if (now - flash.at() > FLASH) {
                FLASHES.remove(player.getUUID());
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
            } else if ((now - flash.at()) % 2 == 0) {
                sync(player, flash, now);
            }
        }
        if (watching(player) && player.getHealth() <= LOW) guard(player, now);
    }

    /** The arms come of themselves and close over their owner, unless they did a moment ago. */
    private static void guard(ServerPlayer player, long now) {
        Long rearmed = REARMED.get(player.getUUID());
        if (rearmed != null && now < rearmed) return;
        if (Legion.guarding(player)) return;
        Legion.guard(player, GUARD_TICKS);
        REARMED.put(player.getUUID(), now + GUARD_TICKS + REARM);
        player.displayClientMessage(Component.translatable("rangi.ward.guard").withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** The warding hand, drawn as one hand of a closed dome: out of the air, between them and the blow, palm to them. */
    private static void sync(ServerPlayer player, Flash flash, long now) {
        Vec3 anchor = player.position();
        Vec3 centre = anchor.add(0, 0.9, 0);
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 root = anchor.add(0, 4.5, 0).subtract(fwd.scale(3));
        Vec3 tip = centre.add(flash.from().scale(2.2));
        float grow = (float) Mth.clamp(Math.min(now - flash.at() + 1, FLASH - (now - flash.at())) / 3.0, 0, 1);
        float[] arm = new float[Legion.STRIDE];
        arm[0] = (float) (root.x - anchor.x);
        arm[1] = (float) (root.y - anchor.y);
        arm[2] = (float) (root.z - anchor.z);
        arm[3] = (float) (tip.x - anchor.x);
        arm[4] = (float) (tip.y - anchor.y);
        arm[5] = (float) (tip.z - anchor.z);
        arm[6] = Legion.Grip.OPEN.ordinal();
        arm[7] = arm[3];
        arm[8] = arm[4];
        arm[9] = arm[5];
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, Legion.Behavior.BARRIER.ordinal(), grow, anchor, arm, new int[]{-1}));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        FLASHES.remove(event.getEntity().getUUID());
        REARMED.remove(event.getEntity().getUUID());
    }
}
