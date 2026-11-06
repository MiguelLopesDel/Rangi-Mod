package io.github.miguellopesdel.rangi.shrine;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModShrine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class ShrineGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer player(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        BlockPos at = h.absolutePos(new BlockPos(1, 1, 1));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    /** Taking a heart grants exactly the package (Launch and Heart), once; the heart leaves the altar. */
    @GameTest(template = "limbo_test_empty", batch = "shrine", timeoutTicks = 40)
    public static void theHeartGrantsLaunchAndHeartOnly(GameTestHelper h) {
        FakePlayer p = player(h, "ivy-heart");
        RangiPowers.set(p, false);
        BlockPos heart = h.absolutePos(new BlockPos(3, 2, 3));
        h.getLevel().setBlock(heart, ModShrine.BLACK_HEART.get().defaultBlockState(), 3);
        check(!RangiPowers.has(p), "Started with a power (test is wrong)");
        Shrines.take(h.getLevel(), heart, p);
        check(RangiPowers.can(p, RangiAbility.LAUNCH) && RangiPowers.can(p, RangiAbility.HEART), "Launch and Heart were not granted");
        check(!RangiPowers.can(p, RangiAbility.PETRIFY) && !RangiPowers.can(p, RangiAbility.COSMIC_EYE) && !RangiPowers.full(p),
                "More than the package was granted");
        check(RangiPowers.selected(p) == RangiAbility.LAUNCH, "The selection is not one of the granted abilities: " + RangiPowers.selected(p));
        check(h.getLevel().getBlockState(heart).isAir(), "The heart stayed on the altar");
        // a second heart is not taken by someone who already carries one
        h.getLevel().setBlock(heart, ModShrine.BLACK_HEART.get().defaultBlockState(), 3);
        Shrines.take(h.getLevel(), heart, p);
        check(h.getLevel().getBlockState(heart).is(ModShrine.BLACK_HEART.get()), "A second heart was taken");
        h.getLevel().setBlock(heart, Blocks.AIR.defaultBlockState(), 3);
        RangiPowers.set(p, false);
        check(!RangiPowers.can(p, RangiAbility.LAUNCH), "Taking the power did not take the granted abilities");
        h.succeed();
    }

    /** The shrine found from the seed alone is the one vanilla's locate finds. */
    @GameTest(template = "limbo_test_empty", batch = "shrine", timeoutTicks = 400)
    public static void theLocatorAgreesWithLocate(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos from = h.absolutePos(BlockPos.ZERO);
        var ours = Shrines.nearest(level, from).orElseThrow(() -> new AssertionError("No shrine found"));
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolderOrThrow(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE, io.github.miguellopesdel.rangi.Rangi.id("black_heart_shrine")));
        var vanilla = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), from, 20, false);
        check(vanilla != null, "Vanilla locate found no shrine");
        check(new ChunkPos(ours).equals(new ChunkPos(vanilla.getFirst())), "Locator says " + ours + ", locate says " + vanilla.getFirst());
        h.succeed();
    }

    /** One comes rarely at first, and sooner with every fragment taken. */
    @GameTest(template = "limbo_test_empty", batch = "shrine", timeoutTicks = 20)
    public static void moreFragmentsBringThemSooner(GameTestHelper h) {
        double last = 0;
        for (int f = 0; f <= 8; f++) {
            double c = BlackHeartMobs.spawnChance(f);
            check(c >= last && c > 0 && c <= 0.6, "Chance " + c + " at " + f + " fragments");
            last = c;
        }
        double minutes = BlackHeartMobs.CHECK_TICKS / 20.0 / 60.0 / BlackHeartMobs.spawnChance(0);
        check(minutes > 20, "Too common with no fragments: one every " + minutes + " min");
        check(BlackHeartMobs.spawnChance(3) > 8 * BlackHeartMobs.spawnChance(0), "Fragments barely matter");
        h.succeed();
    }

    /** Killed by a player, a black-hearted creature leaves its fragment and counts for that player. */
    @GameTest(template = "limbo_test_empty", batch = "shrine", timeoutTicks = 40)
    public static void aBlackHeartedKillLeavesAFragment(GameTestHelper h) {
        FakePlayer p = player(h, "jack-fragment");
        int before = RangiPowers.fragments(p);
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        BlackHeartMobs.mark(z, p.getUUID());
        check(z.getMaxHealth() > 30, "Not toughened: " + z.getMaxHealth());
        z.hurt(p.damageSources().playerAttack(p), 10_000.0F);
        h.runAfterDelay(1, () -> {
            check(RangiPowers.fragments(p) == before + 1, "Fragment not counted: " + RangiPowers.fragments(p));
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, z.getBoundingBox().inflate(3),
                    i -> i.getItem().is(ModShrine.BLACK_SOUL_FRAGMENT.get()));
            check(!drops.isEmpty(), "No fragment dropped");
            drops.forEach(ItemEntity::discard);
            h.succeed();
        });
    }

    /** The shrine builds whole: altar, heart on top, pillars. */
    @GameTest(template = "limbo_test_empty", batch = "shrine_build", timeoutTicks = 100)
    public static void theShrineBuildsWithItsHeart(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos centre = h.absolutePos(new BlockPos(2, 1, 2)).offset(400, 40, 400); // far from the other tests
        ShrinePiece piece = new ShrinePiece(centre);
        BoundingBox box = piece.getBoundingBox();
        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), level.random, box,
                new ChunkPos(centre), centre);
        BlockPos heart = ShrinePiece.heartOf(centre);
        check(level.getBlockState(heart).is(ModShrine.BLACK_HEART.get()), "No heart on the altar: " + level.getBlockState(heart));
        check(level.getBlockState(heart.below()).is(Blocks.REINFORCED_DEEPSLATE), "No pedestal under the heart");
        int obsidian = 0;
        for (BlockPos q : BlockPos.betweenClosed(box.minX(), centre.getY(), box.minZ(), box.maxX(), centre.getY() + 3, box.maxZ())) {
            if (level.getBlockState(q).is(Blocks.OBSIDIAN) || level.getBlockState(q).is(Blocks.CRYING_OBSIDIAN)) {
                obsidian++;
            }
        }
        check(obsidian >= 12, "Pillars missing: " + obsidian + " obsidian blocks");
        h.succeed();
    }
}
