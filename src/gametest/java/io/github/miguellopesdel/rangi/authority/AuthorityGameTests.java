package io.github.miguellopesdel.rangi.authority;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AuthorityGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer rangi(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, true);
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    private static Zombie zombie(GameTestHelper h, int x, int y, int z) {
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(x, y, z));
        zombie.setPersistenceRequired();
        return zombie;
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void aPrisonerMovesButNeverLeaves(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-prison");
        Zombie z = zombie(h, 4, 2, 4);
        Prisons.imprison(rangi, z);
        var box = Prisons.of(z).box();
        z.setPos(z.getX() + 20, z.getY(), z.getZ()); // shoved far outside
        Vec3 here = z.position();
        z.teleportTo(z.getX() + 60, z.getY(), z.getZ());
        check(z.position().equals(here), "A prisoner teleported out");
        h.runAfterDelay(2, () -> {
            boolean inside = box.contains(z.getBoundingBox().getCenter());
            Prisons.release(z);
            z.discard();
            check(inside, "The prisoner was not held inside its prison");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void weightChangesGravityAndKnockbackButNotHealth(GameTestHelper h) {
        Zombie heavy = zombie(h, 2, 2, 2), light = zombie(h, 6, 2, 6);
        float health = heavy.getHealth();
        Weight.set(heavy, Weight.HEAVY_FACTOR);
        Weight.set(light, Weight.LIGHT_FACTOR);
        double g = heavy.getAttributeValue(ForgeMod.ENTITY_GRAVITY.get());
        check(Math.abs(g - 0.08 * Weight.HEAVY_FACTOR) < 1e-6, "Heavy gravity is " + g);
        check(light.getAttributeValue(ForgeMod.ENTITY_GRAVITY.get()) < 0.01, "Light gravity is not tiny");
        heavy.setDeltaMovement(Vec3.ZERO);
        light.setDeltaMovement(Vec3.ZERO);
        heavy.knockback(0.4, 1, 0);
        light.knockback(0.4, 1, 0);
        check(light.getDeltaMovement().horizontalDistance() > 3.0, "A light body was not launched: " + light.getDeltaMovement());
        check(heavy.getDeltaMovement().horizontalDistance() < 0.05, "A heavy body was pushed around");
        check(heavy.getHealth() == health && heavy.getMaxHealth() == 20.0F, "Weight changed health");
        Weight.set(light, 1.0F);
        check(Math.abs(light.getAttributeValue(ForgeMod.ENTITY_GRAVITY.get()) - 0.08) < 1e-6, "Normal weight did not restore gravity");
        heavy.discard();
        light.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void theImpossiblePathTurnsAndStops(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-path");
        RangiPowers.setMode(rangi, RangiAbility.PATH, 0);
        ImpossiblePath.toggle(rangi);
        check(ImpossiblePath.active(rangi) && ImpossiblePath.feet(rangi) == Direction.DOWN, "The path did not start");
        ImpossiblePath.turn(rangi, Direction.EAST);
        check(ImpossiblePath.feet(rangi) == Direction.EAST, "The surface did not turn");
        // on the east wall: the body lies along x, out of the wall (west of the feet); eyes too
        var box = rangi.getBoundingBox();
        check(Math.abs(box.getXsize() - rangi.getBbHeight()) < 1e-6 && Math.abs(box.getYsize() - rangi.getBbWidth()) < 1e-6,
                "The hitbox did not turn with the wall: " + box);
        check(box.maxX <= rangi.getX() + 1e-6 && box.minX < rangi.getX() - 1.0, "The body does not reach out of the wall: " + box);
        var eyes = rangi.getEyePosition();
        check(Math.abs(eyes.x - (rangi.getX() - rangi.getEyeHeight())) < 1e-6 && Math.abs(eyes.y - rangi.getY()) < 1e-6,
                "The eyes did not turn with the wall: " + eyes);
        ImpossiblePath.toggle(rangi);
        check(!ImpossiblePath.active(rangi), "The path did not stop");
        rangi.setPos(rangi.getX(), rangi.getY(), rangi.getZ());
        check(Math.abs(rangi.getBoundingBox().getYsize() - rangi.getBbHeight()) < 1e-6, "The body stayed turned after the path stopped");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void aPassageCarriesWhatEntersAndKeepsItsMomentum(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos wallA = h.absolutePos(new BlockPos(2, 1, 2)), wallB = h.absolutePos(new BlockPos(7, 1, 7));
        level.setBlock(wallA, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(wallB, Blocks.STONE.defaultBlockState(), 3);
        // mouth A on A's east face, mouth B on B's north face
        Passages.End a = new Passages.End(level.dimension(), Vec3.atCenterOf(wallA).add(0.51, 0.5, 0), Direction.EAST);
        Passages.End b = new Passages.End(level.dimension(), Vec3.atCenterOf(wallB).add(0, 0.5, -0.51), Direction.NORTH);
        var data = Passages.Data.get(level.getServer());
        var passage = new Passages.Passage(UUID.randomUUID(), UUID.randomUUID(), a, b);
        data.passages.add(passage);
        Zombie z = zombie(h, 3, 2, 2);
        z.setNoGravity(true);
        z.setPos(a.centre().x + 0.35, a.centre().y - z.getBbHeight() / 2, a.centre().z);
        z.setDeltaMovement(-0.3, 0, 0); // walking west, into mouth A
        h.runAfterDelay(2, () -> {
            boolean through = z.position().distanceTo(b.centre()) < 2.5;
            boolean momentum = z.getDeltaMovement().z < -0.1; // out of B, heading north (away from its wall)
            data.passages.remove(passage);
            z.discard();
            check(through, "Nothing came out of the other mouth: " + z.position());
            check(momentum, "The momentum did not turn with the passage: " + z.getDeltaMovement());
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void supremacyInStrengthIgnoresArmourAndInDefenceIgnoresAttacks(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "carol-supremacy");
        Supremacy.clear();
        Zombie armoured = zombie(h, 3, 2, 3), control = zombie(h, 6, 2, 6);
        for (Zombie z : new Zombie[]{armoured, control}) {
            z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
            z.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
            z.setHealth(20);
            z.invulnerableTime = 0;
        }
        // Equipment becomes armour points on the mob's next tick.
        h.runAfterDelay(2, () -> {
            Supremacy.bind(rangi.getUUID(), armoured, Supremacy.STRENGTH);
            armoured.invulnerableTime = 0;
            control.invulnerableTime = 0;
            armoured.hurt(rangi.damageSources().playerAttack(rangi), 10.0F);
            control.hurt(rangi.damageSources().playerAttack(rangi), 10.0F);
            float a = armoured.getHealth(), c = control.getHealth();
            Zombie brute = zombie(h, 4, 2, 6);
            Supremacy.bind(rangi.getUUID(), brute, Supremacy.DEFENSE);
            boolean landed = !MinecraftForge.EVENT_BUS.post(new LivingAttackEvent(rangi, rangi.damageSources().mobAttack(brute), 8.0F));
            Supremacy.clear();
            armoured.discard();
            control.discard();
            brute.discard();
            check(c > 11.0F, "The control zombie's armour did nothing (test is wrong): " + c);
            // 10 + 2 x the zombie's attack (3), armour ignored
            check(Math.abs(a - (20.0F - 10.0F - 2 * 3.0F)) < 0.01F, "Strength did not ignore the armour or add the target's strength: " + a);
            check(!landed, "Defence let the target's attack through");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 100)
    public static void aSentenceKillsAtZeroUnlessTheUserStrikes(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "dave-sentence");
        Zombie doomed = zombie(h, 3, 2, 3), spared = zombie(h, 6, 2, 6);
        doomed.setInvulnerable(true); // not even invulnerability saves it
        Sentences.sentence(rangi.getUUID(), doomed, 20);
        Sentences.sentence(rangi.getUUID(), spared, 20);
        MinecraftForge.EVENT_BUS.post(new LivingAttackEvent(spared, rangi.damageSources().playerAttack(rangi), 1.0F));
        check(Sentences.of(spared) == null, "Striking the condemned did not break the sentence");
        h.runAfterDelay(30, () -> {
            boolean dead = !doomed.isAlive();
            boolean alive = spared.isAlive();
            spared.discard();
            doomed.discard();
            check(dead, "The sentence ran out and the target lived");
            check(alive, "A broken sentence still killed");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void anExcludedEntityTakesNoDamageAndPassesThroughBlocks(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "erin-exclusion");
        Zombie z = zombie(h, 4, 2, 4);
        Exclusion.exclude(rangi.getUUID(), z, 200);
        float health = z.getHealth();
        z.hurt(rangi.damageSources().playerAttack(rangi), 10.0F);
        check(z.getHealth() == health, "An excluded entity took damage");
        h.runAfterDelay(2, () -> {
            boolean ghost = z.noPhysics && z.isNoGravity();
            Exclusion.restore(z);
            boolean back = !z.noPhysics && !Exclusion.excluded(z);
            z.discard();
            check(ghost, "An excluded entity still collides");
            check(back, "Restoring did not bring it back");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 100)
    public static void aBlackHolePullsInAndKillsAtTheHorizon(GameTestHelper h) {
        var level = h.getLevel();
        Zombie far = zombie(h, 2, 2, 2), near = zombie(h, 6, 2, 6);
        far.setNoGravity(true);
        near.setNoGravity(true);
        near.setInvulnerable(true);
        Vec3 at = near.getBoundingBox().getCenter().add(1.0, 0, 0);
        double before = far.position().distanceTo(at);
        BlackHoles.spawn(UUID.randomUUID(), level, at);
        h.runAfterDelay(30, () -> {
            boolean pulled = !far.isAlive() || far.position().distanceTo(at) < before - 0.5;
            boolean killed = !near.isAlive();
            BlackHoles.clear(level);
            far.discard();
            near.discard();
            check(pulled, "The black hole did not pull");
            check(killed, "Crossing the horizon did not kill");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void superiorStrengthLandsThroughTotalResistance(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "frank-strength");
        Supremacy.clear();
        Zombie tank = zombie(h, 3, 2, 3), control = zombie(h, 6, 2, 6);
        for (Zombie z : new Zombie[]{tank, control}) {
            z.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4));
            z.moveTo(rangi.getX() + 1.5, rangi.getY(), rangi.getZ());
        }
        Supremacy.bind(rangi.getUUID(), tank, Supremacy.STRENGTH);
        rangi.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).setBaseValue(6.0);
        rangi.resetAttackStrengthTicker();
        rangi.attack(control);
        rangi.resetAttackStrengthTicker();
        rangi.attack(tank);
        float t = tank.getHealth(), c = control.getHealth();
        Supremacy.clear();
        tank.discard();
        control.discard();
        check(c == 20.0F, "Resistance V should stop a normal punch (test is wrong): " + c);
        check(t < 20.0F, "Superior strength did not get through: " + t);
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void anExclusionSurvivesAReload(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "gina-exclusion");
        Zombie z = zombie(h, 4, 2, 4);
        Exclusion.exclude(rangi.getUUID(), z, 400);
        var saved = z.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        Exclusion.restore(z);
        z.discard();
        saved.putString("id", "minecraft:zombie");
        saved.putUUID("UUID", java.util.UUID.randomUUID());
        // what the save file had before restore: put the exclusion back in the saved data
        var forge = saved.getCompound("ForgeData");
        var t = new net.minecraft.nbt.CompoundTag();
        t.putUUID("owner", rangi.getUUID());
        t.putLong("left", 400);
        forge.put("rangi:excluded", t);
        saved.put("ForgeData", forge);
        var reloaded = net.minecraft.world.entity.EntityType.loadEntityRecursive(saved, h.getLevel(), e -> e);
        check(reloaded != null && h.getLevel().addFreshEntity(reloaded), "The zombie did not reload");
        boolean back = Exclusion.excluded(reloaded) && reloaded.isNoGravity();
        Exclusion.restore(reloaded);
        boolean clean = !reloaded.isNoGravity();
        reloaded.discard();
        check(back, "The exclusion did not resume after the reload");
        check(clean, "Restoring after a reload left the entity floating");
        h.succeed();
    }

    /** Against something far stronger, the user's blow still carries more than its own hardest blow. */
    @GameTest(template = "limbo_test_empty", batch = "authority", timeoutTicks = 60)
    public static void superiorStrengthOutweighsTheTargetsOwn(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "hana-strength");
        Supremacy.clear();
        Zombie titan = zombie(h, 3, 2, 3), victim = zombie(h, 6, 2, 6);
        titan.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1_000_000.0);
        titan.setHealth(1_000_000.0F);
        titan.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).setBaseValue(1000.0);
        victim.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100_000.0);
        victim.setHealth(100_000.0F);
        Supremacy.bind(rangi.getUUID(), titan, Supremacy.STRENGTH);
        // the titan shows a blow harder than its attribute
        victim.hurt(titan.damageSources().mobAttack(titan), 50_000.0F);
        titan.invulnerableTime = 0;
        titan.hurt(rangi.damageSources().playerAttack(rangi), 5.0F);
        float dealt = 1_000_000.0F - titan.getHealth();
        Supremacy.clear();
        titan.discard();
        victim.discard();
        check(Math.abs(dealt - (5.0F + 2 * 50_000.0F)) < 1.0F, "Expected 5 + 2 x 50000, dealt " + dealt);
        h.succeed();
    }
}
