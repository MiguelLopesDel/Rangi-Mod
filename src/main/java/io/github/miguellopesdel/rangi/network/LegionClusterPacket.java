package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.arms.Legion;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A piece of the world now in one of a legion's hands (its blocks and where each sits), or let go of. */
public record LegionClusterPacket(int owner, int arm, int[] states, float[] offsets) {
    public static LegionClusterPacket of(int owner, int arm, Legion.Cluster cluster) {
        int n = cluster.states.size();
        int[] states = new int[n];
        float[] offsets = new float[n * 3];
        for (int i = 0; i < n; i++) {
            states[i] = Block.getId(cluster.states.get(i));
            offsets[i * 3] = (float) cluster.offsets.get(i).x;
            offsets[i * 3 + 1] = (float) cluster.offsets.get(i).y;
            offsets[i * 3 + 2] = (float) cluster.offsets.get(i).z;
        }
        return new LegionClusterPacket(owner, arm, states, offsets);
    }

    public static LegionClusterPacket gone(int owner, int arm) {
        return new LegionClusterPacket(owner, arm, new int[0], new float[0]);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeVarInt(arm);
        buf.writeVarInt(states.length);
        for (int i = 0; i < states.length; i++) {
            buf.writeVarInt(states[i]);
            buf.writeFloat(offsets[i * 3]);
            buf.writeFloat(offsets[i * 3 + 1]);
            buf.writeFloat(offsets[i * 3 + 2]);
        }
    }

    public static LegionClusterPacket decode(FriendlyByteBuf buf) {
        int owner = buf.readVarInt(), arm = buf.readVarInt(), n = Math.min(buf.readVarInt(), 512);
        int[] states = new int[n];
        float[] offsets = new float[n * 3];
        for (int i = 0; i < n; i++) {
            states[i] = buf.readVarInt();
            offsets[i * 3] = buf.readFloat();
            offsets[i * 3 + 1] = buf.readFloat();
            offsets[i * 3 + 2] = buf.readFloat();
        }
        return new LegionClusterPacket(owner, arm, states, offsets);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientLegion.accept(this));
    }
}
