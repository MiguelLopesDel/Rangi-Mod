package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * No fall ever hurts whoever has the arms: falling from high enough to be hurt, with the ground near, an arm
 * comes out of the air beside them and its open palm is there under their feet, breaking the fall (and if it
 * comes too late, the fall still hurts no one).
 *
 * <p>Whoever the bearing hands let go of comes to no harm from falling, however they were let go
 * (set down, taken off by a teleport, or anything else): until they stand on the ground again, or
 * for five seconds at most, no fall hurts them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class SoftLanding {
    private static final int GRACE = 100;
    private static final Map<UUID, Long> SPARED = new HashMap<>();
    /** The hands under their owners' feet, and until when each is there. */
    private static final Map<UUID, Long> CUSHIONS = new HashMap<>();
    private static final int CUSHION_TICKS = 16;
    /** How far one falls before it would hurt. */
    private static final float HARMLESS = 3.0F;

    /** What the clients tell a hand under its owner's feet by (see ClientArms.ownerOf). */
    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.LANDING);
    }

    private static boolean armed(ServerPlayer p) {
        return io.github.miguellopesdel.rangi.ability.RangiPowers.can(p, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS);
    }

    /**
     * An open palm under their feet, out of the air beside them, and the fall broken on it: slowed to a step,
     * whatever speed it had.
     */
    private static void cushion(ServerPlayer p, net.minecraft.world.phys.Vec3 ground) {
        var v = p.getDeltaMovement();
        p.setDeltaMovement(v.x * 0.5, Math.max(v.y, -0.12), v.z * 0.5);
        p.hurtMarked = true;
        p.fallDistance = 0;
        long now = p.level().getGameTime();
        SPARED.put(p.getUUID(), now + 20);
        if (CUSHIONS.containsKey(p.getUUID())) return;
        CUSHIONS.put(p.getUUID(), now + CUSHION_TICKS);
        // (beside them and a little behind, reaching in low: the palm just over the ground, under their feet)
        double yaw = Math.toRadians(p.getYRot());
        var forward = new net.minecraft.world.phys.Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        var side = new net.minecraft.world.phys.Vec3(forward.z, 0, -forward.x).scale(p.getRandom().nextBoolean() ? 1 : -1);
        var tip = ground.add(0, 0.12, 0);
        var root = ground.add(side.scale(2.8)).subtract(forward.scale(1.2)).add(0, 1.4, 0);
        var anchor = p.position();
        float[] arms = new float[Legion.STRIDE];
        arms[0] = (float) (root.x - anchor.x);
        arms[1] = (float) (root.y - anchor.y);
        arms[2] = (float) (root.z - anchor.z);
        arms[3] = (float) (tip.x - anchor.x);
        arms[4] = (float) (tip.y - anchor.y);
        arms[5] = (float) (tip.z - anchor.z);
        arms[6] = Legion.Grip.OPEN.ordinal();
        arms[7] = 1.4F; // (how big a hand: a little more than a body across)
        io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p),
                new io.github.miguellopesdel.rangi.network.LegionPacket(key(p.getId()), true, Legion.Behavior.BARRIER.ordinal(), 1.0F,
                        anchor, arms, new int[]{-1}));
        p.level().playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.WOOL_FALL, net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 0.6F);
        p.level().playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.SLIME_BLOCK_FALL, net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 0.7F);
        if (p.level() instanceof net.minecraft.server.level.ServerLevel level)
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, ground.x, ground.y + 0.1, ground.z, 8, 0.4, 0.05, 0.4, 0.02);
    }

    /** Falling from high enough to be hurt, the ground just under: the hand, now. */
    private static void watch(ServerPlayer p) {
        if (!armed(p) || p.isSpectator() || p.getAbilities().flying || p.isFallFlying() || p.isPassenger() || p.onGround()
                || p.fallDistance <= HARMLESS || p.getDeltaMovement().y > -0.35) return;
        double reach = -p.getDeltaMovement().y * 1.2 + 1.0;
        var from = p.position();
        var hit = p.level().clip(new net.minecraft.world.level.ClipContext(from, from.subtract(0, reach, 0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.ANY, p));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return;
        // (into water nothing needs breaking)
        if (!p.level().getFluidState(hit.getBlockPos()).isEmpty()) return;
        cushion(p, hit.getLocation());
    }
    private static boolean listening;

    private SoftLanding() {
    }

    /** A class added while the game runs is not on the event bus by itself (called from a tick that always runs); twice is ignored. */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(SoftLanding.class);
    }

    /** Off the hands, by whatever way. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void off(EntityMountEvent event) {
        if (event.isCanceled() || !event.isDismounting() || event.getLevel().isClientSide()) return;
        if (event.getEntityBeingMounted() instanceof BorneHands && event.getEntityMounting() instanceof ServerPlayer p) {
            p.fallDistance = 0;
            SPARED.put(p.getUUID(), p.level().getGameTime() + GRACE);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void falling(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Long until = SPARED.get(p.getUUID());
        // whoever has the arms is never hurt by a fall (the hand under them, if it was not there already)
        if (armed(p)) {
            if (event.getDistance() > HARMLESS && !CUSHIONS.containsKey(p.getUUID())) cushion(p, p.position());
            event.setDistance(0);
            event.setDamageMultiplier(0);
            event.setCanceled(true);
            return;
        }
        if (until != null && p.level().getGameTime() <= until) {
            event.setDistance(0);
            event.setDamageMultiplier(0);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        Long shown = CUSHIONS.get(p.getUUID());
        if (shown != null && p.level().getGameTime() > shown) {
            CUSHIONS.remove(p.getUUID());
            io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(
                    net.minecraftforge.network.PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> p),
                    io.github.miguellopesdel.rangi.network.LegionPacket.gone(key(p.getId())));
        }
        watch(p);
        Long until = SPARED.get(p.getUUID());
        if (until == null) return;
        long now = p.level().getGameTime();
        // on the ground (a moment after being let go, so the setting down itself is past), or the grace is over
        if (now > until || (p.onGround() && now > until - GRACE + 10)) SPARED.remove(p.getUUID());
        else p.fallDistance = 0;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        SPARED.remove(event.getEntity().getUUID());
        CUSHIONS.remove(event.getEntity().getUUID());
    }
}
