package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.arms.Uproot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: the two corners marked with the small hands, of the box of the world to be torn out. */
public record UprootBoxPacket(BlockPos a, BlockPos b) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(a);
        buf.writeBlockPos(b);
    }

    public static UprootBoxPacket decode(FriendlyByteBuf buf) {
        return new UprootBoxPacket(buf.readBlockPos(), buf.readBlockPos());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || player.isSpectator() || !player.isAlive() || !RangiPowers.can(player, RangiAbility.ARMS)) return;
        Uproot.takeBox(player, a, b);
    }
}
