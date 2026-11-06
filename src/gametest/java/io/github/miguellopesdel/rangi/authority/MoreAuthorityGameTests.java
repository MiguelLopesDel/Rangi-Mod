package io.github.miguellopesdel.rangi.authority;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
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

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class MoreAuthorityGameTests {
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

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 100)
    public static void aDividedBodyIsFrozenAndComesBackTogether(GameTestHelper h) {
        Zombie z = zombie(h, 4, 2, 4);
        z.setNoGravity(true);
        Division.split(z, 10);
        check(Division.divided(z), "The body did not come apart");
        Vec3 before = z.position();
        z.setDeltaMovement(0.5, 0, 0);
        h.runAfterDelay(3, () -> {
            boolean still = z.position().distanceTo(before) < 1e-6;
            h.runAfterDelay(12, () -> {
                boolean whole = !Division.divided(z);
                z.discard();
                check(still, "A divided body still moved");
                check(whole, "The pieces never came back together");
                h.succeed();
            });
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 140)
    public static void armourOrbitContinuouslySynchronizesItsChangingVelocity(GameTestHelper h) {
        Zombie z = zombie(h, 4, 2, 4);
        z.setNoAi(true);
        z.setNoGravity(true);
        z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        Division.strip(h.getLevel(), z, 110);
        var items = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                z.getBoundingBox().inflate(3), item -> item.getItem().is(Items.IRON_CHESTPLATE));
        check(items.size() == 1, "Expected one floating armour piece");
        var item = items.get(0);
        int[] updates = {0};
        var tracker = new net.minecraft.server.level.ServerEntity(h.getLevel(), item, 20, false, packet -> {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket) updates[0]++;
        });
        // Observe the actual vanilla tracker over more than one complete revolution.
        for (int tick = 1; tick <= 90; tick++) {
            h.runAfterDelay(tick, tracker::sendChanges);
        }
        h.runAfterDelay(92, () -> {
            check(updates[0] >= 75, "Orbit steering reached clients too rarely: " + updates[0]);
            check(!item.isRemoved(), "Orbit piece disappeared before reunion");
        });
        h.runAfterDelay(115, () -> {
            check(z.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "Armour did not return");
            check(item.isRemoved(), "Orbit left a duplicate armour item");
            z.discard();
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 100)
    public static void armourOrbitsAndGoesBackOn(GameTestHelper h) {
        Zombie z = zombie(h, 4, 2, 4);
        z.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        Division.strip(h.getLevel(), z, 10);
        check(z.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "The armour stayed on");
        h.runAfterDelay(14, () -> {
            boolean back = z.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE);
            // only this test's own space: tests run side by side, and a neighbour's items are not this one's
            long loose = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new AABB(h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO), h.absoluteVec(new net.minecraft.world.phys.Vec3(8, 8, 8)))).size();
            z.discard();
            check(back, "The armour did not go back on");
            check(loose == 0, "Armour pieces were left lying around");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 100)
    public static void aProjectileBreaksIntoFragmentsThatCannotBePickedUp(GameTestHelper h) {
        var level = h.getLevel();
        Arrow arrow = new Arrow(level, 0, 0, 0);
        BlockPos at = h.absolutePos(new BlockPos(3, 5, 3));
        arrow.setPos(at.getX(), at.getY(), at.getZ());
        arrow.setDeltaMovement(1, 0, 0);
        arrow.setNoGravity(true);
        level.addFreshEntity(arrow);
        Division.fragment(level, arrow);
        var arrows = level.getEntitiesOfClass(Arrow.class, new AABB(at).inflate(3));
        long copies = arrows.stream().filter(a -> a != arrow && a.pickup == AbstractArrow.Pickup.DISALLOWED).count();
        arrows.forEach(a -> a.discard());
        check(copies == 6, "Expected 6 fragments that cannot be picked up, got " + copies);
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 200)
    public static void aConstructionFloatsApartAndRebuildsItself(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-division");
        var level = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(4, 1, 4));
        for (int i = 0; i < 3; i++) level.setBlock(a.above(i), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        Division.divideStructure(rangi, a, 10);
        check(level.getBlockState(a.above(1)).isAir(), "The construction did not come apart");
        h.runAfterDelay(70, () -> {
            boolean rebuilt = level.getBlockState(a).is(Blocks.OAK_PLANKS) && level.getBlockState(a.above(1)).is(Blocks.OAK_PLANKS)
                    && level.getBlockState(a.above(2)).is(Blocks.OAK_PLANKS);
            for (int i = 0; i < 3; i++) level.setBlock(a.above(i), Blocks.AIR.defaultBlockState(), 3);
            check(rebuilt, "The construction did not rebuild itself");
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 60)
    public static void theInferiorCannotHarmTheSuperior(GameTestHelper h) {
        Hierarchy.clearAll();
        Zombie warden = zombie(h, 2, 2, 2), lord = zombie(h, 6, 2, 6);
        Hierarchy.rank(UUID.randomUUID(), warden, lord);
        boolean up = !MinecraftForge.EVENT_BUS.post(new LivingAttackEvent(lord, lord.damageSources().mobAttack(warden), 10));
        boolean down = !MinecraftForge.EVENT_BUS.post(new LivingAttackEvent(warden, warden.damageSources().mobAttack(lord), 10));
        Hierarchy.clearAll();
        warden.discard();
        lord.discard();
        check(!up, "The inferior harmed the superior");
        check(down, "The superior could not strike the inferior");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 60)
    public static void spaceContractsAcrossTheWholeWayInAFewTicks(GameTestHelper h) {
        Zombie z = zombie(h, 2, 2, 2);
        z.setNoGravity(true);
        Vec3 to = z.position().add(12, 0, 0); // stays inside the loaded test area
        Approach.contract(z, to, null);
        h.runAfterDelay(8, () -> {
            boolean there = z.position().distanceTo(to) < 0.1;
            z.discard();
            check(there, "The contraction did not arrive: " + z.position());
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 200)
    public static void aSaplingBecomesAGiantAndRootsCageAnEnemy(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos ground = h.absolutePos(new BlockPos(4, 0, 4));
        level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        level.setBlock(ground.above(), Blocks.OAK_SAPLING.defaultBlockState(), 3);
        check(Germination.giant(level, ground.above(), level.getBlockState(ground.above())), "The sapling did not take");
        Zombie z = zombie(h, 1, 1, 7);
        level.setBlock(z.blockPosition().below(), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
        check(Germination.entangle(level, z), "No roots on living ground");
        h.runAfterDelay(40, () -> {
            int logs = 0;
            for (BlockPos p : BlockPos.betweenClosed(ground.offset(-3, 1, -3), ground.offset(3, 30, 3))) {
                if (level.getBlockState(p).is(Blocks.OAK_LOG)) logs++;
            }
            int roots = 0;
            for (BlockPos p : BlockPos.betweenClosed(z.blockPosition().offset(-2, -1, -2), z.blockPosition().offset(2, 3, 2))) {
                if (level.getBlockState(p).is(Blocks.MANGROVE_ROOTS)) roots++;
            }
            z.discard();
            check(logs > 150, "The giant is no giant: " + logs + " logs");
            check(roots > 20, "The roots did not close around: " + roots);
            h.succeed();
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "authority2", timeoutTicks = 60)
    public static void persistenceProlongsButCreatesNothing(GameTestHelper h) {
        Zombie z = zombie(h, 4, 2, 4);
        check(Persistence.persist(h.getLevel(), z, z, z.position(), true).isEmpty(), "Persistence created something out of nothing");
        z.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
        z.setRemainingFireTicks(40);
        var touched = Persistence.persist(h.getLevel(), z, z, z.position(), true);
        check(touched.size() == 2, "Expected slowness and fire, got " + touched);
        check(z.getEffect(MobEffects.MOVEMENT_SLOWDOWN).isInfiniteDuration(), "Slowness is not permanent");
        h.runAfterDelay(50, () -> {
            boolean slow = z.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), burning = z.getRemainingFireTicks() > 0;
            Persistence.persist(h.getLevel(), z, z, z.position(), false);
            boolean ends = !z.getEffect(MobEffects.MOVEMENT_SLOWDOWN).isInfiniteDuration();
            z.discard();
            check(slow && burning, "The effects ended anyway");
            check(ends, "R did not give the effect an end again");
            h.succeed();
        });
    }
}
