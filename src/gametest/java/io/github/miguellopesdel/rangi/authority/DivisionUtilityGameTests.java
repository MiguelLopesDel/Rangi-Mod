package io.github.miguellopesdel.rangi.authority;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class DivisionUtilityGameTests {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static FakePlayer caster(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name));
        RangiPowers.set(p, true); RangiPowers.select(p, RangiAbility.DIVISION);
        p.getPersistentData().remove("rangi:division_hits");
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        return p;
    }
    private static Zombie target(GameTestHelper h) {
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
        z.setNoGravity(true); return z;
    }
    private static Arrow arrow(GameTestHelper h) {
        Arrow a = new Arrow(h.getLevel(), 0, 0, 0);
        Vec3 at = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 4, 4)));
        a.setPos(at); a.setNoGravity(true); a.setDeltaMovement(0, 0, -1); h.getLevel().addFreshEntity(a); return a;
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void bodyRequiresRecentHitOrHalfHealth(GameTestHelper h) {
        FakePlayer p = caster(h, "division-condition"); Zombie z = target(h);
        check(!BodyDivision.cast(p, z, 30), "Healthy non-attacker was divided");
        z.setHealth(z.getMaxHealth() * .5F);
        check(BodyDivision.cast(p, z, 30), "Exactly half health was rejected"); Division.join(z);
        z.setHealth(z.getMaxHealth());
        MinecraftForge.EVENT_BUS.post(new LivingAttackEvent(p, h.getLevel().damageSources().mobAttack(z), 2));
        check(BodyDivision.cast(p, z, 30), "Recent attacker was rejected"); Division.join(z);
        var hits = p.getPersistentData().getCompound("rangi:division_hits");
        long now = p.server.overworld().getGameTime();
        hits.putLong(z.getUUID().toString(), now - 400);
        check(BodyDivision.eligible(p, z), "Hit at the 20 second boundary was rejected");
        hits.putLong(z.getUUID().toString(), now - 401);
        check(!BodyDivision.cast(p, z, 30), "Expired hit still allowed division");
        z.discard(); h.succeed();
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void blockedProjectileAttemptsIdentifyTheirShooter(GameTestHelper h) {
        FakePlayer p = caster(h, "division-shooter"); Zombie z = target(h); Arrow a = arrow(h); a.setOwner(z);
        LivingAttackEvent blocked = new LivingAttackEvent(p, h.getLevel().damageSources().arrow(a, z), 2);
        blocked.setCanceled(true);
        MinecraftForge.EVENT_BUS.post(blocked);
        check(BodyDivision.eligible(p, z), "Projectile shooter did not count as attacker");
        a.discard(); z.discard(); h.succeed();
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void disarmSeparatesWeaponsAndShieldsWithoutTouchingArmour(GameTestHelper h) {
        Zombie z = target(h);
        z.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        z.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        Division.strip(h.getLevel(), z, 10, true);
        check(z.getMainHandItem().isEmpty() && z.getOffhandItem().isEmpty(), "Held equipment remained usable");
        check(z.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "Disarm removed armour");
        h.runAfterDelay(14, () -> {
            check(z.getMainHandItem().is(Items.IRON_SWORD) && z.getOffhandItem().is(Items.SHIELD), "Equipment returned to the wrong slots");
            check(h.getLevel().getEntitiesOfClass(ItemEntity.class, z.getBoundingBox().inflate(5)).isEmpty(), "Equipment was duplicated");
            z.discard(); h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void naturalArmourIsSuspendedAndRestored(GameTestHelper h) {
        Zombie z = target(h); double before = z.getAttributeValue(Attributes.ARMOR);
        check(before > 0, "Fixture has no natural armour"); Division.strip(h.getLevel(), z, 10);
        check(z.getAttributeValue(Attributes.ARMOR) == 0, "Natural armour remained active");
        h.runAfterDelay(14, () -> {
            check(Math.abs(z.getAttributeValue(Attributes.ARMOR) - before) < 1e-6, "Natural protection did not return");
            z.discard(); h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void selectedSectionPreservesItsNeighboursAndInventories(GameTestHelper h) {
        FakePlayer p = caster(h, "division-section");
        BlockPos first = h.absolutePos(new BlockPos(2, 2, 2)), second = first.offset(1, 1, 0), outside = first.offset(2, 0, 0);
        BlockPos.betweenClosed(first, second).forEach(pos -> h.getLevel().setBlock(pos, Blocks.STONE_BRICKS.defaultBlockState(), 3));
        h.getLevel().setBlock(outside, Blocks.STONE_BRICKS.defaultBlockState(), 3);
        h.getLevel().setBlock(second, Blocks.CHEST.defaultBlockState(), 3);
        Division.divideSection(p, first, second, 5);
        check(h.getLevel().getBlockState(first).isAir(), "Selected block remained");
        check(h.getLevel().getBlockState(outside).is(Blocks.STONE_BRICKS), "Selection spread to a neighbour");
        check(h.getLevel().getBlockState(second).is(Blocks.CHEST), "Inventory block was extracted");
        h.runAfterDelay(50, () -> {
            check(h.getLevel().getBlockState(first).is(Blocks.STONE_BRICKS), "Section did not return"); h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=400)
    public static void passageLeavesTheFloorAndCanBeHeldThenReunited(GameTestHelper h) {
        FakePlayer p = caster(h, "division-corridor"); RangiPowers.setMode(p, RangiAbility.DIVISION, Division.STRUCTURE);
        BlockPos start = p.blockPosition().offset(0, 0, 2), floor = start.below();
        h.getLevel().setBlock(floor, Blocks.STONE_BRICKS.defaultBlockState(), 3);
        h.getLevel().setBlock(start, Blocks.STONE_BRICKS.defaultBlockState(), 3);
        h.getLevel().setBlock(start.above(), Blocks.STONE_BRICKS.defaultBlockState(), 3);
        Division.openCorridor(p, start);
        check(h.getLevel().getBlockState(start).isAir() && h.getLevel().getBlockState(start.above()).isAir(), "Passage did not open");
        check(h.getLevel().getBlockState(floor).is(Blocks.STONE_BRICKS), "Passage removed its floor");
        p.setShiftKeyDown(true); Division.secondary(p); p.setShiftKeyDown(false);
        h.runAfterDelay(315, () -> {
            // Not "is air": water from a neighbouring test area may flow into the open passage.
            check(!h.getLevel().getBlockState(start).is(Blocks.STONE_BRICKS), "Held passage closed after the ordinary timeout");
            Division.secondary(p);
        });
        h.runAfterDelay(365, () -> {
            check(h.getLevel().getBlockState(start).is(Blocks.STONE_BRICKS), "R did not reunite the passage"); h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=160)
    public static void returningSectionWaitsForAnOccupantToLeave(GameTestHelper h) {
        FakePlayer p = caster(h, "division-occupied");
        BlockPos home = h.absolutePos(new BlockPos(4, 2, 4));
        h.getLevel().setBlock(home, Blocks.STONE_BRICKS.defaultBlockState(), 3);
        Division.divideSection(p, home, home, 5);
        Zombie z = target(h);
        h.runAfterDelay(55, () -> {
            check(h.getLevel().getBlockState(home).isAir(), "Section suffocated an occupant");
            z.discard();
        });
        h.runAfterDelay(115, () -> {
            check(h.getLevel().getBlockState(home).is(Blocks.STONE_BRICKS), "Section failed to return after the occupant left");
            h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=140)
    public static void fragmentsCannotBeMultipliedAgainOrCollectedAndExpire(GameTestHelper h) {
        Arrow original = arrow(h); AABB area = original.getBoundingBox().inflate(4);
        Division.fragment(h.getLevel(), original);
        var arrows = h.getLevel().getEntitiesOfClass(Arrow.class, area);
        check(arrows.size() == 7, "Expected the original and six fragments");
        for (Arrow a : arrows) {
            if (a != original) check(a.pickup == AbstractArrow.Pickup.DISALLOWED, "Fragment can be collected");
            Division.fragment(h.getLevel(), a);
            a.setDeltaMovement(Vec3.ZERO);
        }
        check(h.getLevel().getEntitiesOfClass(Arrow.class, area).size() == 7, "Recursive fragmentation duplicated arrows");
        h.runAfterDelay(105, () -> {
            for (Arrow a : arrows) if (a != original) check(a.isRemoved(), "Temporary fragment survived its expiry");
            original.discard(); h.succeed();
        });
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void defensePushesAllFragmentsAwayFromTheCaster(GameTestHelper h) {
        FakePlayer p = caster(h, "division-defense"); Arrow a = arrow(h);
        Division.redirect(p, a, false);
        var arrows = h.getLevel().getEntitiesOfClass(Arrow.class, a.getBoundingBox().inflate(3));
        for (Arrow piece : arrows) {
            check(piece.getDeltaMovement().dot(piece.position().subtract(p.getEyePosition())) > 0, "Defensive fragment flew towards its caster");
            piece.discard();
        }
        h.succeed();
    }

    @GameTest(template="limbo_test_empty", batch="division_utility", timeoutTicks=100)
    public static void offensiveFragmentsConcentrateTowardsTheAimAndOtherPayloadsAreNotCloned(GameTestHelper h) {
        FakePlayer p = caster(h, "division-offense"); Arrow a = arrow(h);
        Division.redirect(p, a, true);
        var arrows = h.getLevel().getEntitiesOfClass(Arrow.class, a.getBoundingBox().inflate(3));
        Vec3 axis = a.getDeltaMovement().normalize();
        for (Arrow piece : arrows) {
            check(piece.getOwner() == p, "Redirected fragment retained hostile attribution");
            check(piece.getDeltaMovement().normalize().dot(axis) > .99, "Offensive fan was not concentrated"); piece.discard();
        }
        Snowball ball = new Snowball(h.getLevel(), p); ball.setPos(p.position().add(0, 1, 2)); ball.setDeltaMovement(0, 0, -1);
        h.getLevel().addFreshEntity(ball); Division.redirect(p, ball, false);
        check(h.getLevel().getEntitiesOfClass(Snowball.class, ball.getBoundingBox().inflate(3)).size() == 1, "Throwable payload was duplicated");
        ball.discard(); h.succeed();
    }
}
