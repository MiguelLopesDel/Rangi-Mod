package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: a player started or stopped holding the petrifying ray. */
public record PetrifyBeamPacket(int shooterId, boolean on, int mode) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(shooterId);
        buf.writeBoolean(on);
        buf.writeVarInt(mode);
    }

    public static PetrifyBeamPacket decode(FriendlyByteBuf buf) {
        return new PetrifyBeamPacket(buf.readVarInt(), buf.readBoolean(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientPetrify.beam(this));
    }
}
