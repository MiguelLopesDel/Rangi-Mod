package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: a tree's giant foraging root, from its trunk to where it feeds ({@code on} false: withdrawn). */
public record AncestralRootPacket(long tree, Vec3 from, Vec3 to, boolean on) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeLong(tree);
        buf.writeDouble(from.x); buf.writeDouble(from.y); buf.writeDouble(from.z);
        buf.writeDouble(to.x); buf.writeDouble(to.y); buf.writeDouble(to.z);
        buf.writeBoolean(on);
    }

    public static AncestralRootPacket decode(FriendlyByteBuf buf) {
        return new AncestralRootPacket(buf.readLong(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAncestralFlows.root(this));
    }
}
