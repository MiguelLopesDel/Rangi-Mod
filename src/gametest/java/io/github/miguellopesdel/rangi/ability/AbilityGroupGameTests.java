package io.github.miguellopesdel.rangi.ability;

import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AbilityGroupGameTests {
    private static FakePlayer player(GameTestHelper helper, String name) {
        var p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), name));
        RangiPowers.set(p, false);
        return p;
    }
    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); }

    @GameTest(template="limbo_test_empty", timeoutTicks=100)
    public static void stoppedTimeCyclesIntoPersistenceAndBack(GameTestHelper helper) {
        var p = player(helper, "group-time");
        RangiPowers.grant(p, RangiAbility.LAUNCH, RangiAbility.PERSISTENCE);
        RangiPowers.select(p, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(p, LaunchMode.BODY_LOCK);
        AbilityGroup.cycle(p);
        check(RangiPowers.selected(p) == RangiAbility.PERSISTENCE, "Persistence is missing after the last time technique");
        AbilityGroup.cycle(p);
        check(RangiPowers.selected(p) == RangiAbility.LAUNCH && RangiPowers.launchMode(p) == LaunchMode.BLOCK, "Group cycle did not wrap to the first technique");
        helper.succeed();
    }
    @GameTest(template="limbo_test_empty", timeoutTicks=100)
    public static void partialGrantCannotAcquirePersistenceThroughGrouping(GameTestHelper helper) {
        var p = player(helper, "group-partial");
        RangiPowers.grant(p, RangiAbility.LAUNCH);
        RangiPowers.select(p, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(p, LaunchMode.BODY_LOCK);
        AbilityGroup.cycle(p);
        check(RangiPowers.selected(p) == RangiAbility.LAUNCH && RangiPowers.launchMode(p) == LaunchMode.BLOCK, "Partial grant escaped its available techniques");
        check(!AbilityGroup.select(p, RangiAbility.PERSISTENCE.ordinal(), 0), "A grouped selection granted an unowned power");
        check(RangiPowers.selected(p) == RangiAbility.LAUNCH, "Rejected selection still changed the active power");
        helper.succeed();
    }
    @GameTest(template="limbo_test_empty", timeoutTicks=100)
    public static void selectionChangesAbilityAndModeTogetherAndRejectsInvalidMode(GameTestHelper helper) {
        var p = player(helper, "group-select");
        RangiPowers.grant(p, RangiAbility.WEIGHT, RangiAbility.DIVISION, RangiAbility.GERMINATION);
        RangiPowers.select(p, RangiAbility.WEIGHT);
        check(AbilityGroup.select(p, RangiAbility.DIVISION.ordinal(), 1), "Valid group technique was rejected");
        check(RangiPowers.selected(p) == RangiAbility.DIVISION && AbilityVariants.current(p, RangiAbility.DIVISION) == 1, "Ability and mode diverged");
        check(!AbilityGroup.select(p, RangiAbility.GERMINATION.ordinal(), Integer.MAX_VALUE), "Invalid mode was accepted");
        check(RangiPowers.selected(p) == RangiAbility.DIVISION && AbilityVariants.current(p, RangiAbility.DIVISION) == 1, "Invalid request partially changed the selection");
        helper.succeed();
    }
}
