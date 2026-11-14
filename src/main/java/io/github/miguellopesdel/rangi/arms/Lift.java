package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Borne up by the arms: two giant hands come out of the air under their owner, palms up, and
 * carry them, standing, wherever they steer (see {@link BorneHands}). Their owner never flies
 * themselves; the hands do. Asked to (V again, or crouching, which never drops them from on high),
 * the hands set them down gently on safe ground and go.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Lift {
    private static boolean listening;

    private Lift() {
    }

    /** Kept for the tick that calls it; the hands are an entity of their own now, on the bus from the start. */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Lift.class);
    }

    /** The hands their owner stands on, if they are on them. */
    static BorneHands hands(ServerPlayer player) {
        return player.getVehicle() instanceof BorneHands h ? h : null;
    }

    public static boolean active(ServerPlayer player) {
        return hands(player) != null;
    }

    /** V: borne up (or, borne, set down). */
    public static void toggle(ServerPlayer player) {
        BorneHands hands = hands(player);
        if (hands != null) {
            stop(player);
            return;
        }
        if (player.isPassenger()) player.stopRiding();
        BorneHands h = ModEntities.BORNE_HANDS.get().create(player.serverLevel());
        if (h == null) return;
        h.moveTo(player.getX(), player.getY() - BorneHands.PALMS, player.getZ(), player.getYRot(), 0);
        player.serverLevel().addFreshEntity(h);
        player.startRiding(h, true);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.0F, 1.3F);
        player.displayClientMessage(Component.translatable("rangi.lift.on").withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** Set down gently, on safe ground. */
    public static void stop(ServerPlayer player) {
        BorneHands hands = hands(player);
        if (hands == null) return;
        // asked again while already on the way down (or crouching on): down faster, still carried there
        if (hands.landing()) {
            hands.hurry();
            return;
        }
        hands.land();
        player.displayClientMessage(Component.translatable("rangi.lift.off").withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /**
     * Crouching to get off the hands is never a fall: they land instead, and let them off there.
     * (Being taken off them otherwise, by a teleport say, is let be.)
     */
    @SubscribeEvent
    public static void mount(EntityMountEvent event) {
        if (event.getLevel().isClientSide() || !event.isDismounting()) return;
        if (!(event.getEntityBeingMounted() instanceof BorneHands hands) || hands.letting() || !hands.isAlive()) return;
        if (!event.getEntityMounting().isAlive() || !event.getEntityMounting().isShiftKeyDown()) return;
        event.setCanceled(true);
        if (event.getEntityMounting() instanceof ServerPlayer p) stop(p);
        else hands.land();
    }

    /** Leaving the game on them: set down on safe ground first, so they do not come back falling from the sky. */
    @SubscribeEvent
    public static void logout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && hands(p) != null) hands(p).setDownNow();
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        BorneHands hands = hands(player);
        if (hands != null && !hands.landing() && (player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS))) hands.land();
    }

    /** Borne by the hands (through whatever is in their way, landing), their rider never chokes in what they pass. */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void borne(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (event.getEntity().getVehicle() instanceof BorneHands && event.getSource().is(net.minecraft.world.damagesource.DamageTypes.IN_WALL))
            event.setCanceled(true);
    }
}
