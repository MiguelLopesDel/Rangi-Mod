package io.github.miguellopesdel.rangi.impact;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImpactPhysicsTest {
    @Test
    void aFiveMillionCubicMetreMountainAtFullSpeedOpensACraterAboutAKilometreAcross() {
        double r = ImpactPhysics.craterRadius(5e6, 900);
        assertTrue(r > 350 && r < 650, "crater radius " + r);
        // (smaller and slower: smaller)
        assertTrue(ImpactPhysics.craterRadius(5e5, 900) < r);
        assertTrue(ImpactPhysics.craterRadius(5e6, 400) < r);
    }

    @Test
    void aMegatonBlastFallsOffAsBlastsDo() {
        double megaton = 4.184e15;
        // windows go some ten kilometres out, buildings some four or five
        double windows = ImpactPhysics.reach(megaton, 1), buildings = ImpactPhysics.reach(megaton, 5);
        assertTrue(windows > 9000 && windows < 13000, "1 psi at " + windows);
        assertTrue(buildings > 3800 && buildings < 5500, "5 psi at " + buildings);
        // the nearer, the harder, always
        double last = Double.MAX_VALUE;
        for (int d = 10; d < 40000; d += 250) {
            double p = ImpactPhysics.overpressure(megaton, d);
            assertTrue(p < last, "not falling at " + d);
            last = p;
        }
    }

    @Test
    void theBlastLastsSecondsAndItsWindIsAGale() {
        double megaton = 4.184e15, five = ImpactPhysics.reach(megaton, 5);
        double t = ImpactPhysics.outward(megaton, five) / 20;
        assertTrue(t > 1.5 && t < 4, "positive phase " + t + " s at 5 psi");
        assertTrue(ImpactPhysics.outward(megaton, five * 2) > ImpactPhysics.outward(megaton, five), "longer farther out");
        double wind = ImpactPhysics.wind(megaton, five);
        assertTrue(wind > 60 && wind < 80, "wind " + wind + " m/s at 5 psi");
        assertTrue(ImpactPhysics.dusty(megaton) < five && ImpactPhysics.dustTime(megaton) > 20 * 20);
    }

    @Test
    void theAftermathGrowsWithTheStrike() {
        double megaton = 4.184e15, small = megaton / 1000;
        assertTrue(ImpactPhysics.columnHeight(megaton) > ImpactPhysics.columnHeight(small));
        assertTrue(ImpactPhysics.climateRadius(megaton) > 2000 && ImpactPhysics.climateRadius(megaton) < 6000);
        assertTrue(ImpactPhysics.climateDays(megaton) > 2 && ImpactPhysics.climateDays(megaton) < 5);
        assertTrue(ImpactPhysics.ejecta(megaton) > ImpactPhysics.ejecta(small));
    }
}
