package io.github.miguellopesdel.rangi.client;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is outlined before it is torn up shows only its outside edges, each once. */
class UprootOutlineTest {
    private static int segments(List<BlockPos> blocks) {
        return ClientUproot.edges(blocks).length / 6;
    }

    @Test
    void onlyTheOutsideEdgesAreDrawnEachOnce() {
        assertEquals(12, segments(List.of(new BlockPos(3, 70, -2))), "a block");
        // two side by side: the box's long edges in two pieces each, and its ends; nothing where they meet
        assertEquals(16, segments(List.of(new BlockPos(0, 64, 0), new BlockPos(1, 64, 0))), "two blocks");
        // a solid 3x3x3: its twelve edges, each in three pieces; nothing on its faces or inside it
        List<BlockPos> cube = new ArrayList<>();
        for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) for (int z = 0; z < 3; z++) cube.add(new BlockPos(x, y, z));
        assertEquals(36, segments(cube), "a solid cube");
        // two blocks touching only along an edge: that edge is a crease of the whole, drawn once
        float[] e = ClientUproot.edges(List.of(new BlockPos(0, 0, 0), new BlockPos(1, 1, 0)));
        assertEquals(24 - 1, e.length / 6, "two blocks edge to edge");
        for (int i = 0; i < e.length; i += 6) {
            double length = Math.abs(e[i + 3] - e[i]) + Math.abs(e[i + 4] - e[i + 1]) + Math.abs(e[i + 5] - e[i + 2]);
            assertTrue(Math.abs(length - 1) < 1e-6, "an edge not a block long");
        }
    }
}
