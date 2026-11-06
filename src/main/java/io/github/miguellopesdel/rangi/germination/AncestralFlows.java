package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.network.AncestralAbsorbPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

/**
 * Shows players nearby what a tree absorbs: a root reaching from the spot to the seed, drawing the
 * block, water, lava or a creature's life along it. Only a few a tick, however much it eats.
 */
public final class AncestralFlows {
    /** Flows shown per tick, over all trees, and how far away players still see them. */
    private static final int PER_TICK = 3;
    private static final double RANGE = 160;
    private static long tick = Long.MIN_VALUE;
    private static int sent;

    private AncestralFlows() {
    }

    /** A block (or fluid) the tree took at {@code pos}. */
    static void block(ServerLevel level, ColossalTrees.Tree t, BlockPos pos, BlockState state) {
        int kind = state.is(Blocks.WATER) ? 1 : state.is(Blocks.LAVA) ? 2 : 0;
        send(level, t, Vec3.atCenterOf(pos), kind, kind == 0 ? Block.getId(state) : 0);
    }

    /** A creature's life the tree took, from where it fell. */
    static void creature(ServerLevel level, ColossalTrees.Tree t, Vec3 at) {
        send(level, t, at, 3, 0);
    }

    private static void send(ServerLevel level, ColossalTrees.Tree t, Vec3 from, int kind, int state) {
        long now = level.getGameTime();
        if (now != tick) {
            tick = now;
            sent = 0;
        }
        // creatures always show; blocks only a few at a time
        if (kind != 3 && (sent >= PER_TICK || level.random.nextInt(4) != 0)) {
            return;
        }
        sent++;
        Vec3 to = Vec3.atCenterOf(t.seed);
        var packet = new AncestralAbsorbPacket(from, to, kind, state);
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(from) < RANGE * RANGE || player.distanceToSqr(to) < RANGE * RANGE) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
            }
        }
    }
}
