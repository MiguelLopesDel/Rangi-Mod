package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class BorneHandsGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    @GameTest(template = "limbo_test_empty", batch = "borne_hands", timeoutTicks = 40)
    public static void aRiderIsNeverHurtByTheHandsComingDown(GameTestHelper h) {
        var level = h.getLevel();
        var rider = new net.minecraft.world.entity.animal.Pig(net.minecraft.world.entity.EntityType.PIG, level);
        BorneHands hands = io.github.miguellopesdel.rangi.registry.ModEntities.BORNE_HANDS.get().create(level);
        check(hands != null, "No hands");
        var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(3.5, 2, 3.5));
        hands.moveTo(at.x, at.y, at.z);
        rider.moveTo(at.x, at.y, at.z);
        level.addFreshEntity(hands);
        level.addFreshEntity(rider);
        rider.startRiding(hands, true);
        float health = rider.getHealth();
        // a long way down, as a mount would pass it on to its rider
        hands.fallDistance = 30;
        hands.causeFallDamage(30, 1, level.damageSources().fall());
        check(rider.getHealth() == health, "The rider was hurt by the hands coming down: " + (health - rider.getHealth()));
        // and coming down never counts as falling for them
        hands.move(net.minecraft.world.entity.MoverType.SELF, new net.minecraft.world.phys.Vec3(0, -0.5, 0));
        check(hands.fallDistance == 0, "The hands counted a fall of " + hands.fallDistance);
        rider.discard();
        hands.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "borne_hands", timeoutTicks = 40)
    public static void theHandsSetOneDownOnlyWhereItIsSafeToStand(GameTestHelper h) {
        // a floor of lava and magma, but for one stone block off to the side
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                h.setBlock(new BlockPos(x, 1, z), (x + z) % 2 == 0 ? Blocks.MAGMA_BLOCK : Blocks.LAVA);
                h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        }
        h.setBlock(new BlockPos(6, 1, 6), Blocks.STONE);
        // nothing burning beside it
        for (BlockPos p : new BlockPos[]{new BlockPos(5, 1, 6), new BlockPos(7, 1, 6), new BlockPos(6, 1, 5), new BlockPos(6, 1, 7),
                new BlockPos(5, 1, 5), new BlockPos(7, 1, 7), new BlockPos(5, 1, 7), new BlockPos(7, 1, 5)}) {
            h.setBlock(p, Blocks.STONE);
        }
        BlockPos stone = h.absolutePos(new BlockPos(6, 2, 6));
        check(BorneHands.safe(h.getLevel(), stone), "Stone with room above is not safe");
        check(!BorneHands.safe(h.getLevel(), h.absolutePos(new BlockPos(0, 2, 0))), "Magma passed for safe ground");
        check(!BorneHands.safe(h.getLevel(), h.absolutePos(new BlockPos(1, 2, 0))), "Lava passed for safe ground");
        Vec3 above = Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 6, 1)));
        BlockPos found = BorneHands.safeGround(h.getLevel(), above, 7);
        check(found != null, "No safe ground found");
        check(BorneHands.safe(h.getLevel(), found), "Unsafe ground chosen: " + found);
        check(!h.getLevel().getBlockState(found.below()).is(Blocks.MAGMA_BLOCK), "Set down on magma");
        h.succeed();
    }
}
