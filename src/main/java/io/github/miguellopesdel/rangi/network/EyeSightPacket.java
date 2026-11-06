package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: looking through the eye, where the eye has been moved (round its caster). */
public record EyeSightPacket(double bearing, double elevation, double distance) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeDouble(bearing);
        buf.writeDouble(elevation);
        buf.writeDouble(distance);
    }

    public static EyeSightPacket decode(FriendlyByteBuf buf) {
        return new EyeSightPacket(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null && Double.isFinite(bearing) && Double.isFinite(elevation) && Double.isFinite(distance)) {
            io.github.miguellopesdel.rangi.entity.CosmicEyeEntity.moveSight(player, bearing, elevation, distance);
        }
    }
}
