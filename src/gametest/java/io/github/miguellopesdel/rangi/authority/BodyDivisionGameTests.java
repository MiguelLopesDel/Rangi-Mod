package io.github.miguellopesdel.rangi.authority;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class BodyDivisionGameTests {
    private static void check(boolean test,String message){if(!test)throw new AssertionError(message);}
    private static FakePlayer caster(GameTestHelper h,String name){
        FakePlayer p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));
        RangiPowers.set(p,true);RangiPowers.select(p,RangiAbility.DIVISION);RangiPowers.setMode(p,RangiAbility.DIVISION,Division.BODY);return p;
    }
    private static Zombie target(GameTestHelper h){Zombie z=h.spawnWithNoFreeWill(EntityType.ZOMBIE,new BlockPos(4,2,4));z.setNoGravity(true);return z;}

    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void dividedBodyKeepsStatusEffectsTickingWithoutMoving(GameTestHelper h){
        Zombie z=target(h);
        z.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,40));
        var origin=z.position();Division.split(z,60);
        h.runAfterDelay(12,()->{
            var effect=z.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED);
            check(effect!=null&&effect.getDuration()<35,"Division froze the status effect timer");
            check(z.position().distanceToSqr(origin)<1e-6,"Divided body moved");
            Division.join(z);z.discard();h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void dividedPlayersCannotAttackBreakOrCast(GameTestHelper h){
        FakePlayer p=caster(h,"body-player");Zombie z=target(h);p.getInventory().clearContent();p.getInventory().add(new ItemStack(Items.DIAMOND,3));
        Division.split(p,30);
        check(!BodyDivision.canAct(p),"Divided player could still cast");
        AttackEntityEvent attack=new AttackEntityEvent(p,z);MinecraftForge.EVENT_BUS.post(attack);check(attack.isCanceled(),"Divided player could still attack");
        BlockEvent.BreakEvent breaking=new BlockEvent.BreakEvent(h.getLevel(),h.absolutePos(new BlockPos(2,1,2)),Blocks.STONE.defaultBlockState(),p);
        MinecraftForge.EVENT_BUS.post(breaking);check(breaking.isCanceled(),"Divided player could still mine");
        check(p.getInventory().countItem(Items.DIAMOND)==3,"Body division altered the inventory");
        Division.join(p);check(BodyDivision.canAct(p),"Reunited player could not act again");z.discard();h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void frozenMobCanTakeAnotherHitAfterItsDamageCooldown(GameTestHelper h){
        Zombie z=target(h);Division.split(z,60);float before=z.getHealth();
        check(z.hurt(h.getLevel().damageSources().generic(),4),"First hit did not land");
        h.runAfterDelay(12,()->{
            check(z.invulnerableTime<=10,"Freezing the mob also froze its damage cooldown");
            check(z.hurt(h.getLevel().damageSources().generic(),4),"Divided mob became permanently invulnerable after one hit");
            check(z.getHealth()<=before-8,"Second hit did not damage the original health pool");Division.join(z);z.discard();h.succeed();
        });
    }
    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void onlyItsCasterCanStartReunionAndTheTargetStaysIncapacitatedUntilItEnds(GameTestHelper h){
        Zombie z=target(h);FakePlayer owner=caster(h,"body-owner"),other=caster(h,"body-other");
        BodyDivision.split(owner.getUUID(),z,100);
        check(!BodyDivision.reunite(other,z),"Another caster stole the division");check(BodyDivision.reunite(owner,z),"Caster could not reunite its own target");
        check(Division.divided(z),"Target could move during the reunion transition");
        h.runAfterDelay(BodyDivision.TRANSITION+2,()->{check(!Division.divided(z),"Reunion never released the body");z.discard();h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void unloadedBodyResumesItsRemainingEffectWithoutRestartingTheTimer(GameTestHelper h){
        Zombie z=target(h);Division.split(z,40);
        BodyDivision.leaveWorld(new EntityLeaveLevelEvent(z,h.getLevel()));check(!Division.divided(z),"Unloaded entity leaked in the active cache");
        BodyDivision.joinWorld(new EntityJoinLevelEvent(z,h.getLevel()));check(Division.divided(z),"Loaded body lost its saved effect");
        h.runAfterDelay(45,()->{check(!Division.divided(z),"Reload restarted or extended the timer");check(!z.getPersistentData().contains("rangi:body_division"),"Expired persistent effect remained on the entity");z.discard();h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="division_body",timeoutTicks=100)
    public static void bodyModeDoesNotTearDownAConstructionWhenNoCreatureIsAimedAt(GameTestHelper h){
        FakePlayer p=caster(h,"body-target");BlockPos at=h.absolutePos(new BlockPos(2,2,2));
        h.getLevel().setBlock(at.below(),Blocks.STONE_BRICKS.defaultBlockState(),3);p.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5);p.setXRot(90);
        Division.use(p);check(h.getLevel().getBlockState(at.below()).is(Blocks.STONE_BRICKS),"Body mode still fell through to construction division");h.succeed();
    }
}
