package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.arms.Uproot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: the mouse wheel turned while a piece of the world is held (how many times farther out it goes). */
public record UprootReachPacket(float times) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeFloat(times);
    }

    public static UprootReachPacket decode(FriendlyByteBuf buf) {
        return new UprootReachPacket(buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !RangiPowers.can(player, RangiAbility.ARMS)) return;
        // (a creature held by the single hand, or else a piece of the world held)
        if (io.github.miguellopesdel.rangi.arms.Grasp.holding(player)) io.github.miguellopesdel.rangi.arms.Grasp.reach(player, times);
        else Uproot.reach(player, times);
    }
}
