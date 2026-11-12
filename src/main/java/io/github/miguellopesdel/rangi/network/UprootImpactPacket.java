package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Something thrown has struck the ground: where, how wide the blast is, and a few of the blocks it was
 * made of (what is thrown up). The clients make the sight of it themselves from that.
 */
public record UprootImpactPacket(Vec3 at, float radius, int[] states) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(at.x);
        buf.writeDouble(at.y);
        buf.writeDouble(at.z);
        buf.writeFloat(radius);
        buf.writeVarIntArray(states);
    }

    public static UprootImpactPacket decode(FriendlyByteBuf buf) {
        return new UprootImpactPacket(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readFloat(), buf.readVarIntArray(64));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientImpacts.accept(this));
    }
}
