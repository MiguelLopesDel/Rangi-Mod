package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * A piece its owner's hands have let go of (flying on, or about to be gone), told apart from them from now on
 * by a key of its own: its owner's hands are free to take another while it goes its way.
 */
public record UprootLoosePacket(int owner, int key) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeInt(key);
    }

    public static UprootLoosePacket decode(FriendlyByteBuf buf) {
        return new UprootLoosePacket(buf.readVarInt(), buf.readInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientUproot.loose(this));
    }
}
