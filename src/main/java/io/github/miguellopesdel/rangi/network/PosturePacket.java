package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** To a player: which of their arms' postures are on, as bits (see Postures; the others their client sees for itself). */
public record PosturePacket(int flags) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(flags);
    }

    public static PosturePacket decode(FriendlyByteBuf buf) {
        return new PosturePacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.PostureWheelScreen.flags(flags));
    }
}
