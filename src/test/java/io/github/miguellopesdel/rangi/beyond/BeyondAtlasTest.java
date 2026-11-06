package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeyondAtlasTest {
    @BeforeAll
    static void registries() {
        io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize();
    }

    private static final long ATLAS = BeyondAtlas.seedOf(12345L);

    @Test
    void theSameCellAlwaysHoldsTheSamePlace() {
        for (int cx = -20; cx <= 20; cx++) {
            for (int cz = -20; cz <= 20; cz++) {
                assertEquals(BeyondAtlas.at(ATLAS, cx, cz), BeyondAtlas.at(ATLAS, cx, cz));
            }
        }
    }

    @Test
    void aPlaceAndItsWholeShapeStayInsideItsCell() {
        for (int cx = -30; cx <= 30; cx++) {
            for (int cz = -30; cz <= 30; cz++) {
                Place p = BeyondAtlas.at(ATLAS, cx, cz);
                if (p == null) continue;
                double reach = p.radius() * p.kind().extent();
                assertTrue(p.centre().x - reach >= cx * (double) BeyondAtlas.CELL && p.centre().x + reach <= (cx + 1) * (double) BeyondAtlas.CELL,
                        "x of " + p);
                assertTrue(p.centre().z - reach >= cz * (double) BeyondAtlas.CELL && p.centre().z + reach <= (cz + 1) * (double) BeyondAtlas.CELL,
                        "z of " + p);
                assertTrue(p.radius() >= p.kind().minRadius && p.radius() <= p.kind().maxRadius, "radius of " + p);
            }
        }
    }

    @Test
    void everyKindTurnsUpAndSomeCellsAreEmpty() {
        Set<Kind> seen = EnumSet.noneOf(Kind.class);
        int empty = 0, twisted = 0;
        for (int cx = -40; cx <= 40; cx++) {
            for (int cz = -40; cz <= 40; cz++) {
                Place p = BeyondAtlas.at(ATLAS, cx, cz);
                if (p == null) {
                    empty++;
                    continue;
                }
                seen.add(p.kind());
                if (p.bizarre()) twisted++;
            }
        }
        assertEquals(EnumSet.allOf(Kind.class), seen);
        assertTrue(empty > 0 && twisted > 0, "empty " + empty + ", twisted " + twisted);
    }

    @Test
    void aDimensionNameLeadsBackToItsPlace() {
        for (int cx = -15; cx <= 15; cx++) {
            for (int cz = -15; cz <= 15; cz++) {
                Place p = BeyondAtlas.at(ATLAS, cx, cz);
                if (p == null) continue;
                assertArrayEquals(new int[]{cx, cz}, BeyondAtlas.cellOf(p.dimension().location()));
                assertEquals(p, BeyondAtlas.placeOf(ATLAS, p.dimension().location()));
            }
        }
        assertNull(BeyondAtlas.cellOf(new net.minecraft.resources.ResourceLocation("minecraft", "overworld")));
        assertNull(BeyondAtlas.cellOf(new net.minecraft.resources.ResourceLocation("rangi", "hyperspace")));
    }

    @Test
    void comingInAndGoingOutMeetAtTheSamePlace() {
        Place p = firstPlace();
        // every direction of approach lands somewhere on the world, and leaving from there
        // comes out on the same side of it
        for (Vec3 dir : new Vec3[]{new Vec3(1, 0, 0), new Vec3(0, 0, -1), new Vec3(0.5, 0.6, 0.3), new Vec3(-0.2, -0.9, 0.4)}) {
            Vec3 from = p.centre().add(dir.normalize().scale(p.radius()));
            double[] ground = p.surfacePoint(from);
            Vec3 out = p.spacePoint(ground[0], ground[1], p.radius());
            assertTrue(out.distanceTo(from) < p.radius() * 0.01, "approach " + dir + " came back at " + out);
        }
    }

    @Test
    void theNearestFindsAPlaceFromInsideIt() {
        Place p = firstPlace();
        Place found = BeyondAtlas.nearest(ATLAS, p.centre().add(p.radius() * 0.3, 0, 0));
        assertNotNull(found);
        assertEquals(p, found);
        assertTrue(found.captures(p.centre()));
    }

    @Test
    void theNearestOfAKindIsTheClosestAmongAllCellsSearched() {
        Vec3 from = new Vec3(1234, 0, -5678);
        for (Kind kind : Kind.values()) {
            Place found = BeyondAtlas.nearestOfKind(ATLAS, from, kind, 30);
            assertNotNull(found, "some " + kind + " within thirty rings");
            assertEquals(kind, found.kind());
            // nothing of that kind (untwisted) in a wide square is any closer
            int cx = Math.floorDiv(1234, BeyondAtlas.CELL), cz = Math.floorDiv(-5678, BeyondAtlas.CELL);
            for (int x = cx - 30; x <= cx + 30; x++) {
                for (int z = cz - 30; z <= cz + 30; z++) {
                    Place p = BeyondAtlas.at(ATLAS, x, z);
                    if (p == null || p.kind() != kind || p.bizarre()) continue;
                    assertTrue(p.centre().distanceToSqr(from) >= found.centre().distanceToSqr(from) - 1e-6, kind + ": " + p + " is closer");
                }
            }
        }
    }

    private static Place firstPlace() {
        for (int cx = 0; ; cx++) {
            Place p = BeyondAtlas.at(ATLAS, cx, 0);
            if (p != null) return p;
        }
    }
}
