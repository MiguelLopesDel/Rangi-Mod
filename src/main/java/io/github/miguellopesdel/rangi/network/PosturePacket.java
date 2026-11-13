package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** To a player: whether their arms' parrying is on (the other postures their client sees for itself). */
public record PosturePacket(boolean parry) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(parry);
    }

    public static PosturePacket decode(FriendlyByteBuf buf) {
        return new PosturePacket(buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.PostureWheelScreen.parry(parry));
    }
}
