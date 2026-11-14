package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** To every client in a world: rocks a great impact threw out, each where it starts, how fast, how big, of what, and when. */
public record EjectaPacket(Rock[] rocks) {
    public record Rock(Vec3 from, Vec3 vel, float size, int state, int delay) { }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(rocks.length);
        for (Rock r : rocks) {
            buf.writeDouble(r.from().x);
            buf.writeDouble(r.from().y);
            buf.writeDouble(r.from().z);
            buf.writeDouble(r.vel().x);
            buf.writeDouble(r.vel().y);
            buf.writeDouble(r.vel().z);
            buf.writeFloat(r.size());
            buf.writeVarInt(r.state());
            buf.writeVarInt(r.delay());
        }
    }

    public static EjectaPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 1024);
        Rock[] rocks = new Rock[n];
        for (int i = 0; i < n; i++)
            rocks[i] = new Rock(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readFloat(), buf.readVarInt(), buf.readVarInt());
        return new EjectaPacket(rocks);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientEjecta.accept(this));
    }
}
