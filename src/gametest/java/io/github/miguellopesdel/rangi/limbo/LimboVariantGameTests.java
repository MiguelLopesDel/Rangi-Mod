package io.github.miguellopesdel.rangi.limbo;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class LimboVariantGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer player(ServerLevel level, String name, boolean holder) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, holder);
        p.setHealth(p.getMaxHealth());
        return p;
    }

    private static ServerLevel limbo(GameTestHelper h) {
        ServerLevel limbo = h.getLevel().getServer().getLevel(ModWorldgen.LIMBO);
        if (limbo == null) throw new AssertionError("Limbo is missing");
        return limbo;
    }

    /** Exile: far out from home, kept there; R brings it back out where the owner is aiming. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 400)
    public static void anExileLandsFarFromHomeAndComesBack(GameTestHelper h) {
        FakePlayer owner = player(h.getLevel(), "alice-exile", true);
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        // the owner stands over the structure looking straight down: the exile comes back at its feet
        Vec3 stand = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(1, 2, 1)));
        owner.moveTo(stand.x, stand.y, stand.z, 0.0F, 90.0F);
        Vec3 was = owner.pick(64.0, 1.0F, false).getLocation();
        Entity there = LimboPowers.exile(owner, zombie, false);
        check(there != null && Limbo.isLimbo(there.level()), "The zombie was not thrown into the Limbo");
        Vec3 home = LimboPowers.homePoint(owner);
        double far = Math.hypot(there.getX() - home.x, there.getZ() - home.z);
        check(far > LimboPowers.EXILE_DISTANCE - 10, "The exile landed " + (int) far + " blocks from home, not far out");
        check(((net.minecraft.world.entity.Mob) there).isPersistenceRequired(), "The exiled creature could despawn");
        check(!limbo(h).getBlockState(BlockPos.containing(there.position()).below()).isAir(), "No ground to land on at the exile");
        // the exile screen lists it, with where it was taken from
        var listed = LimboExiles.of(owner).stream().filter(r -> r.entity.equals(there.getUUID())).findFirst().orElse(null);
        check(listed != null, "The exile is missing from its owner's list");
        check(listed.from.distanceTo(zombie.position()) < 2 && listed.fromDim.equals(h.getLevel().dimension().location().toString()),
                "The list does not know where the exile was taken from");
        // as in play, R comes once the exile ground has finished loading around it
        ServerLevel lv = limbo(h);
        boolean[] asked = {false};
        h.succeedWhen(() -> {
            if (!asked[0]) {
                if (lv.getEntity(there.getUUID()) == null) {
                    throw new net.minecraft.gametest.framework.GameTestAssertException("the exile ground is still loading");
                }
                asked[0] = true;
                LimboPowers.bringBackExiles(owner);
            }
            Entity back = null;
            for (Zombie z : h.getLevel().getEntitiesOfClass(Zombie.class, new net.minecraft.world.phys.AABB(was, was).inflate(4))) {
                back = z;
            }
            if (back == null || LimboPowers.exiled(back)) {
                throw new net.minecraft.gametest.framework.GameTestAssertException("R did not bring the exile back where the owner aims");
            }
            java.util.UUID backId = back.getUUID();
            if (LimboExiles.of(owner).stream().anyMatch(r -> r.entity.equals(backId))) {
                throw new net.minecraft.gametest.framework.GameTestAssertException("A returned exile is still listed");
            }
            back.discard();
        });
    }

    /** Only the Limbo's holder is deathless there; anyone else dies, and loses all, keepInventory or not. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 60)
    public static void inTheLimboOnlyItsHolderCannotDie(GameTestHelper h) {
        ServerLevel limbo = limbo(h);
        FakePlayer holder = player(limbo, "alice-limbo-death", true);
        FakePlayer visitor = player(limbo, "bob-limbo-death", false);
        GameRules.BooleanValue keep = h.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean keptBefore = keep.get();
        keep.set(true, h.getLevel().getServer());
        try {
            visitor.getInventory().clearContent();
            visitor.getInventory().add(new ItemStack(Items.DIAMOND, 5));
            var source = visitor.damageSources().generic();
            boolean holderSaved = MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(holder, source));
            boolean visitorSaved = MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(visitor, source));
            boolean lost = visitor.getInventory().isEmpty();
            check(holderSaved, "The Limbo's holder died in the Limbo");
            check(!visitorSaved, "A visitor could not die in the Limbo (dying is their only way out)");
            check(lost, "A visitor dying in the Limbo kept their inventory");
        } finally {
            keep.set(keptBefore, h.getLevel().getServer());
            visitor.getInventory().clearContent();
        }
        h.succeed();
    }

    /** Refuge: one death turned away, then not again until it recharges (five minutes). */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 60)
    public static void theRefugeSavesOnceThenRecharges(GameTestHelper h) {
        FakePlayer p = player(h.getLevel(), "alice-refuge", true);
        LimboPowers.setRefuge(p, true);
        var kept = p.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        kept.remove("rangi:limbo_refuge_at");
        p.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, kept);
        var source = p.damageSources().generic();
        boolean first = LimboPowers.consumeRefuge(p, source);
        float health = p.getHealth();
        boolean second = LimboPowers.consumeRefuge(p, source);
        long wait = LimboPowers.refugeWait(p);
        LimboPowers.setRefuge(p, false);
        check(first && health == 1.0F, "The refuge did not turn the first death away at half a heart");
        check(!second && wait > LimboPowers.REFUGE_COOLDOWN - 40, "The refuge saved again before recharging: wait " + wait);
        h.succeed();
    }

    /** Shortcut: every block walked in the Limbo is sixteen in the world, from where you came in. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 20)
    public static void aShortcutScalesTheStepsTaken(GameTestHelper h) {
        Vec3 exit = LimboPowers.shortcutExit(new Vec3(100, 70, -50), new Vec3(10, 64, -3), new Vec3(0, 64, 0));
        check(exit.x == 100 + 10 * LimboPowers.SHORTCUT_SCALE && exit.z == -50 - 3 * LimboPowers.SHORTCUT_SCALE,
                "The shortcut led to " + exit);
        h.succeed();
    }

    /** Entourage: your pets and what you lead come; a stranger's beast does not. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 40)
    public static void theEntourageIsYourOwn(GameTestHelper h) {
        FakePlayer p = player(h.getLevel(), "alice-entourage", true);
        BlockPos at = h.absolutePos(new BlockPos(2, 2, 2));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        Wolf wolf = h.spawnWithNoFreeWill(EntityType.WOLF, new BlockPos(3, 2, 3));
        wolf.tame(p);
        Cow led = h.spawnWithNoFreeWill(EntityType.COW, new BlockPos(4, 2, 3));
        led.setLeashedTo(p, true);
        Pig stranger = h.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 5));
        var along = LimboPowers.entourage(p);
        boolean right = along.contains(wolf) && along.contains(led) && !along.contains(stranger);
        led.dropLeash(true, false);
        wolf.discard();
        led.discard();
        stranger.discard();
        check(right, "The entourage was wrong: " + along);
        h.succeed();
    }

    /** Archive then Manifest: the region leaves the world whole and comes back elsewhere, chests full; bedrock never copied. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_archive", timeoutTicks = 60)
    public static void aRegionIsKeptAndBroughtBack(GameTestHelper h) {
        var level = h.getLevel();
        FakePlayer p = player(level, "alice-archive", true);
        BlockPos a = new BlockPos(h.absolutePos(new BlockPos(1, 1, 1)).getX(), 120, h.absolutePos(new BlockPos(1, 1, 1)).getZ());
        BlockPos b = a.offset(2, 2, 2);
        for (BlockPos q : BlockPos.betweenClosed(a, b)) {
            level.setBlock(q, Blocks.STONE.defaultBlockState(), 3);
        }
        BlockPos chest = a.offset(1, 1, 1), bedrock = a.offset(2, 2, 2);
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.DIAMOND, 3));
        level.setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), 3);
        int before = LimboArchive.count(p);
        boolean kept = LimboArchive.archive(p, a, b);
        int stone = 0;
        for (BlockPos q : BlockPos.betweenClosed(a, b)) {
            if (!level.getBlockState(q).isAir() && !q.equals(bedrock)) stone++;
        }
        boolean bedrockStays = level.getBlockState(bedrock).is(Blocks.BEDROCK);
        BlockPos to = a.offset(10, 0, 0);
        boolean back = LimboArchive.manifest(p, to);
        boolean stoneBack = level.getBlockState(to).is(Blocks.STONE);
        var newChest = level.getBlockEntity(to.offset(1, 1, 1));
        boolean full = newChest instanceof ChestBlockEntity c && c.getItem(0).is(Items.DIAMOND) && c.getItem(0).getCount() == 3;
        boolean noCopy = !level.getBlockState(to.offset(2, 2, 2)).is(Blocks.BEDROCK);
        int after = LimboArchive.count(p);
        for (BlockPos q : BlockPos.betweenClosed(a.offset(-1, -1, -1), to.offset(3, 3, 3))) {
            if (level.getBlockEntity(q) instanceof ChestBlockEntity c) c.clearContent();
            level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        check(kept && stone == 0, "The region did not leave the world whole: " + stone + " blocks left");
        check(bedrockStays, "Bedrock was taken (nothing can break it)");
        check(back && stoneBack && full, "The region did not come back whole (chest full: " + full + ")");
        check(noCopy, "Bedrock was copied");
        check(after == before, "The region kept was not used up when brought back");
        h.succeed();
    }

    /** Rift: a shot through it vanishes, a creature falls into the Limbo, its opener passes. */
    @GameTest(template = "limbo_test_empty", batch = "limbo_rift", timeoutTicks = 60)
    public static void whatPassesThroughTheRiftFalls(GameTestHelper h) {
        var level = h.getLevel();
        FakePlayer p = player(level, "alice-rift", true);
        Vec3 centre = Vec3.atCenterOf(h.absolutePos(new BlockPos(4, 3, 4)));
        LimboRift.open(level, p, centre, new Vec3(0, 0, 1), 40);
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
        zombie.moveTo(centre.x, centre.y - 1, centre.z);
        Arrow arrow = EntityType.ARROW.create(level);
        arrow.moveTo(centre.x + 0.3, centre.y + 0.5, centre.z);
        arrow.setNoGravity(true);
        level.addFreshEntity(arrow);
        LimboRift.tick(level.getServer());
        boolean shotGone = arrow.isRemoved();
        boolean fell = zombie.isRemoved() || Limbo.isLimbo(zombie.level());
        // whatever it became in the Limbo, take it back out of the test
        for (Entity e : limbo(h).getAllEntities()) {
            if (LimboPowers.exiled(e)) e.discard();
        }
        check(shotGone, "The shot passed through the rift");
        check(fell, "The zombie did not fall into the Limbo");
        h.succeed();
    }

    /** Coming out in another dimension: a place to stand, open above, solid below (under the Nether's ceiling too). */
    @GameTest(template = "limbo_test_empty", batch = "limbo_variants", timeoutTicks = 200)
    public static void aWayOutLandsSomewhereToStand(GameTestHelper h) {
        ServerLevel nether = h.getLevel().getServer().getLevel(Level.NETHER);
        check(nether != null, "No Nether to test with");
        Vec3 at = LimboPowers.safeSpot(nether, 40, 40);
        BlockPos feet = BlockPos.containing(at);
        boolean ground = !nether.getBlockState(feet.below()).getCollisionShape(nether, feet.below()).isEmpty();
        boolean room = nether.getBlockState(feet).getCollisionShape(nether, feet).isEmpty()
                && nether.getBlockState(feet.above()).getCollisionShape(nether, feet.above()).isEmpty();
        boolean underCeiling = at.y < nether.getMinBuildHeight() + nether.dimensionType().logicalHeight();
        check(ground && room, "No place to stand at " + feet);
        check(underCeiling, "It came out above the Nether's roof");
        h.succeed();
    }
}
