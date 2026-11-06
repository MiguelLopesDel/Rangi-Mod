package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: space is contracting around this entity for a few ticks (Approach). */
public record ApproachPacket(int entityId, int ticks) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(ticks);
    }

    public static ApproachPacket decode(FriendlyByteBuf buf) {
        return new ApproachPacket(buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAuthorities.approach(this));
    }
}
