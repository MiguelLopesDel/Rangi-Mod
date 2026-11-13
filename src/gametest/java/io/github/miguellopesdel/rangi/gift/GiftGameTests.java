package io.github.miguellopesdel.rangi.gift;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class GiftGameTests {
    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void everyGiftIsSomethingAndEachCanBeDrawn(GameTestHelper h) {
        if (Gifts.ALL.size() != 14) throw new AssertionError("Gifts: " + Gifts.ALL.size());
        RandomSource r = RandomSource.create(7);
        for (Gifts.Gift g : Gifts.ALL) {
            for (int i = 0; i < 8; i++) if (g.make().apply(r).isEmpty()) throw new AssertionError(g.id() + " made nothing");
        }
        var drawn = new HashSet<String>();
        for (int i = 0; i < 20000; i++) drawn.add(Gifts.draw(r).id());
        if (drawn.size() != Gifts.ALL.size()) throw new AssertionError("Never drawn: " + Gifts.ALL.stream().map(Gifts.Gift::id).filter(id -> !drawn.contains(id)).toList());
        h.succeed();
    }
}
