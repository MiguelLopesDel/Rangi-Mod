package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientBeams;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: the Cosmic Eye fired a beam at an entity. */
public record BeamPacket(int eyeId, int targetId, Vec3 from, Vec3 to, int travelTicks) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(eyeId);
        buf.writeVarInt(targetId);
        writeVec(buf, from);
        writeVec(buf, to);
        buf.writeVarInt(travelTicks);
    }

    public static BeamPacket decode(FriendlyByteBuf buf) {
        return new BeamPacket(buf.readVarInt(), buf.readVarInt(), readVec(buf), readVec(buf), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientBeams.add(this));
    }

    private static void writeVec(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }
}
