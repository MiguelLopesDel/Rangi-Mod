package io.github.miguellopesdel.rangi.firmament;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HyperspaceTest {
    @BeforeAll
    static void registries() {
        io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize();
    }

    /** Seed 0 gives heading 0: the tear runs along x. */
    private static final Vec3 CENTRE = new Vec3(1000, Hyperspace.RIFT_HEIGHT, -500);

    @Test
    void theTearIsLongAlongItsHeadingAndNarrowAcrossIt() {
        assertTrue(Hyperspace.inside(CENTRE, 0, 1000, -500), "the middle of the tear");
        assertTrue(Hyperspace.inside(CENTRE, 0, 1000 + Hyperspace.HALF_LENGTH * 0.9, -500), "far along its length");
        assertFalse(Hyperspace.inside(CENTRE, 0, 1000 + Hyperspace.HALF_LENGTH * 1.01, -500), "past its end");
        assertTrue(Hyperspace.inside(CENTRE, 0, 1000, -500 + Hyperspace.HALF_WIDTH * 0.95), "near its edge, across");
        assertFalse(Hyperspace.inside(CENTRE, 0, 1000, -500 + Hyperspace.HALF_WIDTH * 1.05), "past its edge, across");
    }

    @Test
    void theTearNarrowsTowardItsEnds() {
        double nearEnd = 1000 + Hyperspace.HALF_LENGTH * 0.9;
        assertFalse(Hyperspace.inside(CENTRE, 0, nearEnd, -500 + Hyperspace.HALF_WIDTH * 0.6), "a lens: near the ends it is thin");
    }

    @Test
    void theTearTurnsWithItsSeed() {
        // a heading of a quarter turn: the tear now runs along z
        long quarter = 0x4000;
        assertTrue(Hyperspace.inside(CENTRE, quarter, 1000, -500 + Hyperspace.HALF_LENGTH * 0.9));
        assertFalse(Hyperspace.inside(CENTRE, quarter, 1000 + Hyperspace.HALF_LENGTH * 0.9, -500));
    }
}
