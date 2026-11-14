package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.launch.TimeFlight;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: hyper-speed transit begins, or ends at a virtual destination. */
public record TransitPacket(boolean begin, double x, double y, double z) {
    public static TransitPacket start() {
        return new TransitPacket(true, 0, 0, 0);
    }

    public static TransitPacket end(Vec3 at) {
        return new TransitPacket(false, at.x, at.y, at.z);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(begin);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
    }

    public static TransitPacket decode(FriendlyByteBuf buf) {
        return new TransitPacket(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH)) {
            return;
        }
        if (begin) {
            if (!player.isAlive() || player.isSpectator()) return;
            TimeFlight.beginTransit(player);
        } else {
            TimeFlight.endTransit(player, new Vec3(x, y, z));
        }
    }
}
