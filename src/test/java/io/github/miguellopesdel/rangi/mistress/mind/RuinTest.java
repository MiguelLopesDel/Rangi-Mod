package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuinTest {
    @Test
    void scaleGoesFromAPitToTheHorizon() {
        assertTrue(Ruin.scale(20, 4).contains("creeper"));
        assertTrue(Ruin.scale(200, 10).contains("crater"));
        assertTrue(Ruin.scale(3000, 30).contains("devastation"));
        assertTrue(Ruin.scale(50000, 120).contains("catastrophe"));
        assertTrue(Ruin.scale(500000, 400).contains("cataclysm"));
    }

    @Test
    void natureIsToldByWhatDidIt() {
        assertTrue(Ruin.describe(30, 5, 0, 0, "a creeper's blast", true, 20, "to the north", true)
                .contains("by a creeper's blast (natural"));
        assertTrue(Ruin.describe(80000, 200, 0, 0, null, false, 900, "to the west", false)
                .startsWith("You felt the ground shake"));
        assertTrue(Ruin.describe(80000, 200, 0, 0, null, false, 900, "to the west", false).contains("simply vanished (not natural"));
        assertTrue(Ruin.describe(50, 8, 40, 0, null, false, 10, "to the east", true).contains("by fire"));
    }

    @Test
    void directionsReadAsACompass() {
        Vec3 here = Vec3.ZERO;
        assertEquals("to the north", Ruin.direction(here, new Vec3(0, 0, -10)));
        assertEquals("to the east", Ruin.direction(here, new Vec3(10, 0, 0)));
        assertEquals("to the south-west", Ruin.direction(here, new Vec3(-10, 0, 10)));
    }
}
