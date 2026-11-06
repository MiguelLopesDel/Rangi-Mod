package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: an out-of-time strike (Launch attack mode) from an attacker into a target, and its energy. */
public record LaunchStrikePacket(int attackerId, int targetId, float energy) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(attackerId);
        buf.writeVarInt(targetId);
        buf.writeFloat(energy);
    }

    public static LaunchStrikePacket decode(FriendlyByteBuf buf) {
        return new LaunchStrikePacket(buf.readVarInt(), buf.readVarInt(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientStrikes.accept(this));
    }
}
