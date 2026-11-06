package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RavageCutTest {
    @Test
    void resumingInSmallBudgetsVisitsTheEntireCutExactlyOnce() {
        BlockPos centre = new BlockPos(-31, 64, 17);
        RavageCut cut = new RavageCut(centre, 7);
        Set<BlockPos> visited = new HashSet<>();
        Set<BlockPos> removed = new HashSet<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int ticks = 0;
        while (!cut.done()) {
            ticks++;
            for (int budget=0;budget<41 && cut.next(cursor);budget++) {
                assertTrue(visited.add(cursor.immutable()), "resumed scan repeated a block");
                if(cut.contains(cursor)) removed.add(cursor.immutable());
            }
        }
        assertTrue(ticks > 1);
        assertEquals(15*15*15, visited.size());
        assertTrue(removed.size() > 1400);
        assertTrue(removed.contains(centre.offset(7,0,0)));
        assertTrue(removed.contains(centre.offset(0,-7,0)));
        assertFalse(removed.contains(centre.offset(7,7,7)));
        assertFalse(cut.next(cursor));
    }
}
