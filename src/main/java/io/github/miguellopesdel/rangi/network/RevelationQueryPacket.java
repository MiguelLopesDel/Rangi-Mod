package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.revelation.Revelation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: the Revelation search asks about an entry, or acts on it. */
public record RevelationQueryPacket(Revelation.Kind kind, ResourceLocation id, Revelation.Action action) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(kind);
        buf.writeResourceLocation(id);
        buf.writeEnum(action);
    }

    public static RevelationQueryPacket decode(FriendlyByteBuf buf) {
        return new RevelationQueryPacket(buf.readEnum(Revelation.Kind.class), buf.readResourceLocation(), buf.readEnum(Revelation.Action.class));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) Revelation.handle(player, kind, id, action);
    }
}
