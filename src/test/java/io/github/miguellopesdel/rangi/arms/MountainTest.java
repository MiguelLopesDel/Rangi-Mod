package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Finding a whole mountain in the ground about it. */
class MountainTest {
    /** Plains at 64 with a cone of a mountain on them (and a hill apart from it), bedrock up to -60. */
    private static Mountain.Ground land(double peak, double radius, boolean hill) {
        return new Mountain.Ground() {
            @Override public boolean known(int x, int z) { return true; }
            @Override public int ground(int x, int z) {
                double r = Math.hypot(x, z);
                int h = 64;
                if (r < radius) h = (int) Math.max(h, 64 + peak * (1 - r / radius));
                // a hill well away from it, not joined to it
                if (hill && Math.hypot(x - 150, z) < 15) h = Math.max(h, 64 + 20);
                return h;
            }
            @Override public int top(int x, int z) { return ground(x, z) + (x == 0 && z == 0 ? 6 : 0); }
            @Override public int bottom(int x, int z) { return -59; }
        };
    }

    @Test
    void aMountainIsTakenWholeFromAboveTheBedrockToItsTop() {
        Mountain m = Mountain.find(land(180, 100, false), 10, 5, null);
        assertFalse(m.empty());
        // all of it from just above the bedrock, up to its very top (the tree on the peak too)
        assertEquals(-59, m.low(0, 0));
        assertEquals(64 + 180 + 6, m.high(0, 0));
        assertTrue(m.has(0, -59, 0) && m.has(0, 200, 0) && !m.has(0, -60, 0));
        // as wide as it rises over the plains (but for the last of its foot, where it is barely above them)
        assertTrue(m.has(85, 70, 0), "its slopes are part of it");
        assertTrue(!m.has(130, 64, 0) && m.high(130, 0) == Integer.MIN_VALUE, "the plains are not");
        assertTrue(m.maxX - m.minX > 160 && m.maxX - m.minX < 205, "about as wide as it is: " + (m.maxX - m.minX));
    }

    @Test
    void onlyWhatHangsTogetherWithItIsTaken() {
        Mountain m = Mountain.find(land(180, 100, true), 0, 0, null);
        assertEquals(Integer.MIN_VALUE, m.high(150, 0), "a hill apart from it is left");
    }

    @Test
    void theFlatLandIsNoMountain() {
        Mountain.Ground flat = new Mountain.Ground() {
            @Override public boolean known(int x, int z) { return true; }
            @Override public int ground(int x, int z) { return 64; }
            @Override public int top(int x, int z) { return 64; }
            @Override public int bottom(int x, int z) { return -59; }
        };
        Mountain m = Mountain.find(flat, 0, 0, null);
        // aimed at flat land, nothing (not every column of the land, down to the bedrock)
        assertTrue(m.empty(), "flat land taken: " + m.columns);
    }

    @Test
    void theHandsHoldACoarseCopyOfItNoMoreThanFortyCellsAcross() {
        Mountain m = Mountain.find(land(180, 100, false), 0, 0, null);
        int k = m.cell();
        long[] cells = m.proxy();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (long c : cells) {
            minX = Math.min(minX, BlockPos.getX(c));
            maxX = Math.max(maxX, BlockPos.getX(c));
            maxY = Math.max(maxY, BlockPos.getY(c));
        }
        assertTrue(maxX - minX + 1 <= Mountain.PROXY + 1 && maxY + 1 <= Mountain.PROXY + 1, "too fine a copy: " + (maxX - minX + 1) + " by " + (maxY + 1));
        // and as big as it, cell for cell (its height in cells times the cell is its height, but for a cell or
        // two at its top, where only a column through a cell's middle is looked at)
        assertEquals(m.top - m.base + 1, (maxY + 1) * k, 2 * k);
    }

    @Test
    void unknownGroundIsNotTaken() {
        Mountain.Ground half = new Mountain.Ground() {
            final Mountain.Ground all = land(180, 100, false);
            @Override public boolean known(int x, int z) { return x < 40; }
            @Override public int ground(int x, int z) { return all.ground(x, z); }
            @Override public int top(int x, int z) { return all.top(x, z); }
            @Override public int bottom(int x, int z) { return all.bottom(x, z); }
        };
        Mountain m = Mountain.find(half, 0, 0, null);
        assertTrue(m.maxX < 40, "took ground it does not know: " + m.maxX);
    }

