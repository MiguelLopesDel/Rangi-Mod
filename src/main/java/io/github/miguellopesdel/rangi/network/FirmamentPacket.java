package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> clients of a dimension: something the Firmament shows in their sky or world. */
public record FirmamentPacket(Type type, Vec3 a, Vec3 b, long l1, long l2, int i, float f) {
    public enum Type { RIFT_OPEN, RIFT_CLOSE, BOLT, METEOR, IMPACT, TIME, AURORA, SEAMLESS, ATLAS }

    /** The seed the places of the beyond are drawn from: the client finds them by itself. */
    public static FirmamentPacket atlas(long seed) {
        return new FirmamentPacket(Type.ATLAS, Vec3.ZERO, Vec3.ZERO, seed, 0, 0, 0);
    }

    public static FirmamentPacket riftOpen(long id, Vec3 pos, long seed) {
        return new FirmamentPacket(Type.RIFT_OPEN, pos, Vec3.ZERO, id, seed, 0, 0);
    }

    /** The way back out of the space, under a rift: it shows the world's sky. */
    public static FirmamentPacket riftReturn(long id, Vec3 pos, long seed) {
        return new FirmamentPacket(Type.RIFT_OPEN, pos, Vec3.ZERO, id, seed, 1, 0);
    }

    /** The next change of world comes through a rift: no loading screen for it. */
    public static FirmamentPacket seamless() {
        return new FirmamentPacket(Type.SEAMLESS, Vec3.ZERO, Vec3.ZERO, 0, 0, 0, 0);
    }

    public static FirmamentPacket riftClose(long id) {
        return new FirmamentPacket(Type.RIFT_CLOSE, Vec3.ZERO, Vec3.ZERO, id, 0, 0, 0);
    }

    public static FirmamentPacket bolt(Vec3 from, Vec3 to, long seed) {
        return new FirmamentPacket(Type.BOLT, from, to, seed, 0, 0, 0);
    }

    public static FirmamentPacket meteor(Vec3 from, Vec3 to, int ticks, float size, long seed) {
        return new FirmamentPacket(Type.METEOR, from, to, seed, 0, ticks, size);
    }

    public static FirmamentPacket impact(Vec3 at, float radius) {
        return new FirmamentPacket(Type.IMPACT, at, Vec3.ZERO, 0, 0, 0, radius);
    }

    public static FirmamentPacket time(long from, long to, int ticks) {
        return new FirmamentPacket(Type.TIME, Vec3.ZERO, Vec3.ZERO, from, to, ticks, 0);
    }

    public static FirmamentPacket aurora(boolean on, int palette) {
        return new FirmamentPacket(Type.AURORA, Vec3.ZERO, Vec3.ZERO, on ? 1 : 0, 0, palette, 0);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(type);
        vec(buf, a);
        vec(buf, b);
        buf.writeLong(l1);
        buf.writeLong(l2);
        buf.writeVarInt(i);
        buf.writeFloat(f);
    }

    public static FirmamentPacket decode(FriendlyByteBuf buf) {
        return new FirmamentPacket(buf.readEnum(Type.class), vec(buf), vec(buf), buf.readLong(), buf.readLong(), buf.readVarInt(), buf.readFloat());
    }

    private static void vec(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static Vec3 vec(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientFirmament.accept(this));
    }
}
