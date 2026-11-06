package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;

/** Resumable excavation: every candidate is visited once, even across exhausted tick budgets. */
final class RavageCut {
    final BlockPos centre;
    final int radius;
    private final int diameter, volume;
    private int cursor;

    RavageCut(BlockPos centre, int radius) {
        this.centre = centre.immutable();
        this.radius = radius;
        diameter = radius * 2 + 1;
        volume = diameter * diameter * diameter;
    }

    boolean next(BlockPos.MutableBlockPos out) {
        if (done()) return false;
        int index = cursor++;
        int x = index / (diameter * diameter) - radius;
        int y = index / diameter % diameter - radius;
        int z = index % diameter - radius;
        out.set(centre.getX() + x, centre.getY() + y, centre.getZ() + z);
        return true;
    }

    boolean contains(BlockPos pos) {
        return pos.distSqr(centre) <= radius * radius;
    }

    boolean done() { return cursor >= volume; }
}