    /** Two mountains standing side by side, joined by a col high above the plains. */
    private static Mountain.Ground twins() {
        return new Mountain.Ground() {
            @Override public boolean known(int x, int z) { return true; }
            @Override public int ground(int x, int z) {
                double a = 64 + 150 * Math.max(0, 1 - Math.hypot(x + 60, z) / 80);
                double b = 64 + 120 * Math.max(0, 1 - Math.hypot(x - 60, z) / 80);
                return (int) Math.max(64, Math.max(a, b));
            }
            @Override public int top(int x, int z) { return ground(x, z); }
            @Override public int bottom(int x, int z) { return -59; }
        };
    }

    @Test
    void ofTwoMountainsJoinedByAColOnlyTheOneAimedAtIsTaken() {
        // aimed at the lower one's slope: that mountain, up to the col between them, not the other
        Mountain m = Mountain.find(twins(), 80, 10, null);
        assertFalse(m.empty());
        assertNotEquals(Integer.MIN_VALUE, m.high(60, 0), "its own top");
        assertEquals(Integer.MIN_VALUE, m.high(-60, 0), "the other mountain's top taken too");
        assertTrue(m.maxX - m.minX < 140, "spread over both: " + (m.maxX - m.minX));
        // and aimed at the higher one, that one
        Mountain other = Mountain.find(twins(), -70, 5, null);
        assertNotEquals(Integer.MIN_VALUE, other.high(-60, 0));
        assertEquals(Integer.MIN_VALUE, other.high(60, 0));
    }

    @Test
    void aMountainSentIsTheMountainFound() {
        Mountain m = Mountain.find(land(180, 100, false), 10, 5, null);
        Mountain sent = Mountain.of(10, 5, m.columnList());
        assertEquals(m.columns, sent.columns);
        assertArrayEquals(m.columnList(), sent.columnList());
    }

    /** Flat land at 64, with what stands on it marked by kind (trees ten blocks tall, buildings six). */
    private static Mountain.Ground plain(java.util.function.BiFunction<Integer, Integer, Integer> kind) {
        return new Mountain.Ground() {
            @Override public boolean known(int x, int z) { return true; }
            @Override public int ground(int x, int z) { return 64; }
            @Override public int soil(int x, int z) { return 64; }
            @Override public int kind(int x, int z) { return kind.apply(x, z); }
            @Override public int top(int x, int z) {
                int k = kind.apply(x, z);
                return k == Mountain.TREE ? 74 : k == Mountain.BUILT ? 70 : 64;
            }
            @Override public int bottom(int x, int z) { return -59; }
        };
    }

    @Test
    void aWoodIsTakenWholeWithItsGroundAndNotTheWoodBeyondIt() {
        // trees every few blocks over a wood 60 across (a clearing of 9 in its middle), and another wood 30 blocks off
        Mountain.Ground land = plain((x, z) -> {
            boolean wood = Math.abs(x) <= 30 && Math.abs(z) <= 30, other = x >= 61 && x <= 90 && Math.abs(z) <= 30;
            boolean clearing = Math.abs(x) <= 4 && Math.abs(z) <= 4;
            boolean tree = Math.floorMod(x, 4) < 2 && Math.floorMod(z, 4) < 2;
            return (wood && !clearing || other) && tree ? Mountain.TREE : Mountain.GROUND;
        });
        Mountain m = Mountain.find(land, 13, 13, null, Mountain.TREE);
        assertFalse(m.empty());
        assertTrue(m.has(12, 74, 12), "its trees");
        assertTrue(m.has(14, 64, 14), "the ground between its trees");
        assertTrue(m.has(0, 64, 0), "its clearing");
        assertEquals(64 - 3, m.low(12, 12), "taken with its roots, not down to the bedrock");
        assertEquals(Integer.MIN_VALUE, m.high(76, 0), "the wood beyond it");
        assertEquals(Integer.MIN_VALUE, m.high(40, 0), "the open land about it");
    }

    @Test
    void aPlaceIsTakenWholeWithItsYardsButNotAHouseFarOff() {
        // four houses about a yard, and a house far off
        Mountain.Ground land = plain((x, z) -> {
            boolean house = (Math.abs(Math.abs(x) - 8) <= 4 && Math.abs(Math.abs(z) - 8) <= 4) || Math.abs(x - 60) <= 3 && Math.abs(z) <= 3;
            return house ? Mountain.BUILT : Mountain.GROUND;
        });
        Mountain m = Mountain.find(land, 8, 8, null, Mountain.BUILT);
        assertTrue(m.has(-8, 68, -8) && m.has(8, 68, -8) && m.has(-8, 68, 8), "all its houses");
        assertTrue(m.has(0, 64, 0), "the yard between them");
        assertEquals(Integer.MIN_VALUE, m.high(60, 0), "a house far off");
        assertEquals(64 - 2, m.low(8, 8), "taken with its footing");
    }
}
