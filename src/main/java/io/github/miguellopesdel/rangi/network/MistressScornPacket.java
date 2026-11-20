package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientMistress;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** She was struck, and by whom: she feels nothing, but she turns to look at them. */
public record MistressScornPacket(int mistress, int attacker) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(mistress);
        buf.writeVarInt(attacker);
    }

    public static MistressScornPacket decode(FriendlyByteBuf buf) {
        return new MistressScornPacket(buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientMistress.scorn(this));
    }
}
