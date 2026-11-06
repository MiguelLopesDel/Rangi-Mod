package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> caster: blocks to show through the ground for a while (none clears them). */
public record RevelationRevealPacket(long[] positions, int ticks) {
    /** More than the server ever sends; a bound for the decoder. */
    private static final int MAX = 32768;

    public void encode(FriendlyByteBuf buf) {
        buf.writeLongArray(positions);
        buf.writeVarInt(ticks);
    }

    public static RevelationRevealPacket decode(FriendlyByteBuf buf) {
        return new RevelationRevealPacket(buf.readLongArray(null, MAX), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientRevelation.reveal(this));
    }
}
