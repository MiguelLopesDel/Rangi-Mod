package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.authority.ImpossiblePath;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import java.util.function.Supplier;

/**
 * Impossible Path feet direction (Direction ordinal; -1 = off). Both ways: the walker's client
 * tells the server when its surface turns, the server tells everyone who can see the walker.
 */
public record PathPacket(int entityId, int feet) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(feet);
    }

    public static PathPacket decode(FriendlyByteBuf buf) {
        return new PathPacket(buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        if (ctx.get().getDirection() == NetworkDirection.PLAY_TO_SERVER) {
            ServerPlayer player = ctx.get().getSender();
            if (player != null && feet >= 0 && feet < 6) {
                ImpossiblePath.turn(player, Direction.values()[feet]);
            }
            return;
        }
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientPath.accept(this));
    }
}
