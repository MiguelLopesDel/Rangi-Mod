package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientErase;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: this entity was killed by the Cosmic Eye, play the erase effect. */
public record ErasePacket(int entityId) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
    }

    public static ErasePacket decode(FriendlyByteBuf buf) {
        return new ErasePacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientErase.start(entityId));
    }
}
