package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;

public final class AncestralBlocks {
    public static boolean ancestral(BlockState s){return s.is(ModFlora.ANCESTRAL_WOOD.get())||s.is(ModFlora.ANCESTRAL_ROOT.get())||s.is(ModFlora.ANCESTRAL_LEAVES.get())||s.is(ModFlora.ANCESTRAL_HEART.get());}
    public static boolean owns(BlockGetter world,BlockPos pos,Player player){
        if(world instanceof ServerLevel level){
            var builder=AncestralLandData.get(level).author(pos);if(builder!=null)return builder.equals(player.getUUID());
            var tree=ColossalTrees.get(level).at(pos);return tree!=null&&tree.owner.equals(player.getUUID());
        }
        // Client mining speed is synchronized by the authority ownership packet.
        return io.github.miguellopesdel.rangi.client.AncestralClientState.owns(pos,player.getUUID());
    }
    /** Whether the tree's light is on: its wood, roots and leaves then shine at full strength. */
    public static final BooleanProperty LIT=BlockStateProperties.LIT;
    /** The same block, lit or not as its tree chose. */
    public static BlockState lit(BlockState state,boolean on){return state.hasProperty(LIT)?state.setValue(LIT,on):state;}
    /** Wood that only the tree's owner can walk through (its way in): solid bark to everyone else. */
    public static final BooleanProperty SCAR=BooleanProperty.create("scar");
    public static final BooleanProperty PASSAGE=BooleanProperty.create("passage");
    public static class Wood extends Block {
        private final boolean root;
        public Wood(boolean root){
            super(BlockBehaviour.Properties.copy(net.minecraft.world.level.block.Blocks.OAK_WOOD).strength(80,3_600_000).noLootTable().lightLevel(s->s.getValue(LIT)?15:3).pushReaction(PushReaction.BLOCK)
                    .isSuffocating((s,l,p)->!s.getValue(PASSAGE)).isViewBlocking((s,l,p)->!s.getValue(PASSAGE)));
            this.root=root;registerDefaultState(stateDefinition.any().setValue(LIT,false).setValue(PASSAGE,false).setValue(SCAR,false));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(LIT,PASSAGE,SCAR);}
        @Override public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){
            if(state.getValue(PASSAGE)&&context instanceof net.minecraft.world.phys.shapes.EntityCollisionContext entity&&entity.getEntity() instanceof Player player&&owns(level,pos,player))
                return net.minecraft.world.phys.shapes.Shapes.empty();
            return super.getCollisionShape(state,level,pos,context);
        }
        @Override public float getDestroyProgress(BlockState state,Player player,BlockGetter level,BlockPos pos){
            if(owns(level,pos,player))return player.getDestroySpeed(state)/2F/30F;
            double resistance=1;
            if(level instanceof ServerLevel server){var tree=ColossalTrees.get(server).at(pos);if(tree!=null)resistance=AncestralConsciousness.hardness(tree,pos);}
            else resistance=io.github.miguellopesdel.rangi.client.AncestralClientState.hardness(pos);
            return super.getDestroyProgress(state,player,level,pos)/(float)resistance;
        }
        @Override public void playerDestroy(Level level,Player player,BlockPos pos,BlockState state,BlockEntity entity,ItemStack tool){
            if(!root&&!level.isClientSide)popResource(level,pos,new ItemStack(ModFlora.ANCESTRAL_WOOD_ITEM.get()));
            player.causeFoodExhaustion(.005F);
        }
    }
    /** The crown's leaves: plain foliage that can shine with the rest of the tree. */
    public static class Leaves extends Block {
        // Opaque on purpose: a crown this size drawn as see-through leaves (every inner face kept) is
        // millions of faces; solid foliage hides what is inside it, as stone does.
        public Leaves(){super(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.PLANT).strength(60,3_600_000)
                .sound(net.minecraft.world.level.block.SoundType.GRASS).noLootTable().lightLevel(s->s.getValue(LIT)?15:0));registerDefaultState(stateDefinition.any().setValue(LIT,false));}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(LIT);}
    }
    /** A mega fruit hanging under the crown: 0 golden apple, 1 primordial fruit, 2 world nectar. Its owner picks the tree's harvest from it. */
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty KIND=net.minecraft.world.level.block.state.properties.IntegerProperty.create("kind",0,2);
    public static class Fruit extends Block {
        public Fruit(){super(BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.GOLD).strength(60,3_600_000)
                .sound(net.minecraft.world.level.block.SoundType.SHROOMLIGHT).noLootTable().lightLevel(s->12));registerDefaultState(stateDefinition.any().setValue(KIND,0));}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(KIND);}
        @Override public net.minecraft.world.InteractionResult use(BlockState state,Level level,BlockPos pos,Player player,net.minecraft.world.InteractionHand hand,net.minecraft.world.phys.BlockHitResult hit){
            if(player instanceof net.minecraft.server.level.ServerPlayer server){
                var tree=ColossalTrees.get(server.serverLevel()).at(pos);
                if(tree!=null&&tree.owner.equals(player.getUUID())){AncestralManagement.harvest(server,tree);AncestralEcology.fruits(server.serverLevel(),tree);ColossalTrees.get(server.serverLevel()).setDirty();}
            }
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
    private AncestralBlocks(){}
}
