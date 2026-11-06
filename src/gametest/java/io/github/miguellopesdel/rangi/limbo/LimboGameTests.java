package io.github.miguellopesdel.rangi.limbo;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class LimboGameTests {
    private static int sequence;
    private record Fixture(ServerLevel level,LimboRealmData data,FakePlayer owner,FakePlayer visitor,BlockPos pos) { }
    private static Fixture fixture(GameTestHelper helper) {
        ServerLevel level=helper.getLevel().getServer().getLevel(ModWorldgen.LIMBO);
        if(level==null)throw new AssertionError("Limbo is missing");
        var data=LimboRealmData.get(level.getServer());data.regions.clear();data.blueprints.clear();data.original="";LimboBlueprints.reset();
        FakePlayer owner=FakePlayerFactory.get(level,new GameProfile(UUID.nameUUIDFromBytes("limbo-owner-test".getBytes()),"alice"));
        FakePlayer visitor=FakePlayerFactory.get(level,new GameProfile(UUID.nameUUIDFromBytes("limbo-visitor-test".getBytes()),"bob"));
        data.owner=owner.getUUID();data.ownerName="alice";owner.getInventory().clearContent();visitor.getInventory().clearContent();
        owner.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos pos=new BlockPos(6000+(sequence++)*128,65,6000);
        data.regions.add(new LimboRealmData.Region("main","Test",pos.offset(-2,-2,-2),pos.offset(8,8,8),false,false));
        // The GameTest world persists between runs: wipe what an earlier run left in this cell.
        for(BlockPos p:BlockPos.betweenClosed(pos.offset(-2,-2,-2),pos.offset(45,10,10)))
            if(!level.getBlockState(p).isAir())LimboProtection.internal(()->level.setBlock(p,Blocks.AIR.defaultBlockState(),2|16));
        return new Fixture(level,data,owner,visitor,pos);
    }
    private static void set(Fixture f,BlockPos pos,net.minecraft.world.level.block.state.BlockState state){LimboProtection.internal(()->f.level.setBlock(pos,state,2|16));}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void drain(FakePlayer player) throws Exception {
        var field=LimboBlueprints.class.getDeclaredField("job");field.setAccessible(true);Object job=field.get(null);
        if(job==null)throw new AssertionError("No operation queued");
        var step=job.getClass().getDeclaredMethod("step",net.minecraft.server.level.ServerPlayer.class);step.setAccessible(true);
        try {for(int i=0;i<2000;i++)if((boolean)step.invoke(job,player)){LimboBlueprints.reset();return;}}
        catch(InvocationTargetException e){LimboBlueprints.reset();if(e.getCause() instanceof Exception x)throw x;throw new AssertionError(e.getCause());}
        throw new AssertionError("Operation did not finish");
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void visitorOwnerAndDirectChunkWrites(GameTestHelper h) {
        var f=fixture(h);set(f,f.pos,Blocks.STONE.defaultBlockState());
        LimboProtection.push(f.visitor);
        try {
            check(!f.level.setBlock(f.pos,Blocks.AIR.defaultBlockState(),3),"Guest Level.setBlock bypassed protection");
            check(f.level.getChunkAt(f.pos).setBlockState(f.pos,Blocks.AIR.defaultBlockState(),false)==null,"Guest direct chunk write bypassed protection");
        }finally{LimboProtection.pop();}
        check(!f.visitor.gameMode.destroyBlock(f.pos),"Guest game mode broke protected block");
        check(f.level.getBlockState(f.pos).is(Blocks.STONE),"Guest changed the block");
        check(f.owner.gameMode.destroyBlock(f.pos),"Owner game mode could not break a protected block");
        check(f.level.getBlockState(f.pos).isAir(),"Owner mutation did not persist");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void entityTickAndExplosionRespectTheToggle(GameTestHelper h) {
        var f=fixture(h);set(f,f.pos,Blocks.STONE.defaultBlockState());Creeper mob=EntityType.CREEPER.create(f.level);
        check(mob!=null,"Creeper missing");mob.moveTo(f.pos.getX()+.5,f.pos.getY()+1,f.pos.getZ()+.5);
        f.level.guardEntityTick(e->f.level.setBlock(f.pos,Blocks.AIR.defaultBlockState(),3),mob);
        check(f.level.getBlockState(f.pos).is(Blocks.STONE),"Entity ticker bypassed region protection");
        f.level.explode(mob,f.pos.getX()+.5,f.pos.getY()+1,f.pos.getZ()+.5,4,Level.ExplosionInteraction.MOB);
        check(f.level.getBlockState(f.pos).is(Blocks.STONE),"Explosion destroyed a protected block");
        f.data.permissions("main",false,true);
        f.level.guardEntityTick(e->f.level.setBlock(f.pos,Blocks.AIR.defaultBlockState(),3),mob);
        check(f.level.getBlockState(f.pos).isAir(),"Owner could not allow entity alterations");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void snapshotDoesNotRewindInventoriesOrCreateFreeBlocks(GameTestHelper h) throws Exception {
        var f=fixture(h);BlockPos chest=f.pos.east();set(f,f.pos,Blocks.STONE.defaultBlockState());set(f,chest,Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity)f.level.getBlockEntity(chest)).setItem(0,new ItemStack(Items.DIAMOND));
        LimboBlueprints.capture(f.owner,"Inventory regression",f.pos,chest,true,false);drain(f.owner);
        var save=f.data.blueprints.get(0);
        ((ChestBlockEntity)f.level.getBlockEntity(chest)).removeItemNoUpdate(0);f.owner.getInventory().add(new ItemStack(Items.DIAMOND));
        set(f,f.pos,Blocks.AIR.defaultBlockState());f.owner.getInventory().add(new ItemStack(Items.STONE));
        LimboBlueprints.restore(f.owner,save.id(),BlockPos.ZERO);drain(f.owner);
        check(f.level.getBlockState(f.pos).is(Blocks.STONE),"Paid restoration failed");
        check(((ChestBlockEntity)f.level.getBlockEntity(chest)).isEmpty(),"Snapshot duplicated chest contents");
        check(LimboBlueprints.available(f.owner,Items.DIAMOND)==1,"Player inventory was rewound");
        check(LimboBlueprints.available(f.owner,Items.STONE)==0,"Construction did not consume material");
        set(f,f.pos,Blocks.AIR.defaultBlockState());LimboBlueprints.restore(f.owner,save.id(),BlockPos.ZERO);
        boolean refused=false;try{drain(f.owner);}catch(IllegalArgumentException expected){refused=true;}
        check(refused&&f.level.getBlockState(f.pos).isAir(),"Restoration created a free block");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void unalignedPastePaysForDoubleSlabsAndPreservesOutsideSelection(GameTestHelper h) throws Exception {
        var f=fixture(h);set(f,f.pos,Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.DOUBLE));
        LimboBlueprints.capture(f.owner,"Slab regression",f.pos,f.pos,false,false);drain(f.owner);
        BlockPos target=f.pos.offset(37,3,5);set(f,target.east(),Blocks.GOLD_BLOCK.defaultBlockState());
        f.owner.getInventory().add(new ItemStack(Items.STONE_SLAB,2));LimboBlueprints.restore(f.owner,f.data.blueprints.get(0).id(),target);drain(f.owner);
        check(f.level.getBlockState(target).getValue(SlabBlock.TYPE)==SlabType.DOUBLE,"Unaligned paste lost slab state");
        check(LimboBlueprints.available(f.owner,Items.STONE_SLAB)==0,"Double slab undercharged material");
        check(f.level.getBlockState(target.east()).is(Blocks.GOLD_BLOCK),"Paste wrote outside the selection");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void occupiedContainerCannotBeDestroyedByRestore(GameTestHelper h) throws Exception {
        var f=fixture(h);set(f,f.pos,Blocks.STONE.defaultBlockState());LimboBlueprints.capture(f.owner,"Container guard",f.pos,f.pos,true,false);drain(f.owner);
        set(f,f.pos,Blocks.CHEST.defaultBlockState());((ChestBlockEntity)f.level.getBlockEntity(f.pos)).setItem(0,new ItemStack(Items.EMERALD,7));
        f.owner.getInventory().add(new ItemStack(Items.STONE));LimboBlueprints.restore(f.owner,f.data.blueprints.get(0).id(),BlockPos.ZERO);
        boolean refused=false;try{drain(f.owner);}catch(IllegalArgumentException expected){refused=true;}
        check(refused,"Occupied container was overwritten");check(f.level.getBlockState(f.pos).is(Blocks.CHEST),"Chest removed before validation");
        check(((ChestBlockEntity)f.level.getBlockEntity(f.pos)).getItem(0).getCount()==7,"Container contents changed");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void twoPartBlocksPayOnceAndItemlessBlocksAreSkipped(GameTestHelper h) throws Exception {
        var f=fixture(h);BlockPos door=f.pos,bed=f.pos.offset(2,0,0),water=f.pos.offset(4,0,0);
        var lower=Blocks.OAK_DOOR.defaultBlockState();
        set(f,door,lower);set(f,door.above(),lower.setValue(net.minecraft.world.level.block.DoorBlock.HALF,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        var foot=Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.SOUTH);
        set(f,bed,foot);set(f,bed.south(),foot.setValue(net.minecraft.world.level.block.BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD));
        set(f,water,Blocks.WATER.defaultBlockState());
        LimboBlueprints.capture(f.owner,"Two-part regression",door,water.above().south(),true,false);drain(f.owner);
        for(BlockPos p:List.of(door,door.above(),bed,bed.south(),water))set(f,p,Blocks.AIR.defaultBlockState());
        f.owner.getInventory().add(new ItemStack(Items.OAK_DOOR));f.owner.getInventory().add(new ItemStack(Items.RED_BED));
        LimboBlueprints.restore(f.owner,f.data.blueprints.get(0).id(),BlockPos.ZERO);drain(f.owner);
        check(f.level.getBlockState(door.above()).is(Blocks.OAK_DOOR)&&f.level.getBlockState(bed.south()).is(Blocks.RED_BED),"Two-part blocks were not restored");
        check(LimboBlueprints.available(f.owner,Items.OAK_DOOR)==0&&LimboBlueprints.available(f.owner,Items.RED_BED)==0,"Two-part blocks were not paid");
        check(f.level.getBlockState(water).isAir(),"Survival restore created water for free");h.succeed();
    }
    @GameTest(template="limbo_test_empty",timeoutTicks=200)
    public static void islandsAreGeneratedAndRetrofitNeverOverwritesBuildings(GameTestHelper h) {
        var f=fixture(h);long[] home=LimboData.get(f.level.getServer()).home();BlockPos anchor=LimboArchitecture.islandAnchor(home,0);
        int[] blocks={0};LimboArchitecture.column(anchor.getX(),anchor.getZ(),LimboData.origins(),(y,state)->{if(!state.isAir())blocks[0]++;});
        check(blocks[0]>20,"No nearby floating island was generated");
        BlockPos test=anchor.offset(0,0,0);set(f,test,Blocks.DIAMOND_BLOCK.defaultBlockState());LimboIslands.prepareAt(f.level,test);
        check(f.level.getBlockState(test).is(Blocks.DIAMOND_BLOCK),"Retrofit overwrote an existing build");h.succeed();
    }
}
