package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.germination.ColossalTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.registries.*;

/** Conjured growth has no loot; only a nourished ancestral tree produces food. */
public final class ModFlora {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Rangi.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);
    public static final RegistryObject<Block> ANCESTRAL_WOOD=BLOCKS.register("ancestral_wood",()->new io.github.miguellopesdel.rangi.germination.AncestralBlocks.Wood(false));
    public static final RegistryObject<Block> ANCESTRAL_ROOT=BLOCKS.register("ancestral_root",()->new io.github.miguellopesdel.rangi.germination.AncestralBlocks.Wood(true));
    public static final RegistryObject<Block> ANCESTRAL_LEAVES=BLOCKS.register("ancestral_leaves",io.github.miguellopesdel.rangi.germination.AncestralBlocks.Leaves::new);
    public static final RegistryObject<Block> ANCESTRAL_FRUIT=BLOCKS.register("ancestral_fruit",io.github.miguellopesdel.rangi.germination.AncestralBlocks.Fruit::new);
    public static final RegistryObject<Item> ANCESTRAL_WOOD_ITEM=ITEMS.register("ancestral_wood",()->new BlockItem(ANCESTRAL_WOOD.get(),new Item.Properties().rarity(Rarity.EPIC)));
    public static final RegistryObject<Block> LIVING_WOOD = BLOCKS.register("living_wood", () -> new Block(
            BlockBehaviour.Properties.copy(Blocks.OAK_WOOD).strength(4).noLootTable().lightLevel(s -> 4)));
    public static final RegistryObject<Block> LIVING_LEAVES = BLOCKS.register("living_leaves", () -> new Block(
            BlockBehaviour.Properties.copy(Blocks.OAK_LEAVES).noLootTable()));
    public static final RegistryObject<Block> LIVING_BLOSSOM = BLOCKS.register("living_blossom", () -> new FlowerBlock(MobEffects.REGENERATION, 6,
            BlockBehaviour.Properties.copy(Blocks.ALLIUM).noLootTable().lightLevel(s -> 6)));
    public static final RegistryObject<Block> ROOT_LADDER = BLOCKS.register("root_ladder", () -> new LadderBlock(
            BlockBehaviour.Properties.copy(Blocks.LADDER).noLootTable()));
    public static final RegistryObject<Block> ANCESTRAL_HEART = BLOCKS.register("ancestral_heart", () -> new Block(
            BlockBehaviour.Properties.copy(Blocks.OAK_WOOD).strength(160,3_600_000).noLootTable().lightLevel(s -> 15)) {
        @Override public float getDestroyProgress(BlockState state,Player player,net.minecraft.world.level.BlockGetter level,BlockPos pos){
            return io.github.miguellopesdel.rangi.germination.AncestralBlocks.owns(level,pos,player)?player.getDestroySpeed(state)/.5F/30F:super.getDestroyProgress(state,player,level,pos);
        }
        @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (player instanceof net.minecraft.server.level.ServerPlayer server) ColossalTrees.harvest(server, pos);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    });
    public static final RegistryObject<Item> PRIMORDIAL_FRUIT = ITEMS.register("primordial_fruit", () -> new Fruit(false));
    public static final RegistryObject<Item> WORLD_NECTAR = ITEMS.register("world_nectar", () -> new Fruit(true));

    private static final class Fruit extends Item {
        private final boolean nectar;
        Fruit(boolean nectar) {
            super(new Item.Properties().rarity(Rarity.EPIC).food(new FoodProperties.Builder().nutrition(20)
                    .saturationMod(2).alwaysEat().build()));
            this.nectar = nectar;
        }
        @Override public boolean isFoil(ItemStack stack) { return true; }
        @Override public void appendHoverText(ItemStack stack, Level level, java.util.List<net.minecraft.network.chat.Component> tooltip, TooltipFlag flag) {
            tooltip.add(net.minecraft.network.chat.Component.translatable(nectar ? "item.rangi.world_nectar.desc" : "item.rangi.primordial_fruit.desc").withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
        }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            ItemStack result = super.finishUsingItem(stack, level, entity);
            if (!level.isClientSide) {
                entity.removeEffect(MobEffects.POISON); entity.removeEffect(MobEffects.WITHER);
                entity.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 1200, nectar ? 5 : 3));
                entity.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 12000, nectar ? 7 : 4));
                entity.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 12000, nectar ? 3 : 2));
                entity.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 12000, nectar ? 9 : 5));
                entity.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 12000));
                entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 12000, 2));
                if (nectar) entity.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 12000, 9));
                entity.heal(entity.getMaxHealth());
            }
            return result;
        }
    }
}
