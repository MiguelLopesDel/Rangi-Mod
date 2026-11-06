package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.authority.BodyDivision;
import io.github.miguellopesdel.rangi.launch.BodyLock;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.*;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class HyperGerminationGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer owner(GameTestHelper h,String name){
        FakePlayer p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));
        RangiPowers.set(p,true);p.getPersistentData().remove("rangi:division_hits");p.getInventory().clearContent();p.removeAllEffects();p.setHealth(p.getMaxHealth());
        BlockPos at=h.absolutePos(new BlockPos(1,2,1));p.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5);return p;
    }
    private static Zombie target(GameTestHelper h){Zombie z=h.spawnWithNoFreeWill(EntityType.ZOMBIE,new BlockPos(5,2,5));z.setNoGravity(true);return z;}
    private static ColossalTrees.Tree tree(GameTestHelper h,FakePlayer p){
        BlockPos base=h.absolutePos(new BlockPos(4,2,4));h.getLevel().setBlock(base,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),3);
        var data=ColossalTrees.get(h.getLevel());data.trees.removeIf(t->t.base.equals(base));
        var tree=new ColossalTrees.Tree(p.getUUID(),base,32,10);data.trees.add(tree);return tree;
    }
    private static void clear(GameTestHelper h,ColossalTrees.Tree tree){ColossalTrees.get(h.getLevel()).trees.remove(tree);h.getLevel().setBlock(tree.base,Blocks.AIR.defaultBlockState(),3);}

    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void attemptedMeleeCountsEvenBehindTheStoppedTimeBarrier(GameTestHelper h){
        FakePlayer p=owner(h,"germination-barrier");Zombie z=target(h);BodyLock.hold(p);float health=p.getHealth();
        z.doHurtTarget(p);
        check(p.getHealth()==health,"The time barrier did not stop damage");
        check(BodyDivision.eligible(p,z),"Canceled melee did not count as an attempt");
        check(BodyDivision.cast(p,z,30),"Healthy attacker could not be divided through the barrier");
        BodyDivision.clear(z);BodyLock.release(p);z.discard();h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void rootGrowthExpiresAfterReloadAndCannotYieldMaterials(GameTestHelper h){
        FakePlayer p=owner(h,"germination-roots");BlockPos pos=h.absolutePos(new BlockPos(3,2,3));
        var data=LivingGrowthData.get(h.getLevel());check(data.place(p,pos,ModFlora.LIVING_WOOD.get().defaultBlockState(),5),"Root did not grow");
        var copy=LivingGrowthData.load(data.save(new CompoundTag()));
        check(copy.save(new CompoundTag()).getList("blocks",10).size()>0,"Reload lost temporary growth");
        check(ModFlora.LIVING_WOOD.get().getLootTable().equals(net.minecraft.world.level.storage.loot.BuiltInLootTables.EMPTY),"Magical wood has harvestable loot");
        h.runAfterDelay(12,()->{check(h.getLevel().getBlockState(pos).isAir(),"Temporary roots remained forever");h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void rootsBindCreaturesAndNeverReplaceContainers(GameTestHelper h){
        FakePlayer p=owner(h,"germination-bind");Zombie z=target(h);BlockPos chest=z.blockPosition().offset(2,0,0);
        h.getLevel().setBlock(chest,Blocks.CHEST.defaultBlockState(),3);HyperGermination.roots(p,z);
        check(z.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Roots did not inhibit movement");
        check(h.getLevel().getBlockState(chest).is(Blocks.CHEST),"Roots overwrote an inventory");
        check(z.getPersistentData().getLong("rangi:rooted_until")>h.getLevel().getGameTime(),"Root binding has no lifecycle");
        LivingGrowthData.get(h.getLevel()).release(h.getLevel(),p.getUUID());z.discard();h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void aParasiticSeedGrowsFasterWhenItsHostMoves(GameTestHelper h){
        FakePlayer p=owner(h,"germination-parasite");Zombie z=target(h);HyperGermination.seed(p,z);
        z.setPos(z.position().add(3,0,0));
        h.runAfterDelay(12,()->{
            check(z.getPersistentData().getCompound("rangi:parasite").getInt("growth")>=10,"Movement did not nourish the seed");
            check(z.hasEffect(MobEffects.WEAKNESS),"Parasite did not weaken its host");
            check(z.hasEffect(MobEffects.GLOWING),"Seeded target cannot be tracked");z.discard();h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void nectarProvidesPowerfulFoodEffectsAndCleansesAfflictions(GameTestHelper h){
        FakePlayer p=owner(h,"germination-fruit");p.addEffect(new MobEffectInstance(MobEffects.POISON,100));p.addEffect(new MobEffectInstance(MobEffects.WITHER,100));
        ItemStack stack=new ItemStack(ModFlora.WORLD_NECTAR.get());stack.finishUsingItem(h.getLevel(),p);
        check(!p.hasEffect(MobEffects.POISON)&&!p.hasEffect(MobEffects.WITHER),"Nectar did not cleanse its consumer");
        check(p.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier()==7,"Nectar is missing its strength blessing");
        check(p.getEffect(MobEffects.HEALTH_BOOST).getAmplifier()==9,"Nectar did not grant extra health");
        check(p.getHealth()==p.getMaxHealth(),"Nectar did not heal to its new maximum");p.removeAllEffects();h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void pollenHealsTheOwnerAndWeakensHostilesWithoutHarmingAnimals(GameTestHelper h){
        FakePlayer p=owner(h,"germination-pollen");p.setHealth(4);Zombie z=target(h);
        var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(6,2,6));
        BlockPos at=p.blockPosition();h.getLevel().setChunkForced(at.getX()>>4,at.getZ()>>4,true);
        // retried each tick: entities appear to searches once their chunk is entity-ticking
        h.succeedWhen(()->{
            HyperGermination.pulse(h.getLevel(),p,p.blockPosition(),true);
            check(p.getHealth()>4&&p.hasEffect(MobEffects.DAMAGE_RESISTANCE),"Living grove did not protect its owner");
            check(z.getHealth()<z.getMaxHealth()&&z.hasEffect(MobEffects.WEAKNESS),"Grove did not hurt and weaken a hostile");
            check(cow.getHealth()==cow.getMaxHealth()&&!cow.hasEffect(MobEffects.WEAKNESS),"Grove harmed a passive animal");
            h.getLevel().setChunkForced(at.getX()>>4,at.getZ()>>4,false);p.removeAllEffects();z.discard();cow.discard();
        });
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void aRootBridgeJoinsTwoChosenPointsAndCanBeRecalled(GameTestHelper h){
        FakePlayer p=owner(h,"germination-bridge");BlockPos first=h.absolutePos(new BlockPos(2,1,2)),end=first.offset(8,0,0);
        h.getLevel().setBlock(first,Blocks.STONE_BRICKS.defaultBlockState(),3);h.getLevel().setBlock(end,Blocks.STONE_BRICKS.defaultBlockState(),3);
        p.moveTo(first.getX()+.5,first.getY()+3,first.getZ()+.5,0,90);HyperGermination.use(p,HyperGermination.ROOTS);
        p.moveTo(end.getX()+.5,end.getY()+3,end.getZ()+.5,0,90);HyperGermination.use(p,HyperGermination.ROOTS);
        check(h.getLevel().getBlockState(first.offset(4,0,0)).is(ModFlora.LIVING_WOOD.get()),"Bridge did not span its selected endpoints");
        check(h.getLevel().getBlockState(first).is(Blocks.STONE_BRICKS),"Bridge overwrote its support");
        RangiPowers.setMode(p,RangiAbility.GERMINATION,HyperGermination.ROOTS);HyperGermination.secondary(p);
        h.runAfterDelay(15,()->{check(h.getLevel().getBlockState(first.offset(4,0,0)).isAir(),"Recall left bridge blocks behind");h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="germination_combat",timeoutTicks=100)
    public static void launchingAProjectileAtThePlayerCountsBeforeItHitsButReloadingDoesNot(GameTestHelper h){
        FakePlayer p=owner(h,"germination-ranged-attempt");Zombie z=target(h);z.setTarget(p);
        var arrow=new net.minecraft.world.entity.projectile.Arrow(h.getLevel(),z);h.getLevel().addFreshEntity(arrow);
        check(BodyDivision.eligible(p,z),"Ranged attack was not recorded before impact");
        p.getPersistentData().remove("rangi:division_hits");
        BodyDivision.rangedAttempt(new net.minecraftforge.event.entity.EntityJoinLevelEvent(arrow,h.getLevel(),true));
        check(!BodyDivision.eligible(p,z),"Reloading an old projectile counted as a new attack");
        arrow.discard();z.discard();h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="germination_growth",timeoutTicks=250)
    public static void aGuardianConsumesFoliageButLeavesStoneAndContainersAlone(GameTestHelper h){
        FakePlayer p=owner(h,"germination-feed");var tree=tree(h,p);
        tree.scan=ColossalTrees.FOREST_RADIUS*ColossalTrees.WIDTH+ColossalTrees.FOREST_RADIUS;
        BlockPos leaf=tree.base.above(4),stone=tree.base.above(2),chest=tree.base.above(3);
        h.getLevel().setBlock(stone,Blocks.STONE_BRICKS.defaultBlockState(),3);h.getLevel().setBlock(chest,Blocks.CHEST.defaultBlockState(),3);
        h.getLevel().setBlock(leaf,Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true),3);
        for(int y=leaf.getY()+1;y<h.getLevel().getMaxBuildHeight();y++)
            h.getLevel().setBlock(new BlockPos(leaf.getX(),y,leaf.getZ()),Blocks.AIR.defaultBlockState(),2);
        try {
            ColossalTrees.feedForest(h.getLevel(),tree,p,300);
            check(h.getLevel().getBlockState(leaf).isAir(),"Forest foliage was not consumed");check(tree.fuel>0,"Consumed forest supplied no nutrition");
            check(h.getLevel().getBlockState(stone).is(Blocks.STONE_BRICKS),"Guardian ate stone");check(h.getLevel().getBlockState(chest).is(Blocks.CHEST),"Guardian ate a container");
        } finally { clear(h,tree); }
        h.succeed();
    }

    @GameTest(template="limbo_test_empty",batch="germination_growth",timeoutTicks=200)
    public static void guardianGrowthConsumesNutritionAndSurvivesSerialization(GameTestHelper h){
        FakePlayer p=owner(h,"germination-growth");var tree=tree(h,p);tree.scan=ColossalTrees.COLUMNS;tree.fuel=100_000;
        h.runAfterDelay(50,()->{
            check(tree.cursor>0,"Guardian never began growing");check(tree.fuel<100_000,"Growth did not consume nutrition");
            var copy=ColossalTrees.load(ColossalTrees.get(h.getLevel()).save(new CompoundTag()));
            check(copy.trees.stream().anyMatch(t->t.base.equals(tree.base)&&t.cursor==tree.cursor),"Reload lost growth progress");
            clear(h,tree);h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="germination_growth",timeoutTicks=200)
    public static void aMatureGuardianProducesAllFruitAndHarvestDoesNotDuplicateIt(GameTestHelper h){
        FakePlayer p=owner(h,"germination-harvest");var tree=tree(h,p);tree.scan=ColossalTrees.COLUMNS;tree.cursor=tree.total();tree.fuel=10000;
        tree.fruitCycle=0;
        h.runAfterDelay(25,()->{check(tree.apples==1,"Mature tree produced no enchanted apple");tree.nextFruit=0;});
        h.runAfterDelay(50,()->{check(tree.fruit==1,"Tree produced no primordial fruit");tree.nextFruit=0;});
        h.runAfterDelay(75,()->{
            check(tree.nectar==1,"Tree produced no world nectar");
            ColossalTrees.harvest(p,tree.base);ColossalTrees.harvest(p,tree.base);
            check(p.getInventory().countItem(Items.ENCHANTED_GOLDEN_APPLE)==1,"Apple harvest duplicated stock");
            check(p.getInventory().countItem(ModFlora.PRIMORDIAL_FRUIT.get())==1,"Fruit harvest duplicated stock");
            check(p.getInventory().countItem(ModFlora.WORLD_NECTAR.get())==1,"Nectar harvest duplicated stock");
            check(tree.apples+tree.fruit+tree.nectar==0,"Harvest did not clear stored fruit");clear(h,tree);h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="germination_guardian",timeoutTicks=100)
    public static void guardianKillsHostilesFeedsOnThemAndSpareAnimals(GameTestHelper h){
        FakePlayer p=owner(h,"germination-hunt");var tree=tree(h,p);tree.scan=ColossalTrees.COLUMNS;tree.cursor=tree.total();tree.nextFruit=Long.MAX_VALUE;
        Zombie z=target(h);var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(6,2,6));cow.setNoGravity(true);
        h.runAfterDelay(25,()->{
            check(!z.isAlive(),"Guardian did not attack a nearby hostile");check(tree.fuel>=400,"Hostile death did not feed the guardian");
            check(cow.isAlive()&&cow.getHealth()==cow.getMaxHealth(),"Guardian attacked a passive animal");
            cow.discard();clear(h,tree);h.succeed();
        });
    }
}
