package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: open the way into this dimension (from the Limbo). */
public record LimboPortalPacket(String dimension) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(dimension);
    }

    public static LimboPortalPacket decode(FriendlyByteBuf buf) {
        return new LimboPortalPacket(buf.readUtf(256));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            io.github.miguellopesdel.rangi.limbo.LimboPowers.portalTo(player, dimension);
        }
    }
}
