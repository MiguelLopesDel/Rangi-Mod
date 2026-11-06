package io.github.miguellopesdel.rangi.petrify;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class PetrifyGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    /** Hit a body point the way the ray does (world point -> body frame). */
    private static void touch(net.minecraft.world.entity.LivingEntity e, Vec3 local) {
        Petrification p = Petrify.of(e);
        if (p == null) p = new Petrification();
        p.touch(e, local, 0);
        e.getPersistentData().put(Petrification.TAG, p.save());
        Petrify.loaded(e);
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void aTouchOnTheArmDisablesItAndStoneSpreadsToAStatue(GameTestHelper h) {
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
        Petrify.clear(zombie);
        touch(zombie, Petrification.limbCentre(zombie, Petrification.Limb.RIGHT_ARM));
        check(Petrify.armBlocked(zombie, true), "A touch on the sword arm did not disable it");
        check(!Petrify.armBlocked(zombie, false), "The other arm was disabled too");
        check(Petrify.of(zombie).legs(zombie) == 0, "The legs were petrified by an arm touch");
        int ticks = 0;
        while (!Petrify.isFull(zombie) && ticks < 2000) {
            Petrify.tick(h.getLevel().getServer());
            ticks++;
        }
        check(Petrify.isFull(zombie), "Stone never covered the whole body");
        check(ticks > 20, "Petrification was instant (" + ticks + " ticks)");
        check(zombie.getAttributeValue(Attributes.MOVEMENT_SPEED) < 1e-6, "A statue can still move");
        float health = zombie.getHealth();
        zombie.hurt(zombie.damageSources().generic(), 4);
        float hurt = zombie.getHealth();
        zombie.heal(4);
        check(zombie.getHealth() == hurt && hurt < health, "A statue healed");
        // Restoring gives everything back.
        Petrification p = Petrify.of(zombie);
        p.recede(100);
        Petrify.clear(zombie);
        check(!Petrify.isFull(zombie) && Petrify.of(zombie) == null, "Restore left stone behind");
        check(zombie.getAttributeValue(Attributes.MOVEMENT_SPEED) > 0, "Restored body still cannot move");
        zombie.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void biggerAndTougherBodiesTakeLonger(GameTestHelper h) {
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 1, 2));
        IronGolem golem = h.spawnWithNoFreeWill(EntityType.IRON_GOLEM, new BlockPos(5, 1, 5));
        float zombieTime = Petrification.cap(zombie) / Petrification.rate(zombie);
        float golemTime = Petrification.cap(golem) / Petrification.rate(golem);
        check(golemTime > zombieTime * 2, "An iron golem petrifies about as fast as a zombie");
        zombie.discard();
        golem.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void aStatuesInventoryCanBeStolenWithoutLosingItems(GameTestHelper h) {
        var level = h.getLevel();
        FakePlayer victim = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("alice-stone".getBytes()), "alice"));
        FakePlayer thief = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("bob-thief".getBytes()), "bob"));
        victim.getInventory().clearContent();
        thief.getInventory().clearContent();
        victim.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 5));
        victim.getInventory().setItem(39, new ItemStack(Items.DIAMOND_HELMET));
        StatueInventory statue = new StatueInventory(victim, thief);
        check(statue.getItem(3).is(Items.DIAMOND) && statue.getItem(39).is(Items.DIAMOND_HELMET), "Statue slots do not map the inventory");
        ItemStack taken = statue.removeItemNoUpdate(3);
        check(taken.getCount() == 5 && victim.getInventory().getItem(3).isEmpty(), "Taking from the statue did not move the item");
        statue.setItem(42, new ItemStack(Items.EMERALD, 2));
        statue.stopOpen(thief);
        check(thief.getInventory().countItem(Items.EMERALD) == 2, "An item left in the scratch row was lost");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void aStoneHeadStopsAMultipartBossOutright(GameTestHelper h) {
        var level = h.getLevel();
        var dragon = EntityType.ENDER_DRAGON.create(level);
        check(dragon != null, "No dragon");
        BlockPos at = h.absolutePos(new BlockPos(4, 20, 4));
        dragon.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        level.addFreshEntity(dragon);
        dragon.aiStep(); // lays the parts out around the body
        var head = Petrification.head(dragon);
        check(head != null && head.getBoundingBox().getCenter().distanceTo(dragon.position()) > 1, "The head part was not found");
        Petrify.clear(dragon);
        check(!Petrify.isHelpless(dragon), "A fresh dragon is helpless");
        touch(dragon, Petrification.toLocal(dragon, head.getBoundingBox().getCenter()));
        check(Petrify.isHelpless(dragon), "A stone head did not stop the dragon");
        check(!Petrify.isFull(dragon), "One touch petrified the whole dragon");
        // Helpless means its own tick no longer runs at all (its attacks live there).
        Vec3 before = dragon.position();
        dragon.setDeltaMovement(0, -5, 0);
        level.guardEntityTick(e -> e.tick(), dragon);
        check(dragon.position().equals(before), "A helpless dragon still ticked");
        float minutes = Petrification.cap(dragon) / Petrification.rate(dragon) / 1200F;
        check(minutes > 0.5F && minutes < 8F, "A whole dragon takes " + minutes + " min from one seed");
        dragon.discard();
        h.succeed();
    }

    private static FakePlayer stoneUser(GameTestHelper h, String name, io.github.miguellopesdel.rangi.ability.PetrifyMode mode) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, true);
        io.github.miguellopesdel.rangi.ability.RangiPowers.select(p, io.github.miguellopesdel.rangi.ability.RangiAbility.PETRIFY);
        io.github.miguellopesdel.rangi.ability.RangiPowers.setPetrifyMode(p, mode);
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 4));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, -90.0F, 0.0F); // facing +x
        return p;
    }

    /** The gaze turns what is in the cone of sight to stone, and not what is behind. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void theGazePetrifiesWhatItSees(GameTestHelper h) {
        FakePlayer p = stoneUser(h, "alice-gaze", io.github.miguellopesdel.rangi.ability.PetrifyMode.GAZE);
        Zombie seen = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(5, 2, 4));
        Zombie behind = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        Petrify.clear(seen);
        Petrify.clear(behind);
        seen.moveTo(p.getX() + 5, p.getY(), p.getZ());
        behind.moveTo(p.getX() - 4, p.getY(), p.getZ());
        for (int i = 0; i < 40; i++) {
            p.tickCount = i * 2; // the gaze acts every other tick
            Petrify.gaze(p, h.getLevel());
        }
        boolean stone = Petrify.of(seen) != null && !Petrify.of(seen).isEmpty();
        boolean spared = Petrify.of(behind) == null || Petrify.of(behind).isEmpty();
        Petrify.clear(seen);
        seen.discard();
        behind.discard();
        check(stone, "What the gaze rested on did not turn to stone");
        check(spared, "What was behind turned to stone too");
        h.succeed();
    }

    /** A statue: wholly stone at once, kept, and not to be harmed; restoring gives it back. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 60)
    public static void aStatueIsWhollyStoneAndUnharmed(GameTestHelper h) {
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        Petrify.clear(zombie);
        Petrify.statue(zombie);
        boolean full = Petrify.isFull(zombie) && Petrify.isHelpless(zombie) && Petrify.isStatue(zombie);
        boolean kept = zombie.isPersistenceRequired();
        float before = zombie.getHealth();
        zombie.hurt(zombie.damageSources().generic(), 10.0F);
        boolean unharmed = zombie.getHealth() == before;
        Petrify.clear(zombie);
        boolean flesh = !Petrify.isStatue(zombie) && !Petrify.isFull(zombie);
        zombie.discard();
        check(full, "The statue was not wholly stone at once");
        check(kept, "The statue could despawn");
        check(unharmed, "The statue was harmed");
        check(flesh, "Restoring did not undo the statue");
        h.succeed();
    }

    /** Touch: a blow turns to stone where it lands. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 60)
    public static void aTouchingBlowTurnsToStone(GameTestHelper h) {
        FakePlayer p = stoneUser(h, "bob-touch", io.github.miguellopesdel.rangi.ability.PetrifyMode.TOUCH);
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 4));
        Petrify.clear(zombie);
        zombie.moveTo(p.getX() + 1.5, p.getY(), p.getZ());
        boolean armed = Petrify.touching(p);
        zombie.hurt(p.damageSources().playerAttack(p), 1.0F);
        boolean stone = Petrify.of(zombie) != null && !Petrify.of(zombie).isEmpty();
        Petrify.clear(zombie);
        zombie.discard();
        check(armed, "The touch variant was not ready");
        check(stone, "The blow did not turn to stone where it landed");
        h.succeed();
    }

    /** Stone skin: hard to hurt, not to be shoved, slow; and off again. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 60)
    public static void stoneSkinIsHardHeavyAndSlow(GameTestHelper h) {
        FakePlayer p = stoneUser(h, "carol-skin", io.github.miguellopesdel.rangi.ability.PetrifyMode.SKIN);
        p.removeAllEffects();
        Petrify.setSkin(p, false);
        Petrify.toggleSkin(p);
        boolean on = Petrify.skin(p) && p.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE)
                && p.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN)
                && p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1.0;
        Petrify.toggleSkin(p);
        boolean off = !Petrify.skin(p) && p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1.0;
        p.removeAllEffects();
        check(on, "Stone skin did not make the body hard, heavy and slow");
        check(off, "Stone skin did not come off");
        h.succeed();
    }
}
