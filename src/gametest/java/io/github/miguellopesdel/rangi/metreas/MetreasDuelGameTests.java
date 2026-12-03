package io.github.miguellopesdel.rangi.metreas;

import com.mojang.logging.LogUtils;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("metreasduel")
@PrefixGameTestTemplate(false)
public final class MetreasDuelGameTests {
    @GameTest(template = "arena", batch = "metreas_retreat")
    public static void retreatsPastABlockedShoulder(GameTestHelper h) {
        var floor = h.absolutePos(new net.minecraft.core.BlockPos(4, 10, 4));
        var level = h.getLevel();
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        for (int x = -4; x <= 4; x++) for (int z = -5; z <= 4; z++)
            level.setBlockAndUpdate(floor.offset(x, -1, z), stone);
        var guardian = h.spawn(ModEntities.METREAS.get(), 4, 10, 4);
        var foe = h.spawn(EntityType.IRON_GOLEM, 4, 10, 7);
        foe.setNoAi(true);
        double distance = guardian.distanceTo(foe);
        int side = (guardian.tickCount / MetreasNumbers.ORBIT_PERIOD + guardian.getId()) % 2 == 0 ? -1 : 1;
        level.setBlockAndUpdate(floor.offset(side, 0, -1), stone);
        for (int tick = 1; tick < 10; tick++) h.runAfterDelay(tick, () -> guardian.orbit(foe, true));
        h.runAfterDelay(11, () -> {
            double gained = guardian.distanceTo(foe) - distance;
            guardian.discard();
            foe.discard();
            LogUtils.getLogger().info("Retreat gained {} blocks", gained);
            h.assertTrue(gained > .5, "Lost separation at a blocked shoulder");
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_crater", timeoutTicks = 160)
    public static void pursuesUpASideRamp(GameTestHelper h) {
        var level = h.getLevel();
        var base = h.absolutePos(new net.minecraft.core.BlockPos(8, 12, 8));
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            int height = Math.abs(x) >= 4 || Math.abs(z) >= 4 ? 3 : z == 0 && x > 0 ? x : 0;
            for (int y = -1; y < height; y++) level.setBlockAndUpdate(base.offset(x, y, z), stone);
        }
        var guardian = h.spawn(ModEntities.METREAS.get(), 8, 12, 8);
        var target = h.spawn(EntityType.IRON_GOLEM, 4, 15, 8);
        target.setNoAi(true);
        for (int tick = 1; tick <= 150; tick++) {
            int elapsed = tick;
            h.runAfterDelay(tick, () -> {
                guardian.pursue(target, level.getGameTime());
                if (elapsed % 40 == 0) LogUtils.getLogger().info("Crater pursuit {} at {}, start {}, path {}",
                        elapsed, guardian.position(), base, guardian.getNavigation().getPath());
                if (guardian.onGround() && guardian.getY() >= base.getY() + 2.9) {
                    LogUtils.getLogger().info("Crater rim reached in {} ticks", elapsed);
                    guardian.discard();
                    target.discard();
                    h.succeed();
                }
            });
        }
    }

    @GameTest(template = "arena", batch = "metreas_crossing_lanes")
    public static void readsBothShotsDuringTheStep(GameTestHelper h) {
        var center = net.minecraft.world.phys.Vec3.ZERO;
        var east = new net.minecraft.world.phys.Vec3(1, 0, 0);
        var first = new Metreas.Trajectory(new net.minecraft.world.phys.Vec3(0, 0, -4), new net.minecraft.world.phys.Vec3(0, 0, 1));
        var second = new Metreas.Trajectory(new net.minecraft.world.phys.Vec3(1, 0, -3), new net.minecraft.world.phys.Vec3(0, 0, 3));
        h.assertTrue(first.clearance(center, center) == 0 && first.clearance(center, east) > 0, "First shot missed the stationary target");
        h.assertTrue(second.clearance(center, east) == 0 && second.clearance(center, east.reverse()) > 0,
                "Failed to detect the second shot crossing the dash");
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var npc = net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(h.getLevel());
        var read = guardian.read(npc, 2, h.getLevel().getGameTime());
        guardian.discard();
        h.assertTrue(read.pack() && !read.duel(), "NPC entered both tactical modes");
        h.succeed();
    }

    @GameTest(template = "arena", batch = "metreas_crossfire", timeoutTicks = 2450)
    public static void defeatsThreeWithersInCrossfire(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 12, 2, 12);
        var pack = java.util.List.of(h.spawn(EntityType.WITHER, 22, 12, 12),
                h.spawn(EntityType.WITHER, 7, 12, 21), h.spawn(EntityType.WITHER, 7, 12, 3));
        pack.forEach(wither -> wither.setTarget(guardian));
        guardian.setTarget(pack.get(0));
        for (int t : new int[]{200, 600, 1200}) {
            h.runAfterDelay(t, () -> LogUtils.getLogger().info("Crossfire tick {}: guardian {}, foes {}, distance {}, move {}, last damage {}",
                    t, guardian.getHealth(), pack.stream().map(w -> Math.round(w.getHealth())).toList(),
                    guardian.getTarget() == null ? -1 : guardian.distanceTo(guardian.getTarget()), guardian.move(),
                    guardian.getLastDamageSource()));
        }
        h.runAfterDelay(2400, () -> {
            long standing = pack.stream().filter(wither -> wither.isAlive()).count();
            float life = guardian.getHealth();
            LogUtils.getLogger().info("Metreas crossfire: guardian {}, remaining health {}", life,
                    pack.stream().map(wither -> wither.getHealth()).toList());
            guardian.discard();
            pack.forEach(wither -> wither.discard());
            h.assertTrue(standing == 0 && life >= 450, "Failed to dominate the crossfire");
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_duel", timeoutTicks = 2425)
    public static void contestsAnAirborneWither(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var wither = h.spawn(EntityType.WITHER, 12, 12, 2);
        guardian.setTarget(wither);
        wither.setTarget(guardian);
        h.runAfterDelay(600, () -> {
            float enemyHealth = wither.getHealth();
            float guardianHealth = guardian.getHealth();
            LogUtils.getLogger().info("Metreas duel at 600 ticks: guardian {}, wither {}", guardianHealth, enemyHealth);
            h.assertTrue(guardianHealth > 0 && enemyHealth < 225, "Failed to pressure the airborne Wither");
        });
        h.runAfterDelay(2400, () -> {
            boolean won = guardian.isAlive() && !wither.isAlive();
            LogUtils.getLogger().info("Metreas duel at 2400 ticks: guardian {}, wither {}", guardian.getHealth(), wither.getHealth());
            guardian.discard();
            wither.discard();
            h.assertTrue(won, "The guardian lost or failed to finish the duel");
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_ground", timeoutTicks = 325)
    public static void pressesAnApproachingRavager(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var ravager = h.spawn(EntityType.RAVAGER, 12, 2, 2);
        guardian.setTarget(ravager);
        ravager.setTarget(guardian);
        int[] phases = new int[Metreas.Part.values().length];
        for (int tick = 1; tick < 300; tick++) {
            h.runAfterDelay(tick, () -> phases[guardian.part().ordinal()]++);
        }
        h.runAfterDelay(300, () -> {
            float health = ravager.getHealth();
            float life = guardian.getHealth();
            guardian.discard();
            ravager.discard();
            LogUtils.getLogger().info("Metreas ground duel: guardian {}, ravager {}, recovery ticks {}", life, health,
                    phases[Metreas.Part.RECOVER.ordinal()]);
            h.assertTrue(life > 0 && health < 65 && phases[Metreas.Part.WINDUP.ordinal()] > 0
                    && phases[Metreas.Part.RECOVER.ordinal()] >= 10, "Missing pressure, tell or punish window");
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_dodge", timeoutTicks = 125)
    public static void committedWaveCanBeSidestepped(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var target = h.spawn(EntityType.IRON_GOLEM, 20, 2, 2);
        target.setNoAi(true);
        guardian.setTarget(target);
        boolean[] dodged = {false};
        for (int tick = 1; tick < 100; tick++) {
            h.runAfterDelay(tick, () -> {
                if (dodged[0] || guardian.part() != Metreas.Part.ACTIVE || guardian.move() != Metreas.Move.THRUST) return;
                dodged[0] = true;
                float before = target.getHealth();
                var sideways = target.position().subtract(guardian.position()).cross(new net.minecraft.world.phys.Vec3(0, 1, 0))
                        .normalize().scale(.65);
                for (int step = 0; step < 6; step++) {
                    h.runAfterDelay(step, () -> target.move(net.minecraft.world.entity.MoverType.SELF, sideways));
                }
                h.runAfterDelay(9, () -> {
                    float health = target.getHealth();
                    guardian.discard();
                    target.discard();
                    h.assertTrue(health == before, "The wave followed the dodge after release");
                    h.succeed();
                });
            });
        }
    }

    @GameTest(template = "arena", batch = "metreas_flank", timeoutTicks = 100)
    public static void leavesTheLineOfAMeleeSwing(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var opponent = h.spawn(EntityType.IRON_GOLEM, 2, 2, 5);
        opponent.setNoAi(true);
        h.runAfterDelay(30, () -> {
            var start = guardian.position();
            opponent.moveTo(start.x, start.y, start.z + 8, 180, 0);
            float before = guardian.getHealth();
            guardian.hurt(h.getLevel().damageSources().mobAttack(opponent), 1);
            h.assertTrue(guardian.getHealth() == before, "Opening blow bypassed the blessing");
            opponent.moveTo(start.x, start.y, start.z + 2.5, 180, 0);
            opponent.setYHeadRot(180);
            guardian.setTarget(opponent);
            opponent.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            h.runAfterDelay(4, () -> {
                double lateral = Math.abs(guardian.getX() - start.x);
                boolean counter = guardian.move() == Metreas.Move.FLANK;
                guardian.discard();
                opponent.discard();
                h.assertTrue(counter && lateral > .75, "Missing evasive counter, lateral distance " + lateral);
                h.succeed();
            });
        });
    }

    @GameTest(template = "arena", batch = "metreas_horde", timeoutTicks = 630)
    public static void fightsTenAttackers(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 8, 2, 8);
        var pack = new java.util.ArrayList<net.minecraft.world.entity.monster.Zombie>();
        for (int i = 0; i < 10; i++) {
            double angle = i * Math.PI / 5;
            var mob = h.spawn(EntityType.ZOMBIE, 8 + (int) Math.round(4 * Math.cos(angle)), 2,
                    8 + (int) Math.round(4 * Math.sin(angle)));
            mob.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
            h.assertTrue(h.getLevel().getEntity(mob.getUUID()) == mob,
                    "Horde setup failed: the world rejected a zombie before combat");
            mob.setTarget(guardian);
            pack.add(mob);
        }
        float[] lowest = {guardian.getHealth()};
        for (int tick = 1; tick <= 600; tick++) {
            h.runAfterDelay(tick, () -> {
                if (guardian.getHealth() >= lowest[0]) return;
                lowest[0] = guardian.getHealth();
                LogUtils.getLogger().info("Horde impact: {}, health {}, move {}, phase {}", guardian.getLastDamageSource(),
                        lowest[0], guardian.move(), guardian.part());
            });
        }
        h.runAfterDelay(600, () -> {
            long standing = pack.stream().filter(mob -> mob.isAlive()).count();
            float life = guardian.getHealth();
            guardian.discard();
            pack.forEach(mob -> mob.discard());
            LogUtils.getLogger().info("Metreas horde: guardian {}, survivors {}", life, standing);
            h.assertTrue(standing == 0 && lowest[0] == guardian.getMaxHealth(), "Failed to clear the horde");
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_blessing", timeoutTicks = 240)
    public static void eachAttackerSpendsAndRenewsItsOwnBlessing(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        guardian.setNoAi(true);
        var first = h.spawn(EntityType.IRON_GOLEM, 8, 2, 2);
        var second = h.spawn(EntityType.IRON_GOLEM, 12, 2, 2);
        first.setNoAi(true);
        second.setNoAi(true);
        float life = guardian.getHealth();
        var a = h.getLevel().damageSources().mobAttack(first);
        var b = h.getLevel().damageSources().mobAttack(second);
        guardian.hurt(a, 2);
        guardian.hurt(b, 2);
        h.assertTrue(guardian.getHealth() == life, "A different attacker inherited a spent blessing");
        guardian.hurt(a, 2);
        h.assertTrue(guardian.getHealth() < life, "The second hit was still blessed");
        h.runAfterDelay(MetreasNumbers.BLESSING_RESET, () -> {
            float before = guardian.getHealth();
            guardian.hurt(a, 2);
            h.assertTrue(guardian.getHealth() == before, "The blessing did not renew");
            guardian.discard();
            first.discard();
            second.discard();
            h.succeed();
        });
    }

    @GameTest(template = "arena", batch = "metreas_echo", timeoutTicks = 140)
    public static void echoStaysWhereTheSwordPassed(GameTestHelper h) {
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 2, 2);
        var target = h.spawn(EntityType.IRON_GOLEM, 4, 2, 2);
        target.setNoAi(true);
        guardian.setTarget(target);
        boolean[] observed = {false};
        for (int tick = 1; tick < 100; tick++) {
            h.runAfterDelay(tick, () -> {
                if (observed[0] || target.getHealth() == target.getMaxHealth()) return;
                observed[0] = true;
                float before = target.getHealth();
                guardian.setTarget(null);
                guardian.moveTo(guardian.getX() + 20, guardian.getY(), guardian.getZ());
                h.runAfterDelay(MetreasNumbers.ECHO_DELAY + 2, () -> {
                    h.assertTrue(target.getHealth() < before, "The recorded cut did not return to the original location");
                    guardian.discard();
                    target.discard();
                    h.succeed();
                });
            });
        }
    }

    @GameTest(template = "arena", batch = "metreas_terrain")
    public static void refusesUnsafeDashDestinations(GameTestHelper h) {
        var level = h.getLevel();
        var origin = h.absolutePos(new net.minecraft.core.BlockPos(2, 12, 2));
        var guardian = h.spawn(ModEntities.METREAS.get(), 2, 12, 2);
        guardian.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5);
        guardian.setOnGround(true);
        var landing = origin.east(2);
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        var step = new net.minecraft.world.phys.Vec3(2, 0, 0);
        level.setBlockAndUpdate(landing.below(), stone);
        h.assertTrue(guardian.safeStep(step), "Level stone landing rejected");
        level.setBlockAndUpdate(origin.east(), stone);
        h.assertTrue(!guardian.safeStep(step), "Dash crossed a wall");
        level.setBlockAndUpdate(origin.east(), air);
        level.setBlockAndUpdate(landing.below(), air);
        h.assertTrue(!guardian.safeStep(step), "Dash allowed over a drop");
        level.setBlockAndUpdate(landing.below(), net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState());
        h.assertTrue(!guardian.safeStep(step), "Dash allowed into lava");
        level.setBlockAndUpdate(landing.below(), air);
        guardian.discard();
        h.succeed();
    }
}
