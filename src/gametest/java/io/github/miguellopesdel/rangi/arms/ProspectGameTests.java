package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class ProspectGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    @GameTest(template = "limbo_test_empty", batch = "prospect", timeoutTicks = 20)
    public static void theNearestOfAKindIsFoundInAnyStone(GameTestHelper h) {
        h.setBlock(new BlockPos(2, 2, 2), Blocks.IRON_ORE);
        h.setBlock(new BlockPos(6, 3, 6), Blocks.DEEPSLATE_IRON_ORE);
        h.setBlock(new BlockPos(1, 2, 3), Blocks.DIAMOND_ORE);
        var iron = Prospect.wanted("#forge:ores/iron");
        check(iron != null, "No way to tell iron ore");
        BlockPos from = h.absolutePos(new BlockPos(1, 2, 1));
        BlockPos found = Prospect.nearest(h.getLevel(), from, iron, 6);
        check(h.absolutePos(new BlockPos(2, 2, 2)).equals(found), "Not the nearest iron ore: " + found);
        // the farther one, in deepslate, is iron ore too
        h.setBlock(new BlockPos(2, 2, 2), Blocks.STONE);
        found = Prospect.nearest(h.getLevel(), from, iron, 7);
        check(h.absolutePos(new BlockPos(6, 3, 6)).equals(found), "Iron ore in deepslate was not found: " + found);
        // and nothing beyond its reach
        check(Prospect.nearest(h.getLevel(), from, iron, 2) == null, "Found iron ore beyond its reach");
        // one taken by an arm is passed over for the next
        h.setBlock(new BlockPos(2, 2, 2), Blocks.IRON_ORE);
        java.util.Set<Long> taken = new java.util.HashSet<>();
        taken.add(h.absolutePos(new BlockPos(2, 2, 2)).asLong());
        found = Prospect.nearest(h.getLevel(), from, iron, 7, taken);
        check(h.absolutePos(new BlockPos(6, 3, 6)).equals(found), "Two arms would go after the same ore: " + found);
        // one search for many arms: the nearest so many, nearest first, none twice
        h.setBlock(new BlockPos(4, 2, 1), Blocks.IRON_ORE);
        var many = Prospect.nearest(h.getLevel(), from, iron, 8, java.util.Set.of(), 2);
        check(many.size() == 2 && many.get(0).equals(h.absolutePos(new BlockPos(2, 2, 2)))
                && many.get(1).equals(h.absolutePos(new BlockPos(4, 2, 1))), "Not the two nearest, in order: " + many);
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "prospect", timeoutTicks = 20)
    public static void anOreChosenOnTheScreenStandsForItsKindInAnyStone(GameTestHelper h) {
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes("prospector".getBytes()), "prospector"));
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, true);
        Prospect.chooseBlock(p, new net.minecraft.resources.ResourceLocation("minecraft:deepslate_iron_ore"));
        int iron = Prospect.PRESETS.indexOf("#forge:ores/iron") + 1;
        check(Prospect.chosen(p) == iron, "Deepslate iron ore did not stand for iron ore: " + Prospect.chosen(p));
        Prospect.dismiss(p);
        h.succeed();
    }
}
