package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClearViewTest {
    private static final Vec3 LOOK = new Vec3(0, 0, 1);

    @Test
    void oneOwnArmsFadeOnlyWhereTheyStandBeforeTheEyes() {
        assertTrue(ClientLegion.seen(0, 0.3, 1.5, LOOK) < 0.1, "an arm right before the eyes is still in the way");
        assertTrue(ClientLegion.seen(0, 1, 4.5, LOOK) < 0.6, "an arm four blocks ahead is not faded at all");
        assertEquals(1, ClientLegion.seen(0, 0, 12, LOOK), 1.0E-9, "a hand at work far ahead is faded");
        assertEquals(1, ClientLegion.seen(0, 1, -3, LOOK), 1.0E-9, "an arm behind is faded");
        assertEquals(1, ClientLegion.seen(3, 0, 0.5, LOOK), 1.0E-9, "an arm well aside is faded");
    }

    @org.junit.jupiter.api.Test
    void armsCrossingTheMiddleOfTheViewFadeButTheirHandsDoNot() {
        assertTrue(ClientLegion.across(0, 1, 10, LOOK, 8) < 0.3, "an arm's length right across the middle, far off, still stands in the way");
        assertEquals(1, ClientLegion.across(0, 1, 14, LOOK, 1), 1.0E-9, "the hand at its work is faded");
        assertEquals(1, ClientLegion.across(8, 2, 6, LOOK, 8), 1.0E-9, "an arm off to the side is faded");
        assertEquals(1, ClientLegion.across(0, 0, -5, LOOK, 8), 1.0E-9, "an arm behind is faded");
    }
}
