package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** A manifestation and its attack timeline; animation requires no per-frame network traffic. */
public record ArmsPacket(int owner, boolean active, boolean visible, int mode, long started,
                         Vec3 origin, Vec3 direction) {
    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(owner); b.writeBoolean(active); b.writeBoolean(visible); b.writeVarInt(mode);
        b.writeLong(started);
        b.writeDouble(origin.x); b.writeDouble(origin.y); b.writeDouble(origin.z);
        b.writeDouble(direction.x); b.writeDouble(direction.y); b.writeDouble(direction.z);
    }
    public static ArmsPacket decode(FriendlyByteBuf b) {
        return new ArmsPacket(b.readVarInt(), b.readBoolean(), b.readBoolean(), b.readVarInt(), b.readLong(),
                new Vec3(b.readDouble(), b.readDouble(), b.readDouble()),
                new Vec3(b.readDouble(), b.readDouble(), b.readDouble()));
    }
    public void handle(Supplier<NetworkEvent.Context> context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                io.github.miguellopesdel.rangi.client.ClientArms.accept(this));
    }
}
