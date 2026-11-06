package io.github.miguellopesdel.rangi.launch;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class TimeFlightGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer flier(ServerLevel level, String name) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, true);
        RangiPowers.setTimeFlight(p, true);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        return p;
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void flightTearsTheRouteButSparesContainersAndBedrock(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(1, 1, 1));
        // On the route (body: y 0..1, z 0): stone at y1 goes, a chest at y0 and bedrock stay.
        for (int y = 0; y < 3; y++) for (int z = 0; z < 2; z++) level.setBlock(base.offset(3, y, z), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(base.offset(3, 0, 0), Blocks.CHEST.defaultBlockState(), 3);
        level.setBlock(base.offset(4, 1, 0), Blocks.BEDROCK.defaultBlockState(), 3);
        FakePlayer p = flier(level, "alice-flight");
        TimeFlight.forget(p);
        check(TimeFlight.phasing(p), "Time-flight player must phase");
        p.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        TimeFlight.tick(p);
        p.moveTo(base.getX() + 5.5, base.getY(), base.getZ() + 0.5);
        TimeFlight.tick(p);
        check(level.getBlockState(base.offset(3, 1, 0)).isAir(), "Stone on the route was not torn out");
        check(level.getBlockState(base.offset(3, 0, 0)).is(Blocks.CHEST), "A container was destroyed");
        check(level.getBlockState(base.offset(4, 1, 0)).is(Blocks.BEDROCK), "Bedrock was destroyed");
        check(level.getBlockState(base.offset(3, 0, 1)).is(Blocks.STONE), "A block beside the route was destroyed");
        check(level.getBlockState(base.offset(3, 2, 0)).is(Blocks.STONE), "A block above the body was destroyed");
        TimeFlight.forget(p);
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void transitHidesTheBodyAndLeavesTheRouteAlone(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlock(base.offset(3, 0, 0), Blocks.STONE.defaultBlockState(), 3);
        FakePlayer p = flier(level, "bob-flight");
        TimeFlight.forget(p);
        p.setInvisible(false);
        p.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
        TimeFlight.tick(p);
        TimeFlight.beginTransit(p);
        check(TimeFlight.inTransit(p) && p.isInvisible(), "Transit did not begin");
        // The body must not sweep anything while the virtual flight is under way.
        p.moveTo(base.getX() + 5.5, base.getY(), base.getZ() + 0.5);
        TimeFlight.tick(p);
        check(level.getBlockState(base.offset(3, 0, 0)).is(Blocks.STONE), "Transit swept terrain");
        TimeFlight.endTransit(p, new Vec3(base.getX() + 40, base.getY(), base.getZ()));
        check(!TimeFlight.inTransit(p) && !p.isInvisible(), "Transit did not end cleanly");
        RangiPowers.setTimeFlight(p, false);
        TimeFlight.beginTransit(p);
        check(!TimeFlight.inTransit(p), "Transit began without time-flight");
        TimeFlight.forget(p);
        h.succeed();
    }
}
