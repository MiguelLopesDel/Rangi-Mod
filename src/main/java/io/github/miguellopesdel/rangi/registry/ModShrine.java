package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.shrine.BlackHeartBlock;
import io.github.miguellopesdel.rangi.shrine.BlackHeartBlockEntity;
import io.github.miguellopesdel.rangi.shrine.BlackSoulFragmentItem;
import io.github.miguellopesdel.rangi.shrine.ShrinePiece;
import io.github.miguellopesdel.rangi.shrine.ShrineStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** The Black Heart shrine: its structure, the heart on its altar and the fragments that lead to it. */
public final class ModShrine {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Rangi.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, Rangi.MOD_ID);
    public static final DeferredRegister<StructureType<?>> STRUCTURE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, Rangi.MOD_ID);
    public static final DeferredRegister<StructurePieceType> PIECES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, Rangi.MOD_ID);

    public static final RegistryObject<Block> BLACK_HEART = BLOCKS.register("black_heart",
            () -> new BlackHeartBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(-1.0F, 3_600_000.0F) // cannot be broken: only taken
                    .lightLevel(s -> 9)
                    .noOcclusion()
                    .noLootTable()
                    .pushReaction(PushReaction.BLOCK)));

    public static final RegistryObject<BlockEntityType<BlackHeartBlockEntity>> BLACK_HEART_ENTITY = BLOCK_ENTITIES.register("black_heart",
            () -> BlockEntityType.Builder.of(BlackHeartBlockEntity::new, BLACK_HEART.get()).build(null));

    public static final RegistryObject<Item> BLACK_SOUL_FRAGMENT = ITEMS.register("black_soul_fragment",
            () -> new BlackSoulFragmentItem(new Item.Properties().rarity(Rarity.RARE)));

    public static final RegistryObject<StructureType<ShrineStructure>> SHRINE = STRUCTURE_TYPES.register("black_heart_shrine",
            () -> () -> ShrineStructure.CODEC);

    public static final RegistryObject<StructurePieceType> SHRINE_PIECE = PIECES.register("black_heart_shrine",
            () -> (StructurePieceType.ContextlessType) ShrinePiece::new);

    /** data/rangi/worldgen/structure_set/black_heart_shrine.json */
    public static final ResourceKey<StructureSet> SHRINE_SET = ResourceKey.create(Registries.STRUCTURE_SET, Rangi.id("black_heart_shrine"));

    private ModShrine() {
    }
}
