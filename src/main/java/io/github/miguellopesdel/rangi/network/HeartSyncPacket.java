package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientHearts;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: an entity's heart (second health pool) value, or its removal. */
public record HeartSyncPacket(int entityId, float heart, float maxHeart, boolean removed) {
    public static HeartSyncPacket remove(int entityId) {
        return new HeartSyncPacket(entityId, 0.0F, 0.0F, true);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeFloat(heart);
        buf.writeFloat(maxHeart);
        buf.writeBoolean(removed);
    }

    public static HeartSyncPacket decode(FriendlyByteBuf buf) {
        return new HeartSyncPacket(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHearts.update(this));
    }
}
