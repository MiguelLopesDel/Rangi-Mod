package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Things thrown by the arms go as fast as the arms' strength gives them, land where they are aimed, and break through by their energy. */
class BallisticsTest {
    @BeforeAll
    static void registries() { io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize(); }

    @Test
    void theArmsThrowAbsurdlyFastAndHeavierThingsFasterStill() {
        double block = Ballistics.launchSpeed(1600), house = Ballistics.launchSpeed(150_000), mountain = Ballistics.launchSpeed(5_000_000);
        assertEquals(400, block, 1, "a block of earth");
        assertTrue(block > 343, "slower than sound");
        assertTrue(house > block && mountain > house, "a heavier thing, in a bigger hand, is not thrown faster");
        assertTrue(mountain <= 900 && Ballistics.launchSpeed(1) >= 150, "out of bounds");
    }

    @Test
    void whatIsThrownLandsWhereItIsAimed() {
        Vec3 from = new Vec3(0, 80, 0);
        for (Vec3 to : new Vec3[]{new Vec3(120, 64, 30), new Vec3(-40, 95, 200), new Vec3(10, 20, -15)}) {
            for (double speed : new double[]{Ballistics.launchSpeed(1600), Ballistics.launchSpeed(150_000)}) {
                Vec3 v = Ballistics.aim(from, to, speed / Ballistics.TICK), at = from;
                // flown as it flies (falling a tick at a time, without the air), until it passes the target
                double best = Double.MAX_VALUE;
                for (int t = 0; t < 400; t++) {
                    v = v.add(0, -Ballistics.G, 0);
                    for (int k = 1; k <= 20; k++) best = Math.min(best, at.add(v.scale(k / 20.0)).distanceTo(to));
                    at = at.add(v);
                }
                assertTrue(best < 1.0, "missed " + to + " by " + best + " at " + speed + " m/s");
            }
        }
    }

    @Test
    void heavierStuffIsHeavierAndAThrownBlockBreaksThroughManyBlocks() {
        double iron = Ballistics.density(Blocks.IRON_BLOCK.defaultBlockState()), stone = Ballistics.density(Blocks.STONE.defaultBlockState());
        double dirt = Ballistics.density(Blocks.DIRT.defaultBlockState()), wood = Ballistics.density(Blocks.OAK_PLANKS.defaultBlockState());
        double wool = Ballistics.density(Blocks.WHITE_WOOL.defaultBlockState());
        assertTrue(iron > stone && stone > dirt && dirt > wood && wood > wool, "densities out of order");
        // a block of earth thrown: the energy it leaves with, against what a block of earth or of stone costs to break
        double mass = Ballistics.mass(Collections.nCopies(1, Blocks.DIRT.defaultBlockState()));
        double v = Ballistics.launchSpeed(mass), energy = 0.5 * mass * v * v;
        double dirtCost = Ballistics.BREAK * dirt * (0.5 + 1), stoneCost = Ballistics.BREAK * stone * (1.5 + 1);
        assertTrue(energy / dirtCost > 30, "through only " + energy / dirtCost + " blocks of earth");
        assertTrue(energy / stoneCost > 10, "through only " + energy / stoneCost + " blocks of stone");
        // the more energy, the wider the ground bursts
        assertTrue(Ballistics.crater(energy) > 3 && Ballistics.crater(energy * 8) > Ballistics.crater(energy) * 1.9);
    }
}
