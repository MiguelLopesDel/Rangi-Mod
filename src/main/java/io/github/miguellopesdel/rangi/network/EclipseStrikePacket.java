package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientEclipse;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A violet beam falling on {@code at} over {@code fallTicks}; with {@code blind} set, the receiver was hit and blinks. */
public record EclipseStrikePacket(Vec3 at, int fallTicks, boolean blind) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(at.x);
        buf.writeDouble(at.y);
        buf.writeDouble(at.z);
        buf.writeVarInt(fallTicks);
        buf.writeBoolean(blind);
    }

    public static EclipseStrikePacket decode(FriendlyByteBuf buf) {
        return new EclipseStrikePacket(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientEclipse.accept(this));
    }
}
