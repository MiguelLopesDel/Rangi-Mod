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
