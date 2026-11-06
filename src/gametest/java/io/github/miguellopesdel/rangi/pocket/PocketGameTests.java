package io.github.miguellopesdel.rangi.pocket;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.PocketEntriesPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class PocketGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static PocketStorage.Entry only(PocketStorage s, net.minecraft.world.item.Item item) {
        return s.entries().stream().filter(e -> e.proto.is(item)).findFirst().orElse(null);
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void amountsGoFarBeyondAnIntAndSaturateAtTwoToTheSixtyThree(GameTestHelper h) {
        PocketStorage s = new PocketStorage();
        long huge = 4_000_000_000_000_000_000L;
        check(s.insert(new ItemStack(Items.DIAMOND), huge) == huge, "Did not take 4e18");
        check(s.insert(new ItemStack(Items.DIAMOND), huge) == huge, "Did not take a second 4e18");
        long taken = s.insert(new ItemStack(Items.DIAMOND), huge);
        PocketStorage.Entry e = only(s, Items.DIAMOND);
        check(e.count == Long.MAX_VALUE, "Did not saturate at 2^63 - 1: " + e.count);
        check(taken == Long.MAX_VALUE - 2 * huge, "Overflow was swallowed instead of refused");
        ItemStack out = s.extract(e.id, 1000);
        check(out.getCount() == 64 && e.count == Long.MAX_VALUE - 64, "Extracted more than one stack");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void identicalEnchantedOrDamagedItemsStackAndDifferentOnesDoNot(GameTestHelper h) {
        PocketStorage s = new PocketStorage();
        ItemStack sharp = new ItemStack(Items.DIAMOND_SWORD);
        sharp.enchant(Enchantments.SHARPNESS, 5);
        ItemStack sharpToo = new ItemStack(Items.DIAMOND_SWORD);
        sharpToo.enchant(Enchantments.SHARPNESS, 5);
        ItemStack worn = sharp.copy();
        worn.setDamageValue(100);
        s.insert(sharp, 1);
        s.insert(sharpToo, 1);
        s.insert(worn, 1);
        s.insert(new ItemStack(Items.DIAMOND_SWORD), 1);
        check(s.kinds() == 3, "Expected 3 kinds (sharp, worn sharp, plain), got " + s.kinds());
        PocketStorage.Entry sharpEntry = s.entries().stream()
                .filter(e -> e.proto.isEnchanted() && e.proto.getDamageValue() == 0).findFirst().orElseThrow();
        check(sharpEntry.count == 2, "Two identical enchanted swords did not stack");
        ItemStack back = s.extract(sharpEntry.id, 64);
        check(back.getCount() == 1 && ItemStack.isSameItemSameTags(back, sharp), "A sword came out wrong (unstackable, one at a time)");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void saveLoadKeepsLongAmountsAndItemsOfRemovedMods(GameTestHelper h) {
        PocketStorage s = new PocketStorage();
        s.insert(new ItemStack(Items.COBBLESTONE), 123_456_789_012_345L);
        CompoundTag saved = s.save();
        CompoundTag orphan = new CompoundTag();
        CompoundTag item = new CompoundTag();
        item.putString("id", "gone_mod:relic");
        item.putByte("Count", (byte) 1);
        orphan.put("item", item);
        orphan.putLong("count", 7);
        ((ListTag) saved.get("entries")).add(orphan);
        PocketStorage loaded = PocketStorage.load(saved);
        check(only(loaded, Items.COBBLESTONE).count == 123_456_789_012_345L, "The amount changed across save/load");
        CompoundTag again = loaded.save();
        check(again.getList("entries", 10).stream().anyMatch(t -> ((CompoundTag) t).getCompound("item").getString("id").equals("gone_mod:relic")),
                "An item of a removed mod was dropped on save");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void thePacketCarriesAmountsVanillaCannot(GameTestHelper h) {
        PocketEntriesPacket out = new PocketEntriesPacket(true, List.of(new PocketEntriesPacket.Line(7, Long.MAX_VALUE, new ItemStack(Items.DIAMOND))));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        out.encode(buf);
        PocketEntriesPacket in = PocketEntriesPacket.decode(buf);
        buf.release();
        check(in.reset() && in.lines().size() == 1 && in.lines().get(0).count() == Long.MAX_VALUE
                && in.lines().get(0).proto().is(Items.DIAMOND), "The entries packet did not round-trip 2^63 - 1");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void cursorAndInventoryGoThroughTheServer(GameTestHelper h) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("alice-pocket".getBytes()), "alice"));
        RangiPowers.set(p, true);
        p.getInventory().clearContent();
        PocketStorage s = PocketData.of(h.getLevel().getServer(), p.getUUID());
        for (var e : List.copyOf(s.entries())) {
            while (s.get(e.id) != null) s.extract(e.id, 64);
        }
        Pocket.open(p);
        check(p.containerMenu instanceof PocketMenu, "The pocket did not open");
        PocketMenu menu = (PocketMenu) p.containerMenu;
        menu.setCarried(new ItemStack(Items.GOLD_INGOT, 40));
        Pocket.handle(p, Pocket.Action.PUT_CARRIED, 0, true, false);
        check(menu.getCarried().getCount() == 39 && only(s, Items.GOLD_INGOT).count == 1, "Right click did not put one in");
        Pocket.handle(p, Pocket.Action.PUT_CARRIED, 0, false, false);
        check(menu.getCarried().isEmpty() && only(s, Items.GOLD_INGOT).count == 40, "Left click did not put the stack in");
        int id = only(s, Items.GOLD_INGOT).id;
        Pocket.handle(p, Pocket.Action.TAKE, id, true, false);
        check(menu.getCarried().getCount() == 20, "Half did not take 20 of 40");
        menu.setCarried(ItemStack.EMPTY);
        Pocket.handle(p, Pocket.Action.TAKE, id, false, true);
        check(p.getInventory().countItem(Items.GOLD_INGOT) == 20 && s.get(id) == null, "Shift-take did not land in the inventory");
        p.getInventory().setItem(12, new ItemStack(Items.IRON_INGOT, 64));
        Pocket.handle(p, Pocket.Action.PUT_INVENTORY, 0, false, false);
        check(p.getInventory().countItem(Items.IRON_INGOT) == 0 && only(s, Items.IRON_INGOT).count == 64, "Store all missed the inventory");
        // what is worn is open too, even what binds itself to its wearer
        ItemStack bound = new ItemStack(Items.IRON_HELMET);
        bound.enchant(net.minecraft.world.item.enchantment.Enchantments.BINDING_CURSE, 1);
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, bound);
        Pocket.handle(p, Pocket.Action.PUT_INVENTORY, 0, false, false);
        check(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.IRON_HELMET), "Store all took off the armour");
        int head = -1;
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.slots.get(i) instanceof PocketMenu.WornSlot && menu.slots.get(i).getContainerSlot() == 39) head = i;
        }
        check(head >= 0, "The head slot is not in the pocket");
        menu.clicked(head, 0, net.minecraft.world.inventory.ClickType.PICKUP, p);
        check(menu.getCarried().is(Items.IRON_HELMET) && p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty(),
                "A bound helmet did not come off");
        menu.clicked(head, 0, net.minecraft.world.inventory.ClickType.PICKUP, p);
        check(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.IRON_HELMET), "The helmet did not go back on");
        menu.setCarried(new ItemStack(Items.DIRT));
        menu.clicked(head - 1 >= 0 && menu.slots.get(head + 1) instanceof PocketMenu.WornSlot ? head + 1 : head, 0, net.minecraft.world.inventory.ClickType.PICKUP, p);
        check(menu.getCarried().is(Items.DIRT), "Dirt was worn as armour");
        menu.setCarried(ItemStack.EMPTY);
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, ItemStack.EMPTY);
        p.closeContainer();
        h.succeed();
    }

    private static net.minecraftforge.common.util.FakePlayer keeper(GameTestHelper h, String name) {
        var p = net.minecraftforge.common.util.FakePlayerFactory.get(h.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(name.getBytes()), name));
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, true);
        net.minecraft.core.BlockPos at = h.absolutePos(new net.minecraft.core.BlockPos(2, 2, 2));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, -90.0F, 0.0F);
        return p;
    }

    private static long count(PocketStorage s, net.minecraft.world.item.Item item) {
        PocketStorage.Entry e = only(s, item);
        return e == null ? 0 : e.count;
    }

    /** Vacuum draws the items lying around into the pocket; a freshly thrown one waits its pickup delay. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 40)
    public static void theVacuumDrawsWhatLiesAround(GameTestHelper h) {
        var p = keeper(h, "alice-vacuum");
        PocketStorage s = PocketData.of(h.getLevel().getServer(), p.getUUID());
        long before = count(s, net.minecraft.world.item.Items.COBBLESTONE);
        var lying = new net.minecraft.world.entity.item.ItemEntity(h.getLevel(), p.getX() + 3, p.getY(), p.getZ(),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 20));
        lying.setNoPickUpDelay();
        var thrown = new net.minecraft.world.entity.item.ItemEntity(h.getLevel(), p.getX() - 3, p.getY(), p.getZ(),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 5));
        thrown.setPickUpDelay(40);
        h.getLevel().addFreshEntity(lying);
        h.getLevel().addFreshEntity(thrown);
        PocketPowers.sweep(p);
        boolean took = count(s, net.minecraft.world.item.Items.COBBLESTONE) == before + 20 && lying.isRemoved();
        boolean waited = !thrown.isRemoved();
        thrown.discard();
        check(took, "The vacuum did not draw in what lay around");
        check(waited, "A freshly thrown item was drawn in at once");
        h.succeed();
    }

    /** Empty chest: everything a container holds goes into the pocket. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 40)
    public static void aChestIsEmptiedIntoThePocket(GameTestHelper h) {
        var p = keeper(h, "bob-empty");
        PocketStorage s = PocketData.of(h.getLevel().getServer(), p.getUUID());
        long before = count(s, net.minecraft.world.item.Items.GOLD_INGOT);
        net.minecraft.core.BlockPos chest = h.absolutePos(new net.minecraft.core.BlockPos(4, 2, 2));
        h.getLevel().setBlock(chest, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        var be = (net.minecraft.world.level.block.entity.ChestBlockEntity) h.getLevel().getBlockEntity(chest);
        be.setItem(3, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT, 30));
        be.setItem(9, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_INGOT, 12));
        long moved = PocketPowers.empty(p, chest);
        boolean empty = be.isEmpty();
        h.getLevel().setBlock(chest, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        check(moved == 42 && count(s, net.minecraft.world.item.Items.GOLD_INGOT) == before + 42, "The chest's contents did not go into the pocket: " + moved);
        check(empty, "The chest was not left empty");
        h.succeed();
    }

    /** Throw: arrows fly out of the pocket as arrows, and the pocket holds that many fewer. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 40)
    public static void arrowsAreThrownAsArrows(GameTestHelper h) {
        var p = keeper(h, "carol-throw");
        PocketStorage s = PocketData.of(h.getLevel().getServer(), p.getUUID());
        s.insert(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW), 20);
        long before = count(s, net.minecraft.world.item.Items.ARROW);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW));
        int thrown = PocketPowers.throwFrom(p);
        var arrows = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.projectile.Arrow.class, p.getBoundingBox().inflate(6));
        int flying = arrows.size();
        arrows.forEach(net.minecraft.world.entity.Entity::discard);
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        check(thrown == 8 && flying >= 8, "Arrows were not thrown as arrows: thrown " + thrown + ", flying " + flying);
        check(count(s, net.minecraft.world.item.Items.ARROW) == before - 8, "The pocket did not hold that many fewer");
        h.succeed();
    }
}
