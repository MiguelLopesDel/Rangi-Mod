package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** To every client in a world: something struck the ground there, with so much energy (J), opening a crater so wide, at that tick. */
public record ImpactPacket(Vec3 at, double energy, double crater, long tick) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(at.x);
        buf.writeDouble(at.y);
        buf.writeDouble(at.z);
        buf.writeDouble(energy);
        buf.writeDouble(crater);
        buf.writeLong(tick);
    }

    public static ImpactPacket decode(FriendlyByteBuf buf) {
        return new ImpactPacket(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readDouble(), buf.readDouble(), buf.readLong());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientBlasts.accept(this));
    }
}
