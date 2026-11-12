package io.github.miguellopesdel.rangi.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** A piece of the world torn up by someone's arms (its blocks about its origin, and where it came from), or let go of. */
public record UprootPiecePacket(int owner, BlockPos origin, int[] states, short[] local) {
    public static UprootPiecePacket of(int owner, BlockPos origin, List<BlockState> states, List<BlockPos> local) {
        int n = states.size();
        int[] ids = new int[n];
        short[] at = new short[n * 3];
        for (int i = 0; i < n; i++) {
            ids[i] = Block.getId(states.get(i));
            at[i * 3] = (short) local.get(i).getX();
            at[i * 3 + 1] = (short) local.get(i).getY();
            at[i * 3 + 2] = (short) local.get(i).getZ();
        }
        return new UprootPiecePacket(owner, origin, ids, at);
    }

    public static UprootPiecePacket gone(int owner) {
        return new UprootPiecePacket(owner, BlockPos.ZERO, new int[0], new short[0]);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeBlockPos(origin);
        buf.writeVarInt(states.length);
        for (int i = 0; i < states.length; i++) {
            buf.writeVarInt(states[i]);
            buf.writeShort(local[i * 3]);
            buf.writeShort(local[i * 3 + 1]);
            buf.writeShort(local[i * 3 + 2]);
        }
    }

    public static UprootPiecePacket decode(FriendlyByteBuf buf) {
        int owner = buf.readVarInt();
        BlockPos origin = buf.readBlockPos();
        int n = Math.min(buf.readVarInt(), io.github.miguellopesdel.rangi.arms.Uproot.MOST);
        int[] states = new int[n];
        short[] local = new short[n * 3];
        for (int i = 0; i < n; i++) {
            states[i] = buf.readVarInt();
            local[i * 3] = buf.readShort();
            local[i * 3 + 1] = buf.readShort();
            local[i * 3 + 2] = buf.readShort();
        }
        return new UprootPiecePacket(owner, origin, states, local);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientUproot.accept(this));
    }
}
