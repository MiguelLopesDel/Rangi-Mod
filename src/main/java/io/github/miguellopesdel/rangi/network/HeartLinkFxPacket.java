package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientHeartAnim;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> the caster only: play the "pull out my heart and place it" animation. */
public record HeartLinkFxPacket(int targetId) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(targetId);
    }

    public static HeartLinkFxPacket decode(FriendlyByteBuf buf) {
        return new HeartLinkFxPacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHeartAnim.start(targetId));
    }
}
