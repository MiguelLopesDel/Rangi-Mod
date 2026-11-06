package io.github.miguellopesdel.rangi.authority;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class BlackHoleVariantGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    /** A white hole drives things away; a lens alone pulls nothing; a black hole pulls in. */
    @GameTest(template = "limbo_test_empty", batch = "black_hole_variants", timeoutTicks = 60)
    public static void whiteHolesPushLensesDoNothingBlackHolesPull(GameTestHelper h) {
        var level = h.getLevel();
        Vec3 at = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 3, 4)));
        double[] moved = new double[3];
        int[] kinds = {BlackHoles.WHITE, BlackHoles.LENS, BlackHoles.BLACK};
        for (int i = 0; i < 3; i++) {
            Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
            z.moveTo(at.x + 6, at.y - 1, at.z);
            z.setDeltaMovement(Vec3.ZERO);
            BlackHoles.Hole hole = BlackHoles.spawn(UUID.randomUUID(), level, at, kinds[i]);
            hole.age = 1; // an odd tick: the white hole drives, but tears no ground (the test's floor stays)
            BlackHoles.act(level, hole);
            moved[i] = z.getDeltaMovement().x; // + away from the hole, - toward it
            BlackHoles.clear(level);
            z.discard();
        }
        check(moved[0] > 0.01, "The white hole did not drive the zombie away: " + moved[0]);
        check(Math.abs(moved[1]) < 1e-6, "The lens pulled: " + moved[1]);
        check(moved[2] < -0.01, "The black hole did not pull the zombie in: " + moved[2]);
        h.succeed();
    }

    /** A thrown hole flies straight on, then stops at the first block. */
    @GameTest(template = "limbo_test_empty", batch = "black_hole_variants", timeoutTicks = 60)
    public static void aThrownHoleStopsAtTheFirstBlock(GameTestHelper h) {
        var level = h.getLevel();
        Vec3 from = Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 3, 1)));
        BlockPos wall = BlockPos.containing(from.add(10, 0, 0));
        level.setBlock(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        BlackHoles.Hole hole = BlackHoles.spawn(UUID.randomUUID(), level, from, BlackHoles.PROJECTILE);
        hole.size = 0.35F;
        hole.velocity = new Vec3(BlackHoles.PROJECTILE_SPEED, 0, 0);
        for (int i = 0; i < 20; i++) {
            BlackHoles.act(level, hole);
        }
        boolean stopped = hole.velocity.lengthSqr() < 1e-9;
        boolean before = hole.pos.x < wall.getX() && hole.pos.x > from.x + 5;
        BlackHoles.clear(level);
        level.setBlock(wall, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        check(stopped, "The thrown hole did not stop at the block");
        check(before, "It stopped in the wrong place: " + hole.pos);
        h.succeed();
    }

    /** The horizon over you swallows a shot that comes near; your own shots leave freely. */
    @GameTest(template = "limbo_test_empty", batch = "black_hole_variants", timeoutTicks = 60)
    public static void theHorizonSwallowsShots(GameTestHelper h) {
        var level = h.getLevel();
        Zombie owner = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
        Arrow theirs = EntityType.ARROW.create(level);
        theirs.moveTo(owner.getX() + 2, owner.getY() + 1, owner.getZ());
        theirs.setNoGravity(true);
        level.addFreshEntity(theirs);
        Arrow mine = EntityType.ARROW.create(level);
        mine.setOwner(owner);
        mine.moveTo(owner.getX() - 2, owner.getY() + 1, owner.getZ());
        mine.setNoGravity(true);
        level.addFreshEntity(mine);
        int swallowed = BlackHoles.swallowShots(level, owner);
        boolean gone = theirs.isRemoved(), kept = !mine.isRemoved();
        mine.discard();
        owner.discard();
        check(swallowed == 1 && gone, "The horizon did not swallow the shot");
        check(kept, "The horizon swallowed its owner's own shot");
        h.succeed();
    }

    /** The equations: what tears loose where, and what an impact or a slam does. */
    @GameTest(template = "limbo_test_empty", batch = "black_hole_variants", timeoutTicks = 20)
    public static void theWhiteHolesEquationsHold(GameTestHelper h) {
        check(WhiteHole.tears(0.5, 10.0), "Dirt should tear loose 10 blocks out");
        check(!WhiteHole.tears(6.0, 10.0) && WhiteHole.tears(6.0, 5.0), "Stone should hold at 10 blocks but tear at 5");
        check(!WhiteHole.tears(1200.0, 1.0), "Obsidian should never tear loose");
        check(!WhiteHole.tears(3600000.0, 0.5), "Bedrock should never tear loose");
        check(WhiteHole.impactDamage(1.0, 2.0) > WhiteHole.impactDamage(1.0, 1.0) && WhiteHole.impactDamage(1.0, 0.0) == 0,
                "A slam's damage should grow with the speed lost");
        check(WhiteHole.debrisDamage(2.0, 1.5) > WhiteHole.debrisDamage(1.0, 1.5), "A heavier flying block should hurt more");
        h.succeed();
    }

    /** In the world: the ground near tears loose and flies out; the stronger holds. */
    @GameTest(template = "limbo_test_empty", batch = "white_hole_tear", timeoutTicks = 40)
    public static void aWhiteHoleTearsTheGroundLoose(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(4, 1, 4));
        Vec3 at = new Vec3(base.getX() + 0.5, 150.5, base.getZ() + 0.5);
        BlockPos dirt = BlockPos.containing(at.add(6, 0, 0)), stone = BlockPos.containing(at.add(0, 0, 9)), obsidian = BlockPos.containing(at.add(-2, 0, 0));
        level.setBlock(dirt, net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(stone, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(obsidian, net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState(), 3);
        BlackHoles.Hole hole = BlackHoles.spawn(UUID.randomUUID(), level, at, BlackHoles.WHITE);
        int torn = WhiteHole.tear(level, hole, null);
        boolean dirtGone = level.getBlockState(dirt).isAir();
        boolean flying = hole.debris.stream().anyMatch(d -> d.getBlockState().is(net.minecraft.world.level.block.Blocks.DIRT)
                && d.getDeltaMovement().x > 0.01);
        boolean stoneHeld = level.getBlockState(stone).is(net.minecraft.world.level.block.Blocks.STONE);
        boolean obsidianHeld = level.getBlockState(obsidian).is(net.minecraft.world.level.block.Blocks.OBSIDIAN);
        hole.debris.forEach(net.minecraft.world.entity.Entity::discard);
        BlackHoles.clear(level);
        level.setBlock(stone, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(obsidian, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        check(torn >= 1 && dirtGone && flying, "The dirt did not tear loose and fly out");
        check(stoneHeld, "Stone 9 blocks out was torn loose");
        check(obsidianHeld, "Obsidian was torn loose");
        h.succeed();
    }

    /** A flying block breaks through glass and goes on slowed; obsidian stops it; fast enough, it shatters. */
    @GameTest(template = "limbo_test_empty", batch = "white_hole_tear", timeoutTicks = 40)
    public static void flyingBlocksBreakWhatTheirImpactCan(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(4, 1, 4));
        BlockPos from = new BlockPos(base.getX(), 160, base.getZ());
        Vec3 fast = new Vec3(1.5, 0, 0);
        // stone into glass
        level.setBlock(from, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(from.east(), net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState(), 3);
        var debris = net.minecraft.world.entity.item.FallingBlockEntity.fall(level, from, level.getBlockState(from));
        boolean spent = WhiteHole.impact(level, debris, fast, fast.length());
        boolean glassBroke = level.getBlockState(from.east()).isAir();
        boolean goesOn = !spent && debris.getDeltaMovement().x > 0 && debris.getDeltaMovement().x < fast.x;
        debris.discard();
        // stone into obsidian: the obsidian holds, the stone comes to rest
        level.setBlock(from, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(from.east(), net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState(), 3);
        var second = net.minecraft.world.entity.item.FallingBlockEntity.fall(level, from, level.getBlockState(from));
        boolean rests = !WhiteHole.impact(level, second, fast, fast.length());
        boolean obsidianHeld = level.getBlockState(from.east()).is(net.minecraft.world.level.block.Blocks.OBSIDIAN);
        // much faster: it shatters against the obsidian
        boolean shatters = WhiteHole.impact(level, second, new Vec3(4.0, 0, 0), 4.0) && second.isRemoved();
        second.discard();
        level.setBlock(from, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(from.east(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        check(glassBroke && goesOn, "The flying stone did not break through the glass and go on slowed");
        check(rests && obsidianHeld, "The obsidian did not hold, or the stone did not come to rest");
        check(shatters, "A much faster stone did not shatter against the obsidian");
        h.succeed();
    }
}
