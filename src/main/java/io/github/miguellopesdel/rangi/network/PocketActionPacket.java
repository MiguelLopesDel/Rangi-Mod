package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.pocket.Pocket;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: a click on the pocket's grid. The server checks everything. */
public record PocketActionPacket(Pocket.Action action, int id, boolean alt, boolean toInventory) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(action);
        buf.writeVarInt(id);
        buf.writeBoolean(alt);
        buf.writeBoolean(toInventory);
    }

    public static PocketActionPacket decode(FriendlyByteBuf buf) {
        return new PocketActionPacket(buf.readEnum(Pocket.Action.class), buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            Pocket.handle(player, action, id, alt, toInventory);
        }
    }
}
