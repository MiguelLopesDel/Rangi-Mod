package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.arms.ArmLoot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Bounded courier snapshots; item stacks remain ordinary tracked item entities. */
public record ArmLootPacket(int owner, int[] items, double[] positions) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner); buf.writeVarInt(items.length);
        for (int i=0;i<items.length;i++) {
            buf.writeVarInt(items[i]);
            for (int axis=0;axis<3;axis++) buf.writeDouble(positions[i*3+axis]);
        }
    }
    public static ArmLootPacket decode(FriendlyByteBuf buf) {
        int owner = buf.readVarInt(), count = buf.readVarInt();
        if (count < 0 || count > ArmLoot.MAX_FLIGHTS) throw new IllegalArgumentException("Invalid courier count");
        int[] ids = new int[count]; double[] xyz = new double[count*3];
        for(int i=0;i<count;i++) {
            ids[i] = buf.readVarInt();
            for(int axis=0;axis<3;axis++) {
                double coordinate = buf.readDouble();
                if (!Double.isFinite(coordinate)) throw new IllegalArgumentException("Invalid courier position");
                xyz[i*3+axis] = coordinate;
            }
        }
        return new ArmLootPacket(owner, ids, xyz);
    }
    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientArmLoot.accept(this));
    }
}
