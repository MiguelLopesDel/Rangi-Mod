package io.github.miguellopesdel.rangi.law;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.LawRule;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class LawGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    /** A Rangi standing in the test cell, with a domain of the given rule open around them. */
    private static FakePlayer domain(GameTestHelper h, String name, LawRule rule) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, true);
        BlockPos at = h.absolutePos(new BlockPos(2, 1, 2));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        Laws.forget(p);
        RangiPowers.setLawRule(p, rule);
        Laws.toggle(p);
        check(Laws.at(h.getLevel(), p.position(), rule) != null, "The domain did not open");
        return p;
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void projectilesTurnBackToWhoeverFiredThem(GameTestHelper h) {
        FakePlayer rangi = domain(h, "alice-law", LawRule.REFLECT);
        Zombie archer = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 1, 1));
        Arrow arrow = new Arrow(h.getLevel(), archer);
        arrow.setPos(archer.getX() + 3, archer.getEyeY(), archer.getZ());
        arrow.setDeltaMovement(1.5, 0, 0); // flying away from the archer
        h.getLevel().addFreshEntity(arrow);
        h.runAfterDelay(2, () -> {
            Vec3 toArcher = archer.getEyePosition().subtract(arrow.position()).normalize();
            boolean back = arrow.isRemoved() || arrow.getDeltaMovement().normalize().dot(toArcher) > 0.8;
            Laws.forget(rangi);
            arrow.discard();
            archer.discard();
            check(back, "The arrow did not turn back to its archer");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void flyingCreaturesCannotHoldThemselvesUp(GameTestHelper h) {
        FakePlayer rangi = domain(h, "bob-law", LawRule.NO_FLIGHT);
        Bee bee = h.spawnWithNoFreeWill(EntityType.BEE, new BlockPos(3, 5, 3));
        bee.setNoGravity(true);
        double y = bee.getY();
        h.runAfterDelay(4, () -> {
            boolean fell = !bee.isNoGravity() && bee.getY() < y;
            Laws.forget(rangi);
            bee.discard();
            check(fell, "A flying creature stayed up in a no-flight domain");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void damageHealsTheOwnerEvenThroughDirectHealthWrites(GameTestHelper h) {
        FakePlayer rangi = domain(h, "carol-law", LawRule.DAMAGE_HEALS);
        // Set up the test state outside the rule (a plain setHealth down would itself heal).
        io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> rangi.setHealth(10.0F));
        // FakePlayer is immune before the attack event, so fire the event a hit would fire.
        boolean landed = !net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new net.minecraftforge.event.entity.living.LivingAttackEvent(rangi, rangi.damageSources().generic(), 4.0F));
        check(!landed && rangi.getHealth() == 14.0F, "A hit did not heal the owner: " + rangi.getHealth());
        rangi.setHealth(5.0F); // what a mod that bypasses the attack event does
        check(rangi.getHealth() > 14.0F, "A direct health write was not turned into healing: " + rangi.getHealth());
        Laws.forget(rangi);
        rangi.setHealth(rangi.getMaxHealth());
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void nothingTeleportsButShortHopsStillWork(GameTestHelper h) {
        FakePlayer rangi = domain(h, "dave-law", LawRule.NO_TELEPORT);
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 1, 1));
        Vec3 before = z.position();
        z.teleportTo(z.getX() + 60, z.getY(), z.getZ());
        check(z.position().equals(before), "A creature teleported out of a no-teleport domain");
        check(!z.randomTeleport(z.getX() + 30, z.getY(), z.getZ(), false) || z.position().equals(before), "randomTeleport went through");
        z.teleportTo(z.getX() + 1, z.getY(), z.getZ());
        check(z.getX() > before.x + 0.5, "A one-block hop (dismounting) was blocked");
        Laws.forget(rangi);
        z.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void noFallDamageSolidWaterAndNoExplosions(GameTestHelper h) {
        FakePlayer rangi = domain(h, "erin-law", LawRule.NO_FALL);
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 1, 1));
        float health = z.getHealth();
        z.causeFallDamage(40, 1.0F, z.damageSources().fall());
        check(z.getHealth() == health, "A creature took fall damage in a no-fall domain");
        Laws.forget(rangi);

        rangi = domain(h, "erin-law", LawRule.SOLID_WATER);
        check(z.canStandOnFluid(Fluids.WATER.defaultFluidState()), "Water was not solid inside the domain");
        Laws.forget(rangi);
        check(!z.canStandOnFluid(Fluids.WATER.defaultFluidState()), "Water stayed solid after the domain closed");

        rangi = domain(h, "erin-law", LawRule.NO_EXPLOSIONS);
        BlockPos stone = h.absolutePos(new BlockPos(4, 1, 4));
        h.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        h.getLevel().explode(null, stone.getX() + 0.5, stone.getY() + 1, stone.getZ() + 0.5, 4, Level.ExplosionInteraction.TNT);
        check(h.getLevel().getBlockState(stone).is(Blocks.STONE), "Something exploded in a no-explosion domain");
        Laws.forget(rangi);
        z.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "laws", timeoutTicks = 60)
    public static void aDomainIsSavedAndComesBackAfterAReload(GameTestHelper h) {
        FakePlayer rangi = domain(h, "frank-law", LawRule.NO_FALL);
        Laws.clear();                       // the server goes down...
        check(Laws.at(h.getLevel(), rangi.position(), LawRule.NO_FALL) == null, "clear() did not clear (test is wrong)");
        Laws.load(h.getLevel().getServer()); // ...and comes back up
        boolean back = Laws.at(h.getLevel(), rangi.position(), LawRule.NO_FALL) != null;
        Laws.forget(rangi);
        check(back, "The domain did not come back after a reload");
        h.succeed();
    }
}
