package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client: a hole appeared (or moved, or stopped) or evaporated: its kind, where it is
 * and how fast it flies, its size, how long it lasts (0: kept) and the entity it rides over (-1).
 */
public record BlackHolePacket(int id, boolean on, double x, double y, double z, int age, int kind,
                              double vx, double vy, double vz, float size, int life, int follow) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeBoolean(on);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarInt(age);
        buf.writeVarInt(kind);
        buf.writeDouble(vx);
        buf.writeDouble(vy);
        buf.writeDouble(vz);
        buf.writeFloat(size);
        buf.writeVarInt(life);
        buf.writeVarInt(follow);
    }

    public static BlackHolePacket decode(FriendlyByteBuf buf) {
        return new BlackHolePacket(buf.readVarInt(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readVarInt(),
                buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientBlackHoles.accept(this));
    }
}
