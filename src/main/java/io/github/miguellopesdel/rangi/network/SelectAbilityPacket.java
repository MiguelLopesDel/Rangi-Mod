package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.heart.Hearts;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: picked an ability on the wheel. */
public record SelectAbilityPacket(int ability) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(ability);
    }

    public static SelectAbilityPacket decode(FriendlyByteBuf buf) {
        return new SelectAbilityPacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (ability < 0 || ability >= RangiAbility.values().length) return;
        RangiAbility selected = RangiAbility.values()[ability];
        if (player == null || !RangiPowers.can(player, selected)) {
            return;
        }
        RangiPowers.select(player, selected);
        player.displayClientMessage(selected.displayName().copy().withStyle(ChatFormatting.LIGHT_PURPLE), true);
        Hearts.sendState(player);
    }
}
