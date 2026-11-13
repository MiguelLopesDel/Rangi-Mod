package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.network.PosturePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.network.PacketDistributor;

/**
 * The postures that are only kept on or off (beside the legion, parrying and lifting, which are their own
 * things): kept with the player, and told to their client for the postures' wheel.
 */
public final class Postures {
    /** A held creature swung into the way of a blow, to take it instead. */
    public static final int SHIELD = 1;
    /** Bits of the postures' state as the client is told it (parrying first). */
    public static final int PARRY_BIT = 1, SHIELD_BIT = 2;
    private static final String[] KEYS = {null, "rangiShield"};
    private static final String[] NAMES = {null, "rangi.posture.shield"};

    private Postures() {
    }

    public static boolean on(ServerPlayer player, int posture) {
        return player.getPersistentData().getBoolean(KEYS[posture]);
    }

    public static void toggle(ServerPlayer player, int posture) {
        boolean on = !on(player, posture);
        player.getPersistentData().putBoolean(KEYS[posture], on);
        tell(player);
        player.displayClientMessage(Component.translatable(on ? "rangi.posture.on" : "rangi.posture.off", Component.translatable(NAMES[posture]))
                .withStyle(ChatFormatting.DARK_PURPLE), true);
        player.serverLevel().playSound(null, player.blockPosition(), on ? SoundEvents.ARMOR_EQUIP_NETHERITE : SoundEvents.ARMOR_EQUIP_LEATHER,
                SoundSource.PLAYERS, 1.0F, 0.9F);
    }

    /** Its owner's client told which postures are on. */
    public static void tell(ServerPlayer player) {
        int flags = (Parry.on(player) ? PARRY_BIT : 0) | (on(player, SHIELD) ? SHIELD_BIT : 0);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PosturePacket(flags));
    }
}
