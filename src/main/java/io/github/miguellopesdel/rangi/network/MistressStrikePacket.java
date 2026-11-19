package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientMistress;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Her arms lunging out of her back at these creatures. */
public record MistressStrikePacket(int mistress, int[] targets) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(mistress);
        buf.writeVarIntArray(targets);
    }

    public static MistressStrikePacket decode(FriendlyByteBuf buf) {
        return new MistressStrikePacket(buf.readVarInt(), buf.readVarIntArray(16));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientMistress.strike(this));
    }
}
