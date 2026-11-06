package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.petrify.Petrify;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: the ray key went down or up. */
public record PetrifyFirePacket(boolean firing) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(firing);
    }

    public static PetrifyFirePacket decode(FriendlyByteBuf buf) {
        return new PetrifyFirePacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            Petrify.setFiring(player, firing);
        }
    }
}
