package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.pocket.PocketData;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

/**
 * All of one kind of thing a crushed mountain gave, in one bundle, however much it is (millions, as a
 * mountain gives): no world could hold it as items lying about, nor any inventory. Used, it fills the
 * inventory with as much as fits (crouching, on a container: that container); with the bag's power, all of it
 * goes into the bag, as it does at once when the bundle is picked up.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class CrushedBundle extends Item {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);
    public static final RegistryObject<Item> BUNDLE = ITEMS.register("crushed_bundle",
            () -> new CrushedBundle(new Item.Properties().stacksTo(1)));
    private static final String CONTENT = "Content", AMOUNT = "Amount";

    public CrushedBundle(Properties properties) {
        super(properties);
    }

    /** A bundle of so much of a kind (what is in it as one of it). */
    public static ItemStack of(ItemStack kind, long amount) {
        ItemStack bundle = new ItemStack(BUNDLE.get());
        CompoundTag tag = bundle.getOrCreateTag();
        tag.put(CONTENT, kind.copyWithCount(1).save(new CompoundTag()));
        tag.putLong(AMOUNT, amount);
        return bundle;
    }

    public static ItemStack content(ItemStack bundle) {
        CompoundTag tag = bundle.getTag();
        return tag == null ? ItemStack.EMPTY : ItemStack.of(tag.getCompound(CONTENT));
    }

    public static long amount(ItemStack bundle) {
        CompoundTag tag = bundle.getTag();
        return tag == null ? 0 : tag.getLong(AMOUNT);
    }

    private static void left(ItemStack bundle, long amount) {
        if (amount <= 0) bundle.shrink(1);
        else bundle.getOrCreateTag().putLong(AMOUNT, amount);
    }

    static String number(long n) {
        return NumberFormat.getIntegerInstance().format(n);
    }

    @Override
    public Component getName(ItemStack stack) {
        ItemStack kind = content(stack);
        return kind.isEmpty() ? super.getName(stack)
                : Component.translatable("item.rangi.crushed_bundle.of", kind.getHoverName(), number(amount(stack)));
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.rangi.crushed_bundle.desc").withStyle(ChatFormatting.GRAY));
    }

    /** All of it into its owner's bag, if they have the power for it; how much went. */
    private static long intoBag(ServerPlayer player, ItemStack bundle) {
        ItemStack kind = content(bundle);
        long amount = amount(bundle);
        if (kind.isEmpty() || amount <= 0 || !RangiPowers.can(player, RangiAbility.POCKET)) return 0;
        long taken = PocketData.of(player.server, player.getUUID()).insert(kind, amount);
        left(bundle, amount - taken);
        return taken;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack bundle = player.getItemInHand(hand);
        if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(bundle);
        ItemStack kind = content(bundle);
        long amount = amount(bundle);
        if (kind.isEmpty() || amount <= 0) return InteractionResultHolder.fail(bundle);
        long bagged = intoBag(sp, bundle);
        if (bagged > 0) {
            sp.displayClientMessage(Component.translatable("rangi.bundle.bagged", number(bagged), kind.getHoverName()), true);
            level.playSound(null, sp.blockPosition(), SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.PLAYERS, 0.8F, 0.8F);
            return InteractionResultHolder.success(bundle);
        }
        // as much as the inventory holds, a stack at a time
        long moved = 0;
        int size = Math.max(1, kind.getMaxStackSize());
        while (amount - moved > 0) {
            int n = (int) Math.min(size, amount - moved);
            // (not Inventory.add: in creative it voids what does not fit and says it went in, emptying the bundle)
            ItemStack some = ItemHandlerHelper.insertItemStacked(
                    new net.minecraftforge.items.wrapper.PlayerMainInvWrapper(sp.getInventory()), kind.copyWithCount(n), false);
            moved += n - some.getCount();
            if (!some.isEmpty()) break;
        }
        if (moved == 0) {
            sp.displayClientMessage(Component.translatable("rangi.bundle.full").withStyle(ChatFormatting.GRAY), true);
            return InteractionResultHolder.fail(bundle);
        }
        left(bundle, amount - moved);
        sp.displayClientMessage(Component.translatable("rangi.bundle.taken", number(moved), kind.getHoverName(), number(amount - moved)), true);
        level.playSound(null, sp.blockPosition(), SoundEvents.BUNDLE_REMOVE_ONE, SoundSource.PLAYERS, 0.8F, 0.9F);
        return InteractionResultHolder.success(bundle.isEmpty() ? ItemStack.EMPTY : bundle);
    }

    /** Crouching, on a container: into it, as much as it holds. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()) return InteractionResult.PASS;
        var entity = context.getLevel().getBlockEntity(context.getClickedPos());
        if (entity == null) return InteractionResult.PASS;
        var handler = entity.getCapability(ForgeCapabilities.ITEM_HANDLER, context.getClickedFace()).resolve().orElse(null);
        if (handler == null) return InteractionResult.PASS;
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        ItemStack bundle = context.getItemInHand();
        ItemStack kind = content(bundle);
        long amount = amount(bundle), moved = 0;
        int size = Math.max(1, kind.getMaxStackSize());
        while (!kind.isEmpty() && amount - moved > 0) {
            int n = (int) Math.min(size, amount - moved);
            ItemStack rest = ItemHandlerHelper.insertItemStacked(handler, kind.copyWithCount(n), false);
            moved += n - rest.getCount();
            if (!rest.isEmpty()) break;
        }
        if (moved > 0) {
            left(bundle, amount - moved);
            player.displayClientMessage(Component.translatable("rangi.bundle.stored", number(moved), kind.getHoverName(), number(amount - moved)), true);
        }
        return InteractionResult.CONSUME;
    }

    /** Picked up by someone with the bag: into the bag at once. */
    @SubscribeEvent
    public static void picked(EntityItemPickupEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack bundle = event.getItem().getItem();
        if (!bundle.is(BUNDLE.get())) return;
        ItemStack kind = content(bundle);
        long bagged = intoBag(player, bundle);
        if (bagged <= 0) return;
        player.displayClientMessage(Component.translatable("rangi.bundle.bagged", number(bagged), kind.getHoverName()), true);
        if (bundle.isEmpty()) {
            player.take(event.getItem(), 1);
            event.getItem().discard();
            event.setCanceled(true);
        } else event.getItem().setItem(bundle);
    }
}
