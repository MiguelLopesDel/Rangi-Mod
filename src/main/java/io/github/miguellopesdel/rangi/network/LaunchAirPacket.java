package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -> client: a blade of frozen air (Launch) leaves {@code origin} along {@code dir}, its
 * edge spread along {@code right}, {@code width} wide and {@code thickness} thick (the same measures
 * the server cuts with), carrying {@code energy}. The client flies
 * it the same way the server does (constant speed, the same range).
 */
public record LaunchAirPacket(Vec3 origin, Vec3 dir, Vec3 right, float width, float thickness, float energy) {
    public void encode(FriendlyByteBuf buf) {
        write(buf, origin);
        write(buf, dir);
        write(buf, right);
        buf.writeFloat(width);
        buf.writeFloat(thickness);
        buf.writeFloat(energy);
    }

    private static void write(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static Vec3 read(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static LaunchAirPacket decode(FriendlyByteBuf buf) {
        return new LaunchAirPacket(read(buf), read(buf), read(buf), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientStrikes.acceptAir(this));
    }
}
