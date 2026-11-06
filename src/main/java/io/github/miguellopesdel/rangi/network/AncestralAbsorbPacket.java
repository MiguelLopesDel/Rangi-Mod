package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client: an ancestral tree absorbs something at {@code from}; a root reaches it and draws
 * it to the seed at {@code to}. {@code kind}: 0 a block (its state id in {@code state}), 1 water,
 * 2 lava, 3 a creature's life.
 */
public record AncestralAbsorbPacket(Vec3 from, Vec3 to, int kind, int state) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(from.x); buf.writeDouble(from.y); buf.writeDouble(from.z);
        buf.writeDouble(to.x); buf.writeDouble(to.y); buf.writeDouble(to.z);
        buf.writeByte(kind);
        buf.writeVarInt(state);
    }

    public static AncestralAbsorbPacket decode(FriendlyByteBuf buf) {
        return new AncestralAbsorbPacket(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readByte(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAncestralFlows.accept(this));
    }
}
