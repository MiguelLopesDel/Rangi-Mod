package io.github.miguellopesdel.rangi.launch;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.LaunchMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class LaunchGameTests {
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

    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 900)
    public static void aCarriedCreatureStaysOutOfTimeLongAfterTheOldLimit(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch");
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        LaunchedObjectEntity body = LaunchedObjectEntity.carry(rangi, z);
        check(body != null && z.getVehicle() == body, "The creature was not taken");
        // the old flight limit was 600 ticks; the effect now lasts ten minutes
        h.runAfterDelay(700, () -> {
            boolean still = body.isAlive() && z.getVehicle() == body;
            var saved = body.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            body.release();
            z.discard();
            check(still, "The Launch let go before ten minutes");
            check(saved.getInt("affected") >= 700 && saved.hasUUID("owner"), "The effect is not saved with the body: " + saved);
            h.succeed();
        });
    }

    /** Attack mode: no defence holds (armour, resistance, invulnerability, hurt frames): the blow lands whole, every time. */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 100)
    public static void attackModeIgnoresInvulnerability(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.ATTACK);
        Zombie guarded = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        guarded.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(5000.0);
        guarded.setHealth(5000.0F);
        guarded.setInvulnerable(true);
        guarded.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4));
        guarded.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE));
        guarded.moveTo(rangi.getX() + 1.5, rangi.getY(), rangi.getZ());
        h.runAfterDelay(2, () -> { // the armour counts from the zombie's next tick
            double p = 0.5 * Launch.STRIKE_MASS; // not even charged
            // its physics, plus the perforated body's share of the life
            float expected = OutOfTime.blow(guarded, (float) (2 + p * p / (2 * Launch.STRIKE_MASS)));
            Launch.setCharge(rangi, 0);
            rangi.resetAttackStrengthTicker();
            rangi.attack(guarded);
            float first = 5000.0F - guarded.getHealth();
            // straight away again: still inside its hurt-immunity frames
            Launch.setCharge(rangi, 0);
            rangi.resetAttackStrengthTicker();
            rangi.attack(guarded);
            float second = 5000.0F - guarded.getHealth() - first;
            RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
            guarded.discard();
            check(Math.abs(first - expected) < 0.05F, "Armour, resistance or invulnerability took something off: " + first + " vs " + expected);
            check(Math.abs(second - expected) < 0.05F, "Hurt-immunity frames stopped the second blow: " + second + " vs " + expected);
            check(expected > 0.3F * 5000.0F, "A perforating blow should be a grave wound for any creature: " + expected);
            h.succeed();
        });
    }

    /**
     * The blow is the frozen cloud's kinetic energy, 2 + (F t + 0.5 m)^2 / 2m, growing with the
     * time frozen.
     */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 60)
    public static void attackDamageIsTheFrozenEnergy(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-energy");
        Zombie target = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000.0);
        target.setHealth(1000.0F);
        h.runAfterDelay(1, () -> {
            int[] ticks = {0, 20, 100, 2000};
            float[] physical = new float[ticks.length];
            for (int i = 0; i < ticks.length; i++) {
                Launch.setCharge(rangi, ticks[i]);
                physical[i] = Launch.releaseStrike(rangi, target);
            }
            target.discard();
            for (int i = 0; i < ticks.length; i++) {
                double p = 0.08 * ticks[i] + 0.5 * Launch.STRIKE_MASS;
                double expected = 2 + p * p / (2 * Launch.STRIKE_MASS);
                check(Math.abs(physical[i] - expected) < Math.max(0.01, expected * 1e-5), "Frozen " + ticks[i] + " ticks: " + physical[i] + ", physics says " + expected);
            }
            check(physical[0] < physical[1] && physical[1] < physical[2] && physical[2] < physical[3], "The energy did not grow with the frozen time");
            check(Math.abs(OutOfTime.blow(target, 0.0F) - OutOfTime.PERFORATION * target.getMaxHealth()) < 0.01F,
                    "The perforation should take its share of the creature's life");
            h.succeed();
        });
    }

    /** Frozen air needs no target: the blade flies down the crosshair and cuts whatever it passes, defences or not. */
    @GameTest(template = "limbo_test_empty", batch = "launch_air", timeoutTicks = 120)
    public static void frozenAirCutsWhateverItPasses(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch-air");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.FROZEN_AIR);
        Zombie target = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1.0e7);
        target.setHealth(1.0e7F);
        target.setInvulnerable(true); // out of time: no defence stops it
        target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4));
        target.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE));
        target.moveTo(rangi.getX() + 3.5, rangi.getY(), rangi.getZ());
        rangi.setYRot(-90.0F); // facing +x
        rangi.setXRot(0.0F);
        h.runAfterDelay(2, () -> {
            float before = target.getHealth();
            AirCuts.fire(rangi, 40, 0); // 2 s of air built up in the mode, released at once
            h.runAfterDelay(6, () -> {
                AirCuts.endCutsOf(rangi); // it would fly on for ten minutes, into the other tests
                float dealt = before - target.getHealth();
                double expected = OutOfTime.blow(target, (float) (2 + AirCuts.energy(40, 0)));
                RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
                target.discard();
                check(Math.abs(dealt - expected) < Math.max(0.5, expected * 1e-4), "The cut dealt " + dealt + ", it should be " + expected);
                h.succeed();
            });
        });
    }

    /** The air builds up in the mode on its own; holding V adds more air and more push, with no limit. */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 40)
    public static void moreAirMakesABiggerCut(GameTestHelper h) {
        int[] t = {0, 20, 100, 400, 100000};
        for (int i = 1; i < t.length; i++) {
            int a = t[i - 1], b = t[i];
            // waiting in the mode
            check(AirCuts.mass(b, 0) > AirCuts.mass(a, 0) && AirCuts.width(b, 0) > AirCuts.width(a, 0)
                    && AirCuts.thickness(b, 0) > AirCuts.thickness(a, 0) && AirCuts.energy(b, 0) > AirCuts.energy(a, 0),
                    "Built-up air did not grow from " + a + " to " + b + " ticks");
            // holding V on top of what was built up
            check(AirCuts.mass(100, b) > AirCuts.mass(100, a) && AirCuts.width(100, b) > AirCuts.width(100, a)
                    && AirCuts.energy(100, b) > AirCuts.energy(100, a), "Holding V longer did not pull in more and push harder");
        }
        check(AirCuts.energy(100, 20) > AirCuts.energy(120, 0), "Holding V should work harder than waiting");
        check(AirCuts.thickness(100000, 0) > AirCuts.thickness(400, 0) && AirCuts.width(100000, 0) > AirCuts.width(400, 0),
                "The cut should keep growing (no limit)");
        h.succeed();
    }

    /** V releases what was built up in the mode, at once. */
    @GameTest(template = "limbo_test_empty", batch = "launch_tap", timeoutTicks = 120)
    public static void theAirBuildsUpInTheModeAndVReleasesIt(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-tap");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.FROZEN_AIR);
        rangi.setYRot(90.0F); // away from the other tests
        h.runAfterDelay(1, () -> {
            for (int i = 0; i < 30; i++) {
                AirCuts.tickGatherer(rangi);
            }
            int built = AirCuts.charge(rangi);
            int before = AirCuts.inFlight();
            AirCuts.begin(rangi); // a tap: pressed and let go at once
            AirCuts.release(rangi);
            boolean flying = AirCuts.inFlight() == before + 1;
            int after = AirCuts.charge(rangi);
            RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
            check(built >= 30, "The air did not build up in the mode: " + built);
            check(flying, "V did not release a cut");
            check(after == 0, "Releasing should spend what was built up: " + after);
            AirCuts.endCutsOf(rangi);
            h.succeed();
        });
    }

    /** Nothing slows the blade: it perforates all the matter along its flight, hard or soft, as wide as its air. */
    // its own batch: a blade flies on for ten minutes and would carve into the tests beside it
    @GameTest(template = "limbo_test_empty", batch = "launch_cut", timeoutTicks = 100)
    public static void frozenAirPerforatesWithoutFriction(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-cut");
        rangi.setYRot(-90.0F);
        rangi.setXRot(0.0F);
        var level = h.getLevel();
        BlockPos eye = BlockPos.containing(rangi.getEyePosition().add(0, -0.3, 0));
        int charge = 20;
        int half = (int) Math.floor(AirCuts.width(charge, 0) / 2) - 1; // surely inside the edge
        int outside = (int) Math.ceil(AirCuts.width(charge, 0) / 2) + 2; // surely beyond it
        // a long slab, soft and hard in turns, wider than the blade
        for (int x = 2; x <= 30; x++) {
            for (int z = -outside; z <= outside; z++) {
                var block = x % 3 == 0 ? net.minecraft.world.level.block.Blocks.OBSIDIAN : net.minecraft.world.level.block.Blocks.STONE;
                level.setBlock(eye.offset(x, 0, z), block.defaultBlockState(), 3);
            }
        }
        h.runAfterDelay(1, () -> {
            AirCuts.fire(rangi, charge, 0, 0.0); // a level slash
            h.runAfterDelay(30, () -> {
                AirCuts.endCutsOf(rangi);
                int left = 0;
                boolean edgesKept = true;
                for (int x = 2; x <= 30; x++) {
                    for (int z = -half; z <= half; z++) {
                        if (!level.getBlockState(eye.offset(x, 0, z)).isAir()) {
                            left++;
                        }
                    }
                    edgesKept &= !level.getBlockState(eye.offset(x, 0, outside)).isAir()
                            && !level.getBlockState(eye.offset(x, 0, -outside)).isAir();
                }
                for (int x = 2; x <= 30; x++) {
                    for (int z = -outside; z <= outside; z++) {
                        level.setBlock(eye.offset(x, 0, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                check(left == 0, left + " blocks inside the blade's width were left standing along its flight");
                check(edgesKept, "The cut reached beyond the blade's width");
                h.succeed();
            });
        });
    }

    /**
     * The cut has the blade's shape: a clean slit as wide as its air and as thick as its energy at
     * the middle, thinning to the tips, slanted with the slash; nothing outside it is touched.
     */
    @GameTest(template = "limbo_test_empty", batch = "launch_cut_shape", timeoutTicks = 100)
    public static void theCutHasTheBladesShape(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch-shape");
        rangi.setYRot(-90.0F);
        rangi.setXRot(0.0F);
        var level = h.getLevel();
        int charge = 400; // a big mass of air: a wide, thick blade
        double width = AirCuts.width(charge, 0), thickness = AirCuts.thickness(charge, 0);
        double tilt = Math.toRadians(35); // a rising slash: the slit is slanted
        var hand = AirCuts.hand(rangi);
        var dir = rangi.getLookAngle().normalize();
        var frame = AirCuts.frame(dir, tilt);
        BlockPos base = BlockPos.containing(hand);
        int reach = (int) Math.ceil(width / 2) + 2, high = (int) Math.ceil(thickness) + reach;
        // a solid block of stone ahead, bigger than the blade every way
        for (int x = 4; x <= 7; x++) {
            for (int y = -high; y <= high; y++) {
                for (int z = -reach; z <= reach; z++) {
                    level.setBlock(base.offset(x, y, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                }
            }
        }
        h.runAfterDelay(1, () -> {
            AirCuts.fire(rangi, charge, 0, tilt);
            h.runAfterDelay(10, () -> {
                AirCuts.endCutsOf(rangi);
                int wrong = 0, cut = 0, kept = 0, rows = 0;
                java.util.Set<Integer> heights = new java.util.HashSet<>();
                for (int x = 4; x <= 7; x++) {
                    for (int y = -high; y <= high; y++) {
                        for (int z = -reach; z <= reach; z++) {
                            BlockPos pos = base.offset(x, y, z);
                            if (level.isOutsideBuildHeight(pos) || pos.getY() <= level.getMinBuildHeight()) {
                                continue; // below the world's floor: there was never stone there
                            }
                            var d = net.minecraft.world.phys.Vec3.atCenterOf(pos).subtract(hand);
                            boolean inside = !Double.isNaN(AirCuts.across(d, frame[0], frame[1], width, thickness, 0.0));
                            boolean air = level.getBlockState(pos).isAir();
                            if (inside != air) {
                                wrong++;
                            }
                            if (air) {
                                cut++;
                                if (x == 5 && z == 0) {
                                    heights.add(y);
                                }
                            } else {
                                kept++;
                            }
                            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
                check(wrong == 0, wrong + " blocks differ from the blade's shape (" + cut + " cut, " + kept + " kept)");
                check(heights.size() >= 2, "At its middle a blade this thick should cut more than one block deep across its flat: " + heights);
                check(kept > cut, "The cut should be a slit through the stone, not a crater");
                h.succeed();
            });
        });
    }

    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 100)
    public static void aVolleyTakesOnlyWhatIsTouchedAndHurlsItAll(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-volley");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.VOLLEY);
        BlockPos feet = rangi.blockPosition();
        BlockPos far = feet.offset(7, 0, 0);
        h.getLevel().setBlock(far, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        for (int i = 0; i < 6; i++) {
            h.getLevel().setBlock(feet.offset(2 + (i % 2), i / 2, 2), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        }
        var footing = h.getLevel().getBlockState(feet.below());
        var picked = Launch.volleyBlocks(h.getLevel(), rangi);
        var body = rangi.position().add(0, rangi.getBbHeight() / 2, 0);
        check(!picked.isEmpty() && picked.size() <= Launch.VOLLEY_MAX, "Volley picked " + picked.size() + " blocks");
        for (BlockPos pos : picked) {
            check(net.minecraft.world.phys.Vec3.atCenterOf(pos).distanceTo(body) <= 5.0, "Took a block out of reach: " + pos);
            check(!(Math.abs(pos.getX() - feet.getX()) <= 1 && Math.abs(pos.getZ() - feet.getZ()) <= 1 && pos.getY() < feet.getY()),
                    "Took the ground under the user's feet: " + pos);
        }
        Launch.use(rangi);
        var held = Launch.allHeld(rangi);
        int count = held.size();
        boolean farKept = h.getLevel().getBlockState(far).is(net.minecraft.world.level.block.Blocks.STONE);
        boolean footKept = h.getLevel().getBlockState(feet.below()) == footing;
        Launch.use(rangi); // hurl them
        boolean allFlying = held.stream().allMatch(LaunchedObjectEntity::isFlying) && Launch.allHeld(rangi).isEmpty();
        held.forEach(net.minecraft.world.entity.Entity::discard);
        RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
        check(count > 0 && count <= Launch.VOLLEY_MAX, "Volley holds " + count + " bodies");
        check(farKept, "A block beyond touching reach was taken");
        check(footKept, "The user's footing was taken");
        check(allFlying, "V did not hurl the whole volley");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 40)
    public static void theVariantWheelPicksAnyVariantDirectly(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch-wheel");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
        io.github.miguellopesdel.rangi.ability.AbilityVariants.select(rangi, LaunchMode.FROZEN_AIR.ordinal());
        boolean air = RangiPowers.launchMode(rangi) == LaunchMode.FROZEN_AIR;
        io.github.miguellopesdel.rangi.ability.AbilityVariants.select(rangi, LaunchMode.STRUCTURE.ordinal());
        boolean structure = RangiPowers.launchMode(rangi) == LaunchMode.STRUCTURE;
        RangiPowers.select(rangi, RangiAbility.WEIGHT);
        io.github.miguellopesdel.rangi.ability.AbilityVariants.select(rangi, 2);
        boolean weight = RangiPowers.mode(rangi, RangiAbility.WEIGHT) == 2;
        RangiPowers.setMode(rangi, RangiAbility.WEIGHT, 0);
        RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
        check(air && structure, "Picking a Launch variant did not land on it");
        check(weight, "Picking a Weight variant did not land on it");
        h.succeed();
    }

    /** A fired body passes through whatever it meets: every creature takes the whole blow, and it flies on. */
    @GameTest(template = "limbo_test_empty", batch = "launch_through", timeoutTicks = 100)
    public static void aFiredBodyPassesThroughEverything(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch-through");
        rangi.setYRot(-90.0F); // facing +x
        rangi.setXRot(0.0F);
        var level = h.getLevel();
        BlockPos start = BlockPos.containing(rangi.getEyePosition().add(rangi.getLookAngle().scale(3.0)));
        level.setBlock(start, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        Zombie first = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        Zombie second = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        for (Zombie z : new Zombie[]{first, second}) {
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1.0e6);
            z.setHealth(1.0e6F);
            z.setInvulnerable(true);
            z.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4));
        }
        // held in the air across the body's line (they would drop below it otherwise)
        first.setNoGravity(true);
        second.setNoGravity(true);
        first.moveTo(start.getX() + 3.5, start.getY() - 0.5, start.getZ() + 0.5);
        second.moveTo(start.getX() + 6.5, start.getY() - 0.5, start.getZ() + 0.5);
        // and a wall of obsidian further on: it perforates it, not slowed at all
        BlockPos wall1 = start.offset(8, 0, 0), wall2 = start.offset(9, 0, 0);
        level.setBlock(wall1, net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState(), 3);
        level.setBlock(wall2, net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState(), 3);
        h.runAfterDelay(2, () -> {
            LaunchedObjectEntity body = LaunchedObjectEntity.create(rangi, java.util.List.of(start), net.minecraft.world.phys.Vec3.atCenterOf(start));
            level.removeBlock(start, false);
            level.addFreshEntity(body);
            body.launch(rangi); // uncharged: half a block per tick, so ~10 blocks in 20 ticks
            h.runAfterDelay(20, () -> {
                boolean flying = body.isAlive() && body.isFlying();
                boolean perforated = level.getBlockState(wall1).isAir() && level.getBlockState(wall2).isAir();
                float a = 1.0e6F - first.getHealth(), b = 1.0e6F - second.getHealth();
                body.discard();
                first.discard();
                second.discard();
                check(a > 1.0F && b > 1.0F, "Not every creature in the way took the blow: " + a + ", " + b);
                check(Math.abs(a - b) < 0.01F, "The second creature should take the same blow as the first: " + a + " vs " + b);
                check(flying, "The body stopped instead of passing through");
                check(perforated, "The body did not perforate the obsidian in its way");
                h.succeed();
            });
        });
    }

    /** A launched player is let go after a thousand blocks of flight. */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 60)
    public static void aLaunchedPlayerIsLetGoAfterAThousandBlocks(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-player");
        FakePlayer other = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("carol-launched".getBytes()), "carol-launched"));
        BlockPos at = h.absolutePos(new BlockPos(3, 1, 3));
        other.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        LaunchedObjectEntity body = LaunchedObjectEntity.carry(rangi, other);
        check(body != null && other.getVehicle() == body, "The player was not taken");
        rangi.setXRot(-90.0F); // straight up: nothing in the way
        body.launch(rangi);
        body.setFlown(LaunchedObjectEntity.PLAYER_RANGE - 0.5);
        h.runAfterDelay(3, () -> {
            boolean freed = other.getVehicle() == null && !body.isAlive();
            if (body.isAlive()) {
                body.discard();
            }
            check(freed, "The player was still carried past " + LaunchedObjectEntity.PLAYER_RANGE + " blocks");
            h.succeed();
        });
    }

    /** A fired body (block, structure or volley) is out of time too: it passes every defence. */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 60)
    public static void aFiredBodyIgnoresEveryDefence(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-body");
        Zombie guarded = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        guarded.setInvulnerable(true);
        guarded.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4));
        guarded.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_CHESTPLATE));
        h.runAfterDelay(2, () -> {
            var source = new net.minecraft.world.damagesource.DamageSource(h.getLevel().registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(LaunchedObjectEntity.LAUNCH_DAMAGE), rangi, rangi);
            guarded.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100.0);
            guarded.setHealth(100.0F);
            float expected = OutOfTime.blow(guarded, 6.0F);
            OutOfTime.strike(guarded, source, 6.0F);
            float first = 100.0F - guarded.getHealth();
            OutOfTime.strike(guarded, source, 6.0F); // inside its hurt-immunity frames
            float second = 100.0F - guarded.getHealth() - first;
            guarded.discard();
            check(Math.abs(first - expected) < 0.05F, "A defence took something off a fired body's hit: " + first + " vs " + expected);
            check(Math.abs(second - expected) < 0.05F, "Hurt-immunity frames stopped a fired body's hit: " + second + " vs " + expected);
            h.succeed();
        });
    }

    /**
     * Defences that live in a mod's own code: a boss that takes blows only from behind while
     * it is open, another that hides behind a shield, hit cooldowns and phase caps, its crystals
     * behind shields of their own. None of it holds: the blow lands whole, and a
     * crystal, shield broken, shatters. (Skipped for a mod that is not installed.)
     */
    @GameTest(template = "limbo_test_empty", batch = "launch_bosses", timeoutTicks = 60)
    public static void modBossesAndTheirCrystalsCannotResist(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-launch-bosses");
        var source = strikeFrom(h, rangi);
        java.util.List<String> resisted = new java.util.ArrayList<>();
        int tried = 0;
        for (String id : new String[]{"mowziesmobs:ferrous_wroughtnaut", "draconicevolution:draconic_guardian", "draconicevolution:guardian_crystal"}) {
            net.minecraft.world.entity.Entity e = spawnModded(h, id, tried);
            if (e == null) {
                continue;
            }
            tried++;
            float before = e instanceof net.minecraft.world.entity.LivingEntity l ? l.getHealth() : 0;
            float blow = e instanceof net.minecraft.world.entity.LivingEntity l ? OutOfTime.blow(l, 30.0F) : 30.0F;
            OutOfTime.strike(e, source, 30.0F);
            boolean whole = e instanceof net.minecraft.world.entity.LivingEntity l
                    ? before - l.getHealth() >= Math.min(before, blow) - 0.05F || !l.isAlive()
                    : !e.isAlive() || e.isRemoved();
            if (!whole) {
                resisted.add(id + (e instanceof net.minecraft.world.entity.LivingEntity l ? " (took " + (before - l.getHealth()) + ")" : ""));
            }
            e.discard();
        }
        check(tried > 0, "None of the modded bosses is installed: the test checked nothing");
        check(resisted.isEmpty(), "Out-of-time blows did not land whole: " + resisted);
        h.succeed();
    }

    /** A blow, not an execution: a creature that would die still gets its totem, even a boss that refuses blows. */
    @GameTest(template = "limbo_test_empty", batch = "launch_bosses", timeoutTicks = 60)
    public static void aTotemStillSavesFromALethalBlow(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "bob-launch-totem");
        var source = strikeFrom(h, rangi);
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        net.minecraft.world.entity.Entity boss = spawnModded(h, "mowziesmobs:ferrous_wroughtnaut", 2);
        java.util.List<net.minecraft.world.entity.LivingEntity> targets = new java.util.ArrayList<>(java.util.List.of(zombie));
        if (boss instanceof net.minecraft.world.entity.LivingEntity l) {
            targets.add(l); // its hurt() refuses the blow: the fallback must still honour the totem
        }
        java.util.List<String> failed = new java.util.ArrayList<>();
        for (var target : targets) {
            target.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING));
            OutOfTime.strike(target, source, 1.0e6F);
            boolean saved = target.isAlive() && target.getMainHandItem().isEmpty();
            if (!saved) {
                failed.add(net.minecraft.world.entity.EntityType.getKey(target.getType()) + " alive=" + target.isAlive());
            }
            target.discard();
        }
        check(failed.isEmpty(), "The totem did not save: " + failed);
        h.succeed();
    }

    /** Cutting through the sections directly still keeps the world right: heights, and water flowing into the cut. */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 60)
    public static void aBatchedCutKeepsTheWorldRight(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos low = h.absolutePos(new BlockPos(4, 1, 4));
        BlockPos column = new BlockPos(low.getX(), 150, low.getZ()); // high up: surely the top of its column
        BlockPos top = column.above(3);
        for (int y = 0; y <= 3; y++) {
            level.setBlock(column.above(y), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
        }
        BlockPos water = top.east();
        // a basin: the water's only way out will be the cut
        java.util.List<BlockPos> basin = new java.util.ArrayList<>(java.util.List.of(water.below(), water.north(), water.south(), water.east()));
        basin.forEach(p -> level.setBlock(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3));
        level.setBlock(water, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), 3);
        int before = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, top.getX(), top.getZ());
        try (TerrainBatch batch = new TerrainBatch(level)) {
            batch.remove(top, batch.state(top)); // the top of the column, beside the water
        }
        int after = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, top.getX(), top.getZ());
        h.runAfterDelay(20, () -> {
            boolean flowed = !level.getFluidState(top).isEmpty();
            for (int y = 0; y <= 3; y++) {
                level.setBlock(column.above(y), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(water, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(top, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            basin.forEach(p -> level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3));
            check(after == before - 1, "The height of the column did not drop with its top block cut: " + before + " -> " + after);
            check(flowed, "The water beside the cut did not flow into it");
            h.succeed();
        });
    }

    /** While set, a listener that runs after everyone allows any effect and un-cancels any removal. */
    private static boolean rogue;

    static {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, true,
                net.minecraftforge.event.entity.living.MobEffectEvent.Applicable.class, e -> {
                    if (rogue) e.setResult(net.minecraftforge.eventbus.api.Event.Result.ALLOW);
                });
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, true,
                net.minecraftforge.event.entity.living.MobEffectEvent.Remove.class, e -> {
                    if (rogue) e.setCanceled(false);
                });
    }

    /**
     * Body lock: health, hunger, saturation and effects (with the time each had left) stay as they
     * were at the moment it was held, whatever happens; letting go, time flows again from there.
     */
    @GameTest(template = "limbo_test_empty", batch = "launch", timeoutTicks = 60)
    public static void aLockedBodyStaysAsItWas(GameTestHelper h) {
        FakePlayer rangi = rangi(h, "alice-body-lock");
        RangiPowers.select(rangi, RangiAbility.LAUNCH);
        RangiPowers.setLaunchMode(rangi, LaunchMode.BODY_LOCK);
        var regen = net.minecraft.world.effect.MobEffects.REGENERATION;
        var speed = net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED;
        rangi.setHealth(13.0F);
        rangi.getFoodData().setFoodLevel(9);
        rangi.getFoodData().setSaturation(2.5F);
        rangi.addEffect(new net.minecraft.world.effect.MobEffectInstance(speed, 400, 1));
        Launch.use(rangi); // hold the body at this moment
        java.util.List<String> broken = new java.util.ArrayList<>();
        if (!BodyLock.locked(rangi)) {
            broken.add("not locked");
        }
        // time passes and the world acts on it
        for (int t = 0; t < 30; t++) {
            BodyLock.tick(rangi, false);
            rangi.getActiveEffects().forEach(e -> ((net.minecraft.world.effect.MobEffectInstance) e).tick(rangi, () -> { }));
            BodyLock.tick(rangi, true);
        }
        rangi.hurt(rangi.damageSources().generic(), 6.0F);
        rangi.heal(5.0F);
        rangi.getFoodData().setFoodLevel(2);
        rangi.causeFoodExhaustion(10.0F);
        boolean took = rangi.addEffect(new net.minecraft.world.effect.MobEffectInstance(regen, 200, 0));
        rangi.removeEffect(speed); // milk would do this
        BodyLock.tick(rangi, true);
        var held = rangi.getEffect(speed);
        if (rangi.getHealth() != 13.0F) broken.add("health " + rangi.getHealth());
        if (rangi.getFoodData().getFoodLevel() != 9) broken.add("food " + rangi.getFoodData().getFoodLevel());
        if (rangi.getFoodData().getSaturationLevel() != 2.5F) broken.add("saturation " + rangi.getFoodData().getSaturationLevel());
        if (held == null || held.getDuration() != 400 || held.getAmplifier() != 1) broken.add("speed effect " + held);
        if (took || rangi.hasEffect(regen)) broken.add("a new effect took hold");
        // another mod that answers after the lock and allows every effect, or lets every removal through
        rogue = true;
        boolean rogueTook = rangi.addEffect(new net.minecraft.world.effect.MobEffectInstance(regen, 200, 0));
        boolean rogueRemoved = rangi.removeEffect(speed);
        boolean strengthened = rangi.addEffect(new net.minecraft.world.effect.MobEffectInstance(speed, 9000, 4));
        rogue = false;
        if (rogueTook || rogueRemoved || strengthened) broken.add("a later listener overturned the lock");
        // an effect slipped straight into the map, past every event
        rangi.getActiveEffectsMap().put(regen, new net.minecraft.world.effect.MobEffectInstance(regen, 200, 0));
        BodyLock.tick(rangi, true);
        if (rangi.hasEffect(regen)) broken.add("a stray effect stayed");
        held = rangi.getEffect(speed);
        if (held == null || held.getDuration() != 400 || held.getAmplifier() != 1) broken.add("speed effect after rogue " + held);
        // let go: time flows again from where it stood
        Launch.use(rangi);
        boolean free = !BodyLock.locked(rangi);
        rangi.getFoodData().setFoodLevel(4);
        boolean flows = rangi.getFoodData().getFoodLevel() == 4;
        rangi.removeAllEffects();
        RangiPowers.setLaunchMode(rangi, LaunchMode.BLOCK);
        check(broken.isEmpty(), "The locked body changed: " + broken);
        check(free && flows, "Letting go did not let time flow again");
        h.succeed();
    }

    private static net.minecraft.world.damagesource.DamageSource strikeFrom(GameTestHelper h, FakePlayer rangi) {
        return new net.minecraft.world.damagesource.DamageSource(h.getLevel().registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                .getHolderOrThrow(io.github.miguellopesdel.rangi.registry.ModDamageTypes.LAUNCH_STRIKE), rangi, rangi);
    }

    /** A modded entity facing the attacker, AI off, shield (if any) full; null when the mod is absent. */
    private static net.minecraft.world.entity.Entity spawnModded(GameTestHelper h, String id, int slot) {
        var key = new net.minecraft.resources.ResourceLocation(id);
        if (!net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.containsKey(key)) {
            return null;
        }
        net.minecraft.world.entity.Entity e = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(key).create(h.getLevel());
        if (e == null) {
            return null;
        }
        BlockPos at = h.absolutePos(new BlockPos(3 + slot * 2, 2, 3));
        e.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180.0F, 0.0F);
        if (e instanceof net.minecraft.world.entity.Mob mob) {
            mob.setNoAi(true);
        }
        h.getLevel().addFreshEntity(e);
        try {
            e.getClass().getMethod("setShieldPower", float.class).invoke(e, 1.0e6F);
        } catch (ReflectiveOperationException ignored) {
            // no shield on this one
        }
        return e;
    }
}
