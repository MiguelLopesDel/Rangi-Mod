package io.github.miguellopesdel.rangi.arms;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class CrushedBundleGameTests {
    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void aBundleHoldsMoreThanAnyStackAndKeepsWhatItIs(GameTestHelper h) {
        long millions = 12_345_678_901L;
        ItemStack bundle = CrushedBundle.of(new ItemStack(Items.COBBLESTONE, 64), millions);
        if (!CrushedBundle.content(bundle).is(Items.COBBLESTONE) || CrushedBundle.content(bundle).getCount() != 1)
            throw new AssertionError("Lost what it holds");
        if (CrushedBundle.amount(bundle) != millions) throw new AssertionError("Lost how much: " + CrushedBundle.amount(bundle));
        ItemStack copy = ItemStack.of(bundle.save(new net.minecraft.nbt.CompoundTag()));
        if (CrushedBundle.amount(copy) != millions) throw new AssertionError("Not kept through saving");
        h.succeed();
    }
}
