package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.heart.*;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.launch.OutOfTime;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraftforge.common.util.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class HeartCombatGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static final class CombatPlayer extends FakePlayer {
        CombatPlayer(net.minecraft.server.level.ServerLevel level,GameProfile profile){
            super(level,profile);
            try{var field=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");field.setAccessible(true);field.setInt(this,0);}
            catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
        }
        @Override public boolean isInvulnerableTo(DamageSource source){return false;}
        @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player player){return true;}
    }
    private static FakePlayer player(GameTestHelper h,String name){
        var p=new CombatPlayer(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));
        for(var bond:HeartRegistry.get(h.getLevel().getServer()).bondsOf(p.getUUID()))HeartRegistry.get(h.getLevel().getServer()).remove(bond.bearer);
        RangiPowers.set(p,true);p.setHealth(p.getMaxHealth());p.invulnerableTime=0;return p;
    }
    private static DamageSource source(GameTestHelper h,net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> key,FakePlayer attacker){
        return new DamageSource(h.getLevel().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key),attacker,attacker);
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void heartHoldersWithoutBearersCanHurtEachOther(GameTestHelper h){
        var a=player(h,"heart-melee-a");var b=player(h,"heart-melee-b");
        b.hurt(h.getLevel().damageSources().playerAttack(a),6);
        a.hurt(h.getLevel().damageSources().playerAttack(b),6);
        check(b.getHealth()<b.getMaxHealth()&&a.getHealth()<a.getMaxHealth(),"Heart alone granted mutual immunity");h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void projectileDamageStillTransfersBetweenHeartHolders(GameTestHelper h){
        var a=player(h,"heart-arrow-a");var b=player(h,"heart-arrow-b");var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(2,1,2));
        var registry=HeartRegistry.get(h.getLevel().getServer());registry.add(new HeartBond(cow.getUUID(),b.getUUID(),false,false,h.getLevel().dimension(),20F,"Cow"));
        try{var arrow=new Arrow(h.getLevel(),a);b.hurt(h.getLevel().damageSources().arrow(arrow,a),8);
            check(b.getHealth()==b.getMaxHealth()&&cow.getHealth()<cow.getMaxHealth(),"Projectile damage did not follow ordinary Heart transfer");
        }finally{registry.remove(cow.getUUID());cow.discard();}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void stoppedTimeHurtsHeartHoldersWithoutBearers(GameTestHelper h){
        var a=player(h,"heart-time-unbound-a");var b=player(h,"heart-time-unbound-b");
        OutOfTime.strike(b,source(h,ModDamageTypes.LAUNCH_STRIKE,a),2F);
        OutOfTime.strike(a,source(h,ModDamageTypes.LAUNCH_STRIKE,b),2F);
        check(a.getHealth()==a.getMaxHealth()-10F&&b.getHealth()==b.getMaxHealth()-10F,"Stopped time was blocked without bearers");h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void ownBearerShieldsFromStoppedTimeAndItsFallback(GameTestHelper h){
        var a=player(h,"heart-time-owned-a");var b=player(h,"heart-time-owned-b");var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(2,1,2));
        var registry=HeartRegistry.get(h.getLevel().getServer());registry.add(new HeartBond(cow.getUUID(),b.getUUID(),false,true,h.getLevel().dimension(),20F,"Cow"));
        try{b.hurt(source(h,ModDamageTypes.LAUNCH_STRIKE,a),1000F);
            OutOfTime.strike(b,source(h,ModDamageTypes.LAUNCH_STRIKE,a),1000F);
            check(b.isAlive()&&b.getHealth()==b.getMaxHealth()&&cow.getHealth()==cow.getMaxHealth(),"Stopped time bypassed an owned Heart bearer");
        }finally{registry.remove(cow.getUUID());cow.discard();}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void stoppedTimeTransfersItsFullDamageToAnArmoredBearer(GameTestHelper h){
        var a=player(h,"heart-time-transfer-a");var b=player(h,"heart-time-transfer-b");var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(2,1,2));
        cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(30);
        cow.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE,200,3));
        var registry=HeartRegistry.get(h.getLevel().getServer());registry.add(new HeartBond(cow.getUUID(),b.getUUID(),false,false,h.getLevel().dimension(),20F,"Cow"));
        try{OutOfTime.strike(b,source(h,ModDamageTypes.LAUNCH_STRIKE,a),0F);
            check(b.getHealth()==b.getMaxHealth(),"The transferred blow was also applied directly to its owner");
            check(Math.abs(cow.getHealth()-(cow.getMaxHealth()-8F))<.01F,"The transferred out-of-time blow lost its superior damage");
        }finally{registry.remove(cow.getUUID());cow.discard();}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void losingTheLastBearerDoesNotApplyTheSameBlowTwice(GameTestHelper h){
        var a=player(h,"heart-time-last-a");var b=player(h,"heart-time-last-b");var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(2,1,2));cow.setHealth(3F);cow.getPersistentData().putUUID(Hearts.TAG,b.getUUID());
        var registry=HeartRegistry.get(h.getLevel().getServer());registry.add(new HeartBond(cow.getUUID(),b.getUUID(),false,false,h.getLevel().dimension(),3F,"Cow"));
        try{OutOfTime.strike(b,source(h,ModDamageTypes.LAUNCH_STRIKE,a),2F);
            check(!cow.isAlive()&&registry.bondsOf(b.getUUID()).isEmpty(),"The last bearer did not take the lethal transfer");
            check(b.getHealth()==b.getMaxHealth(),"The same blow hit the owner again after killing its last bearer");
            b.invulnerableTime=0;OutOfTime.strike(b,source(h,ModDamageTypes.LAUNCH_STRIKE,a),2F);
            check(b.getHealth()==b.getMaxHealth()-10F,"The next blow was blocked after all bearers were gone");
        }finally{registry.remove(cow.getUUID());cow.discard();}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="heart_combat")
    public static void learnedTreeCannotBypassTheHeart(GameTestHelper h){
        var p=player(h,"learned-tree-heart");var cow=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(2,1,2));
        var attacker=h.spawnWithNoFreeWill(EntityType.COW,new BlockPos(3,1,3));var registry=HeartRegistry.get(h.getLevel().getServer());
        registry.add(new HeartBond(cow.getUUID(),p.getUUID(),false,true,h.getLevel().dimension(),20F,"Cow"));
        var tree=new ColossalTrees.Tree(UUID.randomUUID(),h.absolutePos(new BlockPos(4,1,4)),200,40);tree.biomass=1000000;tree.development=40;
        AncestralCombat.observe(tree,p,200);check(AncestralCombat.learned(tree,AncestralCombat.species(p)),"Fixture did not learn the target");
        try{AncestralCombat.strike(h.getLevel(),tree,attacker,p);check(p.isAlive()&&p.getHealth()==p.getMaxHealth(),"Learned damage bypassed Heart");
            check(cow.getHealth()==cow.getMaxHealth(),"An owned bearer was hurt");
        }finally{registry.remove(cow.getUUID());cow.discard();attacker.discard();}h.succeed();
    }
}
