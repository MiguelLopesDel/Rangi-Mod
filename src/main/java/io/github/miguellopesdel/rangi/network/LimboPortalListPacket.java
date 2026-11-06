package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** Server -> client: the dimensions a way can be opened into from the Limbo (opens the choice). */
public record LimboPortalListPacket(List<String> dimensions) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeCollection(dimensions, FriendlyByteBuf::writeUtf);
    }

    public static LimboPortalListPacket decode(FriendlyByteBuf buf) {
        return new LimboPortalListPacket(buf.readList(FriendlyByteBuf::readUtf));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.LimboPortalScreen.open(dimensions));
    }
}
