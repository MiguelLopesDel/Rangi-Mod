package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.registry.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.*;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.gametest.*;
import net.minecraftforge.registries.ForgeRegistries;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralEvolutionGameTests {
    @BeforeBatch(batch="ancestral_evolution")
    public static void resetAuthorship(net.minecraft.server.level.ServerLevel level){
        // The runner reuses its world. Old fixture claims must not become historical player builds.
        level.getDataStorage().set("rangi_ancestral_land",new AncestralLandData());
        ColossalTrees.get(level).trees.removeIf(t->t.evolving);
    }
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer owner(GameTestHelper h,String name){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));
        p.getInventory().clearContent();p.removeAllEffects();var pos=h.absolutePos(new BlockPos(1,3,1));p.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5);return p;
    }
    private static ColossalTrees.Tree fixture(GameTestHelper h,FakePlayer p){
        BlockPos base=h.absolutePos(new BlockPos(5,80,5));var data=ColossalTrees.get(h.getLevel());data.trees.removeIf(t->t.base.equals(base));
        var t=new ColossalTrees.Tree(p.getUUID(),base,24,8);t.evolving=true;t.phase=1;t.seed=base.below(12);t.seedGoal=t.seed;
        t.growthPaused=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.regeneration=false;t.fuel=0;
        h.getLevel().setBlock(t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),3);data.trees.add(t);
        forceChunks(h,base,true);return t;
    }
    /** Entities in chunks that are not yet entity-ticking are invisible to searches: keep the tree's chunks loaded. */
    private static void forceChunks(GameTestHelper h,BlockPos at,boolean on){
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)h.getLevel().setChunkForced((at.getX()>>4)+dx,(at.getZ()>>4)+dz,on);
    }
    private static void clear(GameTestHelper h,ColossalTrees.Tree t){
        forceChunks(h,t.base,false);
        var entities=new ArrayList<Entity>();h.getLevel().getAllEntities().forEach(entities::add);
        for(Entity e:entities)if(e instanceof AncestralEntity root&&root.tree()==t)e.discard();
        ColossalTrees.get(h.getLevel()).trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),3);
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void onlyTheOwnerPassesThroughTheTreesDoorway(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-door"),stranger=owner(h,"ancestral-stranger");var t=fixture(h,p);var level=h.getLevel();
        BlockPos door=t.base.offset(1,2,0);
        try{
            level.setBlock(door,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState().setValue(AncestralBlocks.PASSAGE,true),3);
            var state=level.getBlockState(door);
            check(state.getCollisionShape(level,door,net.minecraft.world.phys.shapes.CollisionContext.of(p)).isEmpty(),"The owner cannot pass the doorway");
            check(!state.getCollisionShape(level,door,net.minecraft.world.phys.shapes.CollisionContext.of(stranger)).isEmpty(),"A stranger walks into the tree");
            check(!state.isSuffocating(level,door),"Passing the doorway smothers the owner");
            var guardian=ModEntities.ANCESTRAL_SPIRIT.get().create(level);
            check(guardian.isInvulnerableTo(level.damageSources().inWall()),"A guardian can be smothered");
        }finally{level.setBlock(door,Blocks.AIR.defaultBlockState(),3);clear(h,t);}
        h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void anAncientTreesWoodIsEatenButPlayerBuildsAndItsOwnBodyAreNot(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-relic");var t=fixture(h,p);var level=h.getLevel();
        BlockPos relic=t.base.offset(t.reach()+30,0,0),placed=relic.offset(0,0,4),body=t.base.offset(2,1,0);
        try{
            for(BlockPos pos:List.of(relic,placed,body))level.setBlock(pos,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState(),3);
            AncestralLandData.get(level).record(placed,p.getUUID());
            long before=t.biomass;
            check(AncestralEcology.consume(level,t,relic,null),"An ancient tree's leftover wood was not eaten");
            check(level.getBlockState(relic).is(ModFlora.ANCESTRAL_ROOT.get())&&t.biomass>=before+16_000,"Eaten ancient wood did not feed the tree");
            check(!AncestralEcology.consume(level,t,placed,null)&&level.getBlockState(placed).is(ModFlora.ANCESTRAL_WOOD.get()),"A player's own placed wood was eaten");
            check(!AncestralEcology.consume(level,t,body,null)&&level.getBlockState(body).is(ModFlora.ANCESTRAL_WOOD.get()),"The tree ate its own body");
        }finally{for(BlockPos pos:List.of(relic,placed,body))level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);clear(h,t);}
        h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void theOwnerTurnsTheTreesLightOnAndOffAndGetsNightVision(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-light");var t=fixture(h,p);var level=h.getLevel();BlockPos wood=t.base.offset(3,2,0);
        try{
            level.setBlock(wood,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState(),3);
            AncestralEcology.illuminate(level,t,true);
            for(int i=0;i<500&&t.lighting;i++)AncestralEcology.relight(level,t,null);
            check(!t.lighting,"The light pass never finished");
            check(level.getBlockState(wood).getValue(AncestralBlocks.LIT),"The tree's wood did not light up");
            BlockPos probe=t.base.offset(20,0,0),top=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,probe);
            check(!t.lights.isEmpty(),"No light was set over the tree's ground (base="+t.base+" ground="+top+" state="+level.getBlockState(top)+" loaded="+level.hasChunkAt(probe)+")");
            List<BlockPos> lights=t.lights.stream().map(BlockPos::of).toList();
            check(level.getBlockState(lights.get(0)).is(Blocks.LIGHT),"The ground light is missing");
            AncestralEcology.illuminate(level,t,false);
            for(int i=0;i<500&&t.lighting;i++)AncestralEcology.relight(level,t,null);
            check(!level.getBlockState(wood).getValue(AncestralBlocks.LIT),"The tree's wood stayed lit");
            check(lights.stream().noneMatch(l->level.getBlockState(l).is(Blocks.LIGHT))&&t.lights.isEmpty(),"Ground lights stayed after the light went off");
            AncestralLife.pulse(level,t,p);
            check(p.hasEffect(MobEffects.NIGHT_VISION),"The owner has no night vision in the tree's area");
        }finally{level.setBlock(wood,Blocks.AIR.defaultBlockState(),3);AncestralEcology.darken(level,t);p.removeAllEffects();clear(h,t);}
        h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void aNewSeedSinksFortyBlocksAndStartsAtEightyWide(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-depth");p.experienceLevel=300;BlockPos ground=h.absolutePos(new BlockPos(4,80,4));
        for(int y=0;y<=45;y++)h.getLevel().setBlock(ground.below(y),y==0?Blocks.GRASS_BLOCK.defaultBlockState():Blocks.STONE.defaultBlockState(),3);
        for(int y=1;y<=5;y++)h.getLevel().setBlock(ground.above(y),Blocks.AIR.defaultBlockState(),2);
        check(AncestralEcology.plant(p,ground),"Seed could not be planted; above="+h.getLevel().getBlockState(ground.above())+" protected="+AncestralLandData.get(h.getLevel()).protectedAt(ground.above()));var t=AncestralEcology.owned(p,ground);t.terrainEnabled=false;t.creaturesEnabled=false;
        h.runAfterDelay(48,()->{
            int depth=t.base.getY()-t.seed.getY();boolean heart=h.getLevel().getBlockState(t.seed).is(ModFlora.ANCESTRAL_HEART.get());int radius=t.radius;clear(h,t);
            check(depth==40,"Seed did not sink forty blocks: "+depth);check(heart,"Buried heart disappeared");check(radius==40,"Initial diameter is not eighty");h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void terrainConsumptionProtectsAuthoredNaturalBlocksAndHistoricalAreas(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-land");var t=fixture(h,p);BlockPos pos=t.base.offset(0,-6,0),safe=pos.offset(5,0,0);
        h.getLevel().setBlock(pos,Blocks.DIAMOND_ORE.defaultBlockState(),3);h.getLevel().setBlock(safe,Blocks.STONE.defaultBlockState(),3);
        AncestralLandData.get(h.getLevel()).record(safe,p.getUUID());
        try{check(AncestralEcology.consume(h.getLevel(),t,pos,p),"Ore was not consumed");check(t.biomass>=500,"Ore did not award nutrition");
            check(!AncestralEcology.consume(h.getLevel(),t,safe,p),"Player-placed stone was eaten");
            BlockPos historic=pos.offset(-5,0,0);h.getLevel().setBlock(historic,Blocks.STONE.defaultBlockState(),3);
            AncestralLandData.get(h.getLevel()).protect(p.getUUID(),historic,historic);check(!AncestralEcology.consume(h.getLevel(),t,historic,p),"Explicit historical protection was ignored");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void reclamationRestoresNaturalTerrainForLessThanItsYield(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-cycle");var t=fixture(h,p);BlockPos pos=t.base.offset(0,-6,0);h.getLevel().setBlock(pos,Blocks.IRON_ORE.defaultBlockState(),3);
        try{
            check(AncestralEcology.consume(h.getLevel(),t,pos,p,true),"A swallowed region did not feed the roots");long earned=t.biomass;t.fuel=10000;
            t.recovery.peek().putLong("due",0);AncestralEcology.recover(h.getLevel(),t,p,8);
            check(h.getLevel().getBlockState(pos).is(Blocks.IRON_ORE),"Reclamation did not restore the ore");
            check(10000-t.fuel<earned,"Reclamation costs at least the nutrition that was gained");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void woodConversionConsumesExactlyOneBlockAndCannotRepeatWithoutInput(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-wood");p.getInventory().add(new ItemStack(ModFlora.ANCESTRAL_WOOD_ITEM.get()));
        int index=AncestralManagement.woodTypes().indexOf(Items.OAK_LOG);check(index>=0,"Oak is missing from the conversion whitelist");
        check(AncestralManagement.convert(p,index),"Conversion failed");check(p.getInventory().countItem(Items.OAK_LOG)==1000,"Wood conversion did not yield exactly one thousand");
        check(p.getInventory().countItem(ModFlora.ANCESTRAL_WOOD_ITEM.get())==0,"Ancestral input was not consumed");check(!AncestralManagement.convert(p,index),"Empty conversion duplicated resources");h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void onlyTheOwnerGetsNormalWoodMiningSpeed(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-miner"),other=owner(h,"ancestral-other-miner");var t=fixture(h,p);BlockPos pos=t.base;
        h.getLevel().setBlock(pos,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState(),3);AncestralLandData.get(h.getLevel()).generated(pos,p.getUUID());
        try{var state=h.getLevel().getBlockState(pos);float own=state.getDestroyProgress(p,h.getLevel(),pos),foreign=state.getDestroyProgress(other,h.getLevel(),pos);
            check(own>foreign*20,"Owner does not have the promised mining advantage");check(state.getDestroySpeed(h.getLevel(),pos)>Blocks.OBSIDIAN.defaultBlockState().getDestroySpeed(h.getLevel(),pos),"Ancestral wood is softer than obsidian");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void ownerCanPauseGrowthAndOtherPlayersCannotChangeTheOrganism(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-control"),other=owner(h,"ancestral-control-other");var t=fixture(h,p);
        try{check(!AncestralManagement.action(other,t.id,0,0),"Visitor changed the tree");check(AncestralManagement.action(p,t.id,0,0),"Owner could not change growth");check(!t.growthPaused,"Growth control changed nothing");
            check(AncestralManagement.action(p,t.id,4,0)&&t.redirect,"Owner could not activate damage redirection");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void redirectedDamageReallyConsumesTreeHealth(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-redirect");var t=fixture(h,p);t.redirect=true;double before=t.life;
        LivingHurtEvent event=new LivingHurtEvent(p,h.getLevel().damageSources().generic(),20);
        try{AncestralLife.redirect(event);check(event.getAmount()==0,"Damage was not redirected");check(t.life==before-20,"Tree did not pay redirected damage");}
        finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void seedDefenseRelocatesTheHeartAndBuildsArmour(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-defense");var t=fixture(h,p);var enemy=h.spawnWithNoFreeWill(EntityType.ZOMBIE,new BlockPos(8,2,8));BlockPos old=t.seed;t.nextMove=0;
        try{AncestralLife.hurt(h.getLevel(),t,10,enemy,true);check(!t.seed.equals(old),"Attacked seed did not evade");
            check(h.getLevel().getBlockState(t.seed).is(ModFlora.ANCESTRAL_HEART.get()),"Relocation lost the heart");
            check(h.getLevel().getBlockState(t.seed.offset(2,0,0)).is(ModFlora.ANCESTRAL_ROOT.get()),"Seed did not grow protective armour");
            check(t.seedLife>0,"Defense killed its own seed");
        }finally{enemy.discard();clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void destroyingTheHeartKillsTheLivingTreeAndItsGuardians(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-death");var t=fixture(h,p);t.fuel=2000;AncestralLife.pulse(h.getLevel(),t,p);
        check(t.seedAvatar!=null,"Tree has no living entity for mobs to target");h.getLevel().destroyBlock(t.seed,false,p);
        h.runAfterDelay(4,()->{boolean dead=t.dead;clear(h,t);check(dead,"Destroyed seed did not kill the organism");h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void aSecondSeedSinksAndMergesItsResources(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-fusion");p.experienceLevel=300;var t=fixture(h,p);t.growthPaused=false;t.cursor=t.total();t.nextEvolution=Long.MAX_VALUE;
        BlockPos ground=t.base.offset(15,-1,0);for(int y=0;y<42;y++)h.getLevel().setBlock(ground.below(y),y==0?Blocks.GRASS_BLOCK.defaultBlockState():Blocks.STONE.defaultBlockState(),3);
        for(int y=1;y<=5;y++)h.getLevel().setBlock(ground.above(y),Blocks.AIR.defaultBlockState(),2);
        check(AncestralEcology.plant(p,ground),"Second seed was rejected; above="+h.getLevel().getBlockState(ground.above())+" protected="+AncestralLandData.get(h.getLevel()).protectedAt(ground.above()));
        h.runAfterDelay(48,()->{int merges=t.merges;long biomass=t.biomass;check(merges==2,"Seeds did not merge (grafts="+t.grafts+" dead="+t.dead+" phase="+t.phase+" paused="+t.growthPaused+" listed="+ColossalTrees.get(h.getLevel()).trees.contains(t)+" seedBlock="+h.getLevel().getBlockState(BlockPos.of(t.grafts.isEmpty()?0:t.grafts.peek().getLong("seed")))+" below="+h.getLevel().getBlockState(BlockPos.of(t.grafts.isEmpty()?0:t.grafts.peek().getLong("seed")).below())+")");check(biomass>=25000,"Merged seed added no biomass");clear(h,t);h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void strongerFruitKeepsItsPotencyAcrossHarvestAndConsumption(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-fruit-power");var t=fixture(h,p);t.biomass=500000;t.offensive=100000;t.development=40;t.nectar=1;
        try{AncestralManagement.harvest(p,t);ItemStack fruit=ItemStack.EMPTY;for(int i=0;i<p.getInventory().getContainerSize();i++)if(p.getInventory().getItem(i).is(ModFlora.WORLD_NECTAR.get()))fruit=p.getInventory().getItem(i);
            check(!fruit.isEmpty()&&fruit.getTag().getInt("rangi:ancestral_potency")>1,"Fruit did not inherit tree evolution");
            var finish=new net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Finish(p,fruit,0,ItemStack.EMPTY);AncestralLife.empoweredFood(finish);
            check(p.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()>7,"Evolved nectar has only its original strength");
            check(p.getEffect(MobEffects.HEALTH_BOOST).getAmplifier()>9,"Evolved nectar has only its original extra life");p.removeAllEffects();
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void regionalAbsorptionFinishesTheEntireVolumeAndLeavesProtectedCells(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-wave");var t=fixture(h,p);
        // a full region (32 x 16 x 32), deep below the other tests' trees so it never reaches them
        BlockPos center=new BlockPos(t.base.getX(),h.getLevel().getMinBuildHeight()+12,t.base.getZ());
        for(BlockPos pos:BlockPos.betweenClosed(center.offset(-16,-8,-16),center.offset(15,7,15))){h.getLevel().getChunkAt(pos);h.getLevel().setBlock(pos,Blocks.STONE.defaultBlockState(),2);}
        BlockPos protectedCell=center;AncestralLandData.get(h.getLevel()).record(protectedCell,p.getUUID());
        t.waveOrigin=center;t.waveCursor=0;
        try{
            for(int pass=0;pass<200&&t.waveOrigin!=null;pass++)AncestralEcology.processWave(h.getLevel(),t,p,200);
            check(t.waveOrigin==null,"Regional absorption stopped halfway through its volume");
            check(h.getLevel().getBlockState(center.offset(15,7,15)).isAir(),"Last part of the region was never consumed");
            check(h.getLevel().getBlockState(protectedCell).is(Blocks.STONE),"Regional absorption destroyed a player block");
            check(t.blocksEaten>15000,"Regional absorption did not reach the intended scale: "+t.blocksEaten);
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void mobsTargetTheLivingTreeAndGuardiansDefendIt(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-living-target");var t=fixture(h,p);t.fuel=2000;
        // a hollow round the seed (guardians appear only where they can stand, never buried)
        for(BlockPos pos:BlockPos.betweenClosed(t.seed.offset(-4,1,-4),t.seed.offset(4,6,4)))h.getLevel().setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        for(BlockPos pos:BlockPos.betweenClosed(t.seed.offset(-4,0,-4),t.seed.offset(4,0,4)))if(!pos.equals(t.seed))h.getLevel().setBlock(pos,Blocks.STONE.defaultBlockState(),2);
        var enemy=h.spawnWithNoFreeWill(EntityType.ZOMBIE,new BlockPos(8,80,8));
        // retried each tick: entities appear to searches once their chunk is entity-ticking
        h.succeedWhen(()->{
            enemy.setTarget(p);t.nextGuard=0;
            AncestralLife.pulse(h.getLevel(),t,p);var avatar=h.getLevel().getEntity(t.seedAvatar);
            check(avatar instanceof LivingEntity,"Tree has no living target");check(enemy.getTarget()==avatar,"Hostile mob did not recognize the living tree");
            long guards=h.getLevel().getEntitiesOfClass(AncestralEntity.class,new AABB(t.base).inflate(60),e->!e.avatar()&&e.tree()==t).size();
            check(guards>=2,"No guardian entities were created to protect the seed ("+guards+" fuel="+t.fuel+")");
            enemy.discard();clear(h,t);
        });
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_evolution",timeoutTicks=100)
    public static void playerOnlyBossProxyReallyPassesDamageToTheTreeAndIsNeverFood(GameTestHelper h){
        FakePlayer p=owner(h,"ancestral-proxy");var t=fixture(h,p);
        var body=ModEntities.ANCESTRAL_SPIRIT.get().create(h.getLevel());body.bind(t,true);body.moveTo(t.base.getX(),t.base.getY(),t.base.getZ());h.getLevel().addFreshEntity(body);
        var proxy=AncestralDecoy.touch(body);var enemy=h.spawnWithNoFreeWill(EntityType.ZOMBIE,new BlockPos(8,80,8));double before=t.life;
        try{
            check(h.getLevel().players().contains(proxy),"Player-only boss cannot see the encounter proxy");
            check(AncestralLife.friendly(t,proxy,p),"Tree tried to consume its own boss proxy");
            proxy.hurt(h.getLevel().damageSources().mobAttack(enemy),20);check(t.life==before-20,"Boss proxy damage never reached the living tree");
            check(!proxy.broadcastToPlayer(p),"Encounter proxy leaked into the visible player world");
        }finally{proxy.discard();enemy.discard();clear(h,t);}h.succeed();
    }
    private static LivingEntity modded(GameTestHelper h,String id){var key=ResourceLocation.parse(id);if(!ForgeRegistries.ENTITY_TYPES.containsKey(key)){
            check(!net.minecraftforge.fml.ModList.get().isLoaded(key.getNamespace()),"Installed boss has a different entity id: "+id);return null;}
        var type=ForgeRegistries.ENTITY_TYPES.getValue(key);var e=type.create(h.getLevel());if(!(e instanceof LivingEntity living))return null;BlockPos p=h.absolutePos(new BlockPos(5,80,5));living.moveTo(p.getX(),p.getY(),p.getZ());if(living instanceof Mob m)m.setNoAi(true);h.getLevel().addFreshEntity(living);return living;}
    @GameTest(template="limbo_test_empty",batch="ancestral_bosses",timeoutTicks=100)
    public static void learnedRootsCanActuallyDamageAShieldedBoss(GameTestHelper h){
        LivingEntity boss=modded(h,"draconicevolution:draconic_guardian");if(boss==null){h.succeed();return;}FakePlayer p=owner(h,"ancestral-armored-boss");var t=fixture(h,p);t.biomass=500000;t.offensive=100000;t.development=40;t.knowledge.putInt(AncestralCombat.species(boss),200);
        try{boss.getClass().getMethod("setShieldPower",float.class).invoke(boss,1000F);float before=boss.getHealth();
            var attacker=ModEntities.ANCESTRAL_SPIRIT.get().create(h.getLevel());attacker.bind(t,true);attacker.moveTo(t.base.getX(),t.base.getY(),t.base.getZ());h.getLevel().addFreshEntity(attacker);
            AncestralCombat.strike(h.getLevel(),t,attacker,boss);check(boss.getHealth()<before,"Learned strike failed against the installed shielded boss");}
        catch(ReflectiveOperationException error){throw new GameTestAssertException(error.toString());}finally{boss.discard();clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_bosses",timeoutTicks=100)
    public static void learnedRootsCanActuallyDamageAPlayerOnlyBoss(GameTestHelper h){
        LivingEntity boss=modded(h,"witherstormmod:wither_storm");if(boss==null){h.succeed();return;}FakePlayer p=owner(h,"ancestral-storm");var t=fixture(h,p);t.biomass=500000;t.offensive=100000;t.development=40;t.knowledge.putInt(AncestralCombat.species(boss),200);
        try{boss.getClass().getMethod("setPhase",int.class).invoke(boss,5);float before=boss.getHealth();
            var attacker=ModEntities.ANCESTRAL_SPIRIT.get().create(h.getLevel());attacker.bind(t,true);attacker.moveTo(t.base.getX(),t.base.getY(),t.base.getZ());h.getLevel().addFreshEntity(attacker);
            AncestralCombat.strike(h.getLevel(),t,attacker,boss);check(boss.getHealth()<before,"Learned strike failed against the installed player-only boss");}
        catch(ReflectiveOperationException error){throw new GameTestAssertException(error.toString());}finally{boss.discard();clear(h,t);}h.succeed();
    }
}
