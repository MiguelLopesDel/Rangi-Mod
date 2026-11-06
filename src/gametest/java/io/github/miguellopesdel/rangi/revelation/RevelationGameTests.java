package io.github.miguellopesdel.rangi.revelation;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class RevelationGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer seer(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, true);
        p.getInventory().clearContent();
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return p;
    }

    private static int count(Player p, Item item) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(item)) n += s.getCount();
        return n;
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void theSwitchLetsALeftClickBreakAnything(GameTestHelper h) {
        FakePlayer p = seer(h, "seer_switch");
        BlockPos pos = new BlockPos(3, 2, 3), abs = h.absolutePos(pos);
        h.setBlock(pos, Blocks.BEDROCK);
        var click = new net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(p, abs, net.minecraft.core.Direction.UP,
                net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(click);
        h.assertBlockPresent(Blocks.BEDROCK, pos); // off: nothing special
        Revelation.toggleBreaker(p);
        var again = new net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock(p, abs, net.minecraft.core.Direction.UP,
                net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(again);
        h.assertBlockPresent(Blocks.AIR, pos);
        check(again.isCanceled(), "Ordinary digging was not stopped");
        boolean dropped = !h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(abs).inflate(1.5), e -> e.getItem().is(Items.BEDROCK)).isEmpty();
        check(dropped, "Bedrock did not drop where it stood");
        Revelation.toggleBreaker(p);
        check(!Revelation.breaker(p), "The switch did not turn off");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void aVeinComesWholeAndAlone(GameTestHelper h) {
        FakePlayer p = seer(h, "seer_vein");
        h.setBlock(new BlockPos(3, 2, 3), Blocks.GOLD_BLOCK);
        h.setBlock(new BlockPos(4, 2, 3), Blocks.GOLD_BLOCK);
        h.setBlock(new BlockPos(5, 3, 4), Blocks.GOLD_BLOCK); // touches only by a corner
        h.setBlock(new BlockPos(7, 2, 3), Blocks.GOLD_BLOCK); // apart from the vein
        h.setBlock(new BlockPos(3, 3, 3), Blocks.STONE);
        Mining.vein(p, h.absolutePos(new BlockPos(3, 2, 3)));
        h.assertBlockPresent(Blocks.AIR, new BlockPos(4, 2, 3));
        h.assertBlockPresent(Blocks.AIR, new BlockPos(5, 3, 4));
        h.assertBlockPresent(Blocks.GOLD_BLOCK, new BlockPos(7, 2, 3));
        h.assertBlockPresent(Blocks.STONE, new BlockPos(3, 3, 3));
        check(count(p, Items.GOLD_BLOCK) == 3, "The vein's blocks did not all come to the inventory");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void pullBringsEveryBlockOfTheKind(GameTestHelper h) {
        FakePlayer p = seer(h, "seer_pull");
        h.setBlock(new BlockPos(2, 2, 6), Blocks.EMERALD_BLOCK);
        h.setBlock(new BlockPos(6, 3, 2), Blocks.EMERALD_BLOCK);
        h.setBlock(new BlockPos(6, 2, 6), Blocks.IRON_BLOCK);
        Mining.pull(p, Blocks.EMERALD_BLOCK);
        h.assertBlockPresent(Blocks.AIR, new BlockPos(2, 2, 6));
        h.assertBlockPresent(Blocks.AIR, new BlockPos(6, 3, 2));
        h.assertBlockPresent(Blocks.IRON_BLOCK, new BlockPos(6, 2, 6));
        check(count(p, Items.EMERALD_BLOCK) == 2, "Pulled blocks did not reach the inventory");
        // the search is a column: a small radius still reaches far above or below
        BlockPos high = h.absolutePos(new BlockPos(2, 2, 2)).above(40);
        h.getLevel().setBlockAndUpdate(high, Blocks.LAPIS_BLOCK.defaultBlockState());
        boolean found = Mining.scan(h.getLevel(), p.blockPosition(), 4, 16, s -> s.is(Blocks.LAPIS_BLOCK)).contains(high);
        h.getLevel().setBlockAndUpdate(high, Blocks.AIR.defaultBlockState());
        check(found, "A block 40 above, inside the radius, was not found");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void aChestBringsItsContents(GameTestHelper h) {
        FakePlayer p = seer(h, "seer_chest");
        BlockPos pos = new BlockPos(3, 2, 3);
        h.setBlock(pos, Blocks.CHEST);
        if (h.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
            // a shulker box kept in the chest, with diamonds of its own
            ItemStack box = new ItemStack(Items.SHULKER_BOX);
            net.minecraft.nbt.ListTag items = new net.minecraft.nbt.ListTag();
            net.minecraft.nbt.CompoundTag slot = new ItemStack(Items.DIAMOND, 7).save(new net.minecraft.nbt.CompoundTag());
            slot.putByte("Slot", (byte) 0);
            items.add(slot);
            box.getOrCreateTagElement("BlockEntityTag").put("Items", items);
            chest.setItem(1, box);
            check(Finder.count(chest, Items.DIAMOND) == 12, "Container search counted " + Finder.count(chest, Items.DIAMOND) + " diamonds, not 12");
            chest.setItem(1, ItemStack.EMPTY);
        }
        Mining.breakAny(p, h.absolutePos(pos));
        check(count(p, Items.DIAMOND) == 5, "The chest's contents were lost");
        check(count(p, Items.CHEST) == 1, "The chest itself was lost");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void itemsAreTracedToTheirSources(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var sources = Seeker.sources(server, Items.DIAMOND);
        check(sources.blocks().contains(Blocks.DIAMOND_ORE), "Diamond ore is not a source of diamonds");
        check(!sources.structures().isEmpty(), "No structure chest holds diamonds");
        check(Seeker.sources(server, Items.ROTTEN_FLESH).mobs().contains(EntityType.ZOMBIE), "Zombies do not drop rotten flesh");
        check(Seeker.sources(server, Items.WHITE_WOOL).mobs().contains(EntityType.SHEEP), "Sheep colour tables are not traced");
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 40)
    public static void chestTablesNameTheirStructures(GameTestHelper h) {
        var registry = h.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE);
        check(Seeker.structuresForChest(new ResourceLocation("chests/nether_bridge"), registry).stream()
                .anyMatch(s -> s.is(new ResourceLocation("fortress"))), "Nether bridge chests are not the fortress's");
        check(Seeker.structuresForChest(new ResourceLocation("chests/village/village_weaponsmith"), registry).stream()
                .allMatch(s -> s.unwrapKey().orElseThrow().location().getPath().startsWith("village_")), "Village chests went elsewhere");
        check(!Seeker.structuresForChest(new ResourceLocation("chests/village/village_weaponsmith"), registry).isEmpty(), "Village chests found no village");
        check(Seeker.structuresForChest(new ResourceLocation("chests/simple_dungeon"), registry).isEmpty(), "Dungeons are features, not structures");
        // and the catalog the search screen opens with
        var catalog = Seeker.catalog(h.getLevel().getServer());
        // none of this mod's own structures; only the places of the hyperversal space, sought like structures
        check(catalog.structures().stream().noneMatch(id -> id.getNamespace().equals("rangi")
                && io.github.miguellopesdel.rangi.beyond.BeyondAtlas.seekKind(id) == null), "A Rangi structure is listed");
        for (var kind : io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind.values()) {
            check(catalog.structures().contains(io.github.miguellopesdel.rangi.beyond.BeyondAtlas.seekId(kind)), "The space's " + kind.id() + " cannot be sought");
        }
        check(catalog.structures().contains(new ResourceLocation("stronghold")), "The stronghold is missing");
        check(catalog.naturalMobs().contains(new ResourceLocation("zombie")), "Zombies are not known to be born");
        check(catalog.droppedItems().contains(new ResourceLocation("diamond")), "Diamonds have no known source");
        check(!Seeker.valid(h.getLevel().getServer(), Revelation.Kind.MOB, new ResourceLocation("arrow")), "An arrow passed for a creature");
        h.succeed();
    }

}
