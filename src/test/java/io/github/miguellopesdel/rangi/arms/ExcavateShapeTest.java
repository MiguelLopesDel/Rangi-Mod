package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcavateShapeTest {
    private static List<BlockPos> dig(Excavate.Shape shape, Direction face) {
        return Excavate.blocks(EmptyBlockGetter.INSTANCE, new BlockPos(0, 64, 0), Direction.NORTH, new BlockPos(0, 64, -3), face, shape);
    }

    @Test
    void tunnelsWallsAndStairsAreTheShapesTheySay() {
        // into a wall looked at from the south: a tunnel going north, as deep as tunnels go
        List<BlockPos> small = dig(Excavate.Shape.SMALL_TUNNEL, Direction.SOUTH), large = dig(Excavate.Shape.LARGE_TUNNEL, Direction.SOUTH);
        assertEquals(Excavate.DEPTH * 2, small.size());
        assertEquals(Excavate.DEPTH * 9, large.size());
        for (BlockPos p : large) assertTrue(p.getZ() <= -3 && p.getZ() > -3 - Excavate.DEPTH && Math.abs(p.getX()) <= 1 && Math.abs(p.getY() - 64) <= 1, "" + p);
        assertEquals(25, dig(Excavate.Shape.WALL, Direction.SOUTH).size());
        // the escape stair climbs the way they face, one up for one ahead, high enough to walk up
        List<BlockPos> stair = dig(Excavate.Shape.ESCAPE, Direction.SOUTH);
        assertTrue(stair.contains(new BlockPos(0, 64, -1)) && stair.contains(new BlockPos(0, 66, -1)) && stair.contains(new BlockPos(0, 74, -11)), "" + stair.subList(0, 6));
        for (Excavate.Shape s : Excavate.Shape.values()) {
            List<BlockPos> blocks = dig(s, Direction.SOUTH);
            assertTrue(blocks.size() <= Excavate.MOST, s + " too many");
            assertEquals(blocks.size(), new HashSet<>(blocks).size(), s + " twice");
        }
    }
}
