package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Whether a player's arms are hidden: none of them drawn, whatever they do, by anyone (the player too). */
public record ArmsHiddenPacket(int owner, boolean hidden) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeBoolean(hidden);
    }

    public static ArmsHiddenPacket decode(FriendlyByteBuf buf) {
        return new ArmsHiddenPacket(buf.readVarInt(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientArms.hidden(this));
    }
}
