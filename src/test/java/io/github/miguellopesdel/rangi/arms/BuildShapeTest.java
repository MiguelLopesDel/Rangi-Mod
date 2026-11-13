package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BuildShapeTest {
    private static final BlockPos FEET = new BlockPos(0, 64, 0);

    private static List<BlockPos> shape(Build.Shape s, BlockPos looked, Direction face) {
        return Build.blocks(null, FEET, Direction.NORTH, looked, face, s);
    }

    @Test
    void eachShapeIsAsBigAsItSaysAndEachPlaceOnce() {
        BlockPos floor = new BlockPos(0, 63, -5);
        assertEquals(25, shape(Build.Shape.WALL, floor, Direction.UP).size());
        assertEquals(10, shape(Build.Shape.PILLAR, floor, Direction.UP).size());
        assertEquals(72, shape(Build.Shape.BRIDGE, floor, Direction.UP).size());
        assertEquals(48, shape(Build.Shape.STAIR, floor, Direction.UP).size());
        for (Build.Shape s : Build.Shape.values()) {
            List<BlockPos> b = shape(s, floor, Direction.UP);
            assertEquals(b.size(), new HashSet<>(b).size(), s + " lays a place twice");
        }
    }

    @Test
    void aWallStandsOnWhatIsLookedAtAndNothingIsLaidWhereOneStands() {
        BlockPos floor = new BlockPos(0, 63, -5);
        for (BlockPos p : shape(Build.Shape.WALL, floor, Direction.UP)) {
            assertTrue(p.getY() >= 64, "a wall block under the floor: " + p);
            assertEquals(-5, p.getZ(), "a wall not square to the way one faces: " + p);
        }
        for (BlockPos p : shape(Build.Shape.DOME, floor, Direction.UP)) {
            assertNotEquals(FEET, p);
            assertNotEquals(FEET.above(), p);
        }
    }

    @Test
    void aBridgeGoesOutAheadUnderfootFromTheNearestEnd() {
        List<BlockPos> bridge = shape(Build.Shape.BRIDGE, FEET, Direction.UP);
        for (BlockPos p : bridge) {
            assertEquals(63, p.getY());
            assertTrue(p.getZ() < 0, "a bridge block behind: " + p);
        }
        assertTrue(bridge.get(0).distSqr(FEET) <= bridge.get(bridge.size() - 1).distSqr(FEET));
    }
}
