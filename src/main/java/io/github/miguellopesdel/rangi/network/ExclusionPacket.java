package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: an entity was excluded from the world, or restored. */
public record ExclusionPacket(int entityId, boolean on) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeBoolean(on);
    }

    public static ExclusionPacket decode(FriendlyByteBuf buf) {
        return new ExclusionPacket(buf.readVarInt(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAuthorities.exclusion(this));
    }
}
