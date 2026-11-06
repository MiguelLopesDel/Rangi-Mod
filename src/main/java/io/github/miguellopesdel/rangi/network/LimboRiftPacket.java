package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: a tear into the Limbo opened at a place, facing {@code yaw}, for {@code ticks}. */
public record LimboRiftPacket(int id, Vec3 centre, float yaw, float width, float height, int ticks) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(id);
        buf.writeDouble(centre.x);
        buf.writeDouble(centre.y);
        buf.writeDouble(centre.z);
        buf.writeFloat(yaw);
        buf.writeFloat(width);
        buf.writeFloat(height);
        buf.writeVarInt(ticks);
    }

    public static LimboRiftPacket decode(FriendlyByteBuf buf) {
        return new LimboRiftPacket(buf.readVarInt(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientLimboRifts.accept(this));
    }
}
