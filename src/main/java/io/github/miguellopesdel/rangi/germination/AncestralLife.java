package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.*;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class AncestralLife {
    @SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppedEvent event){AncestralDecoy.clear();}
    public static boolean friendly(ColossalTrees.Tree t,LivingEntity e,ServerPlayer owner){
        return e.getUUID().equals(t.owner)||e instanceof AncestralEntity||e instanceof AncestralDecoy||HyperGermination.ally(e,owner)||e instanceof Player p&&(p.isCreative()||p.isSpectator());
    }
    static boolean inside(ColossalTrees.Tree t,LivingEntity entity){double x=entity.getX()-t.base.getX(),z=entity.getZ()-t.base.getZ();return x*x+z*z<(t.reach()+24.0)*(t.reach()+24.0);}
    public static void pulse(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        // the tree's one living target is its seed: mobs go for it, and it strikes from there
        if(t.avatar!=null){if(level.getEntity(t.avatar) instanceof AncestralEntity old)old.discard();t.avatar=null;} // the old body target, retired
        AncestralEntity avatar=t.seedAvatar!=null&&level.getEntity(t.seedAvatar) instanceof AncestralEntity found?found:null;
        if(avatar==null){avatar=ModEntities.ANCESTRAL_SPIRIT.get().create(level);if(avatar!=null){avatar.bind(t,true,true);avatar.moveTo(t.seed.getX()+.5,t.seed.getY()+1,t.seed.getZ()+.5);if(level.addFreshEntity(avatar))t.seedAvatar=avatar.getUUID();}}
        if(owner!=null){
            boolean within=owner.level()==level&&inside(t,owner);
            if(within)owner.addEffect(new MobEffectInstance(MobEffects.REGENERATION,60,Math.min(10,1+AncestralEcology.tier(t)/2)));
            MobEffectInstance sight=owner.getEffect(MobEffects.NIGHT_VISION);
            // night vision in its area (topped up well before it starts to flicker out)
            if(within&&(sight==null||!sight.isInfiniteDuration()&&sight.getDuration()<300))owner.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,400,0,true,false,true));
            int boost=Math.min(49,3+AncestralEcology.tier(t)*2);
            MobEffectInstance had=owner.getEffect(MobEffects.HEALTH_BOOST);
            // Only (re)apply when stronger than what the player has: re-adding Health Boost strips and
            // restores its modifier, which clamps health down every time.
            if(within&&(had==null||had.getAmplifier()<boost))owner.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST,MobEffectInstance.INFINITE_DURATION,boost));
            else if(!within&&had!=null&&had.isInfiniteDuration())owner.removeEffect(MobEffects.HEALTH_BOOST); // left the tree's area
        }
        AncestralConsciousness.pulse(level,t,owner);
        if(t.fuel>0){
            double budget=Math.min(AncestralEcology.maxLife(t)*AncestralConsciousness.healing(t),t.fuel/5.0);
            double seedHeal=Math.min(budget,Math.max(0,AncestralEcology.maxSeedLife(t)-t.seedLife));
            double bodyHeal=Math.min(budget-seedHeal,Math.max(0,AncestralEcology.maxLife(t)-t.life));
            t.seedLife+=seedHeal;t.life+=bodyHeal;t.fuel-=Math.min(t.fuel,(int)Math.ceil((seedHeal+bodyHeal)*5));
        }
        if(avatar!=null){
            var region=new AABB(t.base).inflate(t.reach()+24,t.height,t.reach()+24);
            for(Mob mob:level.getEntitiesOfClass(Mob.class,region,e->!(e instanceof AncestralEntity)&&HyperGermination.hostile(e,owner))){
                if(mob.getTarget()==null||mob.getTarget()==owner)mob.setTarget(avatar);
                if(mob.getTarget()==avatar||mob.getTarget()==owner)t.mind.putLong("lastIntruder",level.getGameTime());
            }
            if(t.creaturesEnabled&&(AncestralConsciousness.state(t)!=3||level.getGameTime()%100==0)){
                int count=0;for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,region,e->e.isAlive()&&!friendly(t,e,owner)&&inside(t,e))){
                    if(count++>=AncestralConsciousness.attackBudget(t))break;
                    String species=AncestralCombat.species(target);
                    if(species.contains("draconic")&&species.contains("guardian")||species.contains("witherstorm"))AncestralDecoy.touch(avatar);
                    AncestralCombat.observe(t,target,AncestralConsciousness.observation(t));AncestralCombat.strike(level,t,avatar,target);
                    target.setDeltaMovement(Vec3.atCenterOf(t.base).subtract(target.position()).normalize().scale(.5));
                }
            }
        }
        if(t.threat!=null&&level.getEntity(t.threat) instanceof LivingEntity threat&&level.getGameTime()>=t.nextMove){
            defend(level,t,owner,threat);t.nextMove=level.getGameTime()+200;
        }
        if(level.getGameTime()>=t.nextGuard){guards(level,t);t.nextGuard=level.getGameTime()+200;}
    }
    private static void guards(ServerLevel level,ColossalTrees.Tree t){
        int count=0;for(AncestralEntity guardian:level.getEntitiesOfClass(AncestralEntity.class,new AABB(t.base).inflate(t.reach()+96,t.height+96,t.reach()+96)))if(!guardian.avatar()&&guardian.tree()==t)count++;
        int desired=Math.min(8,2+AncestralEcology.tier(t)/2);
        for(int i=count;i<desired&&t.fuel>=300;i++){
            AncestralEntity guardian=ModEntities.ANCESTRAL_SPIRIT.get().create(level);if(guardian==null)break;
            guardian.bind(t,false);
            BlockPos post=post(level,t,guardian,i*Math.PI*2/desired);
            if(post==null)break; // nowhere free to stand: no guardian is made to be buried
            guardian.moveTo(post.getX()+.5,post.getY(),post.getZ()+.5);
            if(level.addFreshEntity(guardian))t.fuel-=300;
        }
    }
    /**
     * Where a guardian can stand: on open ground round the trunk, else in the chamber round the seed.
     * Never dug out of the ground: a guardian only appears where it fits and has footing.
     */
    static BlockPos post(ServerLevel level,ColossalTrees.Tree t,AncestralEntity guardian,double angle){
        if(AncestralConsciousness.state(t)>=2){var near=AncestralConsciousness.nearSeed(level,t,guardian);if(near!=null)return near;}
        for(int ring:new int[]{t.radius+4,t.radius+9,t.radius+15,t.radius+22}){
            for(int turn=0;turn<8;turn++){
                double a=angle+turn*Math.PI/4;BlockPos at=t.base.offset((int)Math.round(Math.cos(a)*ring),0,(int)Math.round(Math.sin(a)*ring));
                for(int dy=-6;dy<=12;dy++){BlockPos foot=at.above(dy);if(stands(level,guardian,foot))return foot;}
            }
        }
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int dy=-2;dy<=2;dy++){
            BlockPos foot=t.seed.offset(dx,dy,dz);if(!foot.equals(t.seed)&&stands(level,guardian,foot))return foot;
        }
        return null;
    }
    private static boolean stands(ServerLevel level,AncestralEntity guardian,BlockPos foot){
        if(!level.hasChunkAt(foot)||!level.getBlockState(foot.below()).isFaceSturdy(level,foot.below(),net.minecraft.core.Direction.UP))return false;
        guardian.moveTo(foot.getX()+.5,foot.getY(),foot.getZ()+.5);
        return level.noCollision(guardian)&&level.getFluidState(foot).isEmpty();
    }
    public static void hurt(ServerLevel level,ColossalTrees.Tree t,double amount,Entity attacker,boolean seed){
        if(t.dead||amount<=0)return;
        if(attacker!=null){if(attacker.getUUID().equals(t.owner))return;t.threat=attacker.getUUID();}
        AncestralConsciousness.attacked(level,t,attacker);
        if(seed)t.seedLife-=amount;else t.life-=amount;
        if(t.seedLife<=0||t.life<=0){
            AncestralEcology.kill(level,t);
            if(seed&&level.getBlockState(t.seed).is(ModFlora.ANCESTRAL_HEART.get()))level.destroyBlock(t.seed,false); // the seed gives out
        }
        else if(seed&&attacker instanceof LivingEntity threat&&level.getGameTime()>=t.nextMove){
            defend(level,t,level.getServer().getPlayerList().getPlayer(t.owner),threat);t.nextMove=level.getGameTime()+200;
        }
        ColossalTrees.get(level).setDirty();
    }
    static void defend(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner,LivingEntity attacker){
        // Move away from the aggressor, within the existing root territory and loaded chunks.
        Vec3 away=Vec3.atCenterOf(t.seed).subtract(attacker.position()).normalize();
        BlockPos target=t.seed.offset((int)Math.round(away.x*8),Math.max(-4,Math.min(4,(int)Math.round(away.y*4))),(int)Math.round(away.z*8));
        if(level.hasChunkAt(target)&&level.isInWorldBounds(target)&&!AncestralLandData.get(level).protectedAt(target)
                &&(AncestralLandData.natural(level.getBlockState(target))||AncestralEcology.replaceable(level,target))) {
            if(AncestralEcology.write(level,target,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),owner)){
                AncestralEcology.write(level,t.seed,ModFlora.ANCESTRAL_ROOT.get().defaultBlockState(),owner);t.seed=target;
            }
        }
        for(BlockPos pos:BlockPos.betweenClosed(t.seed.offset(-2,-2,-2),t.seed.offset(2,2,2))){
            if(Math.abs(pos.getX()-t.seed.getX())!=2&&Math.abs(pos.getY()-t.seed.getY())!=2&&Math.abs(pos.getZ()-t.seed.getZ())!=2)continue;
            if(AncestralLandData.get(level).protectedAt(pos)||!level.getEntitiesOfClass(LivingEntity.class,new AABB(pos),LivingEntity::isAlive).isEmpty())continue;
            if(AncestralEcology.replaceable(level,pos)||AncestralLandData.get(level).safeToConsume(level,pos))
                AncestralEcology.write(level,pos,ModFlora.ANCESTRAL_ROOT.get().defaultBlockState(),owner);
        }
        // Emergency feeding stays bounded but ignores the ordinary terrain pause while defending its life.
        for(int i=0;i<96;i++){
            BlockPos pos=t.seed.offset(level.random.nextInt(25)-12,level.random.nextInt(17)-8,level.random.nextInt(25)-12);
            AncestralEcology.consume(level,t,pos,owner);
        }
    }
    /** The living tree whose seed (or a grafted seed still sinking) is this block. */
    static ColossalTrees.Tree seedAt(ServerLevel level,BlockPos pos){
        if(!level.getBlockState(pos).is(ModFlora.ANCESTRAL_HEART.get()))return null;
        for(var t:ColossalTrees.get(level).trees){
            if(t.dead||!t.evolving)continue;
            if(t.seed.equals(pos))return t;
            for(CompoundTag graft:t.grafts)if(BlockPos.of(graft.getLong("seed")).equals(pos))return t;
        }
        return null;
    }
    private static final ThreadLocal<Integer> SEED_WRITES = ThreadLocal.withInitial(() -> 0);

    /** The organism may move its seed and grow grafts without attacking its own living core. */
    static boolean organismWrite(java.util.function.BooleanSupplier action) {
        SEED_WRITES.set(SEED_WRITES.get()+1);
        try{return action.getAsBoolean();}finally{SEED_WRITES.set(SEED_WRITES.get()-1);}
    }

    /** Structural destruction wounds a living seed; owner removal and internal moves remain valid. */
    public static boolean allowSeedRemoval(net.minecraft.world.level.Level world,BlockPos pos,Entity actor) {
        if(!(world instanceof ServerLevel level)||SEED_WRITES.get()>0)return true;
        var t=seedAt(level,pos);if(t==null)return true;
        if(actor instanceof net.minecraft.world.entity.projectile.Projectile projectile&&projectile.getOwner()!=null)actor=projectile.getOwner();
        if(actor!=null&&actor.getUUID().equals(t.owner)){
            if(AncestralEcology.removeGraft(t,pos))ColossalTrees.get(level).setDirty();
            else AncestralEcology.kill(level,t);
            return true;
        }
        hurt(level,t,AncestralEcology.maxSeedLife(t)*.1,actor,true);
        return false;
    }

    /** Only an actual replacement of the seed block counts; its block-state updates are harmless. */
    public static boolean allowSeedWrite(net.minecraft.world.level.Level level,BlockPos pos,
            net.minecraft.world.level.block.state.BlockState before,net.minecraft.world.level.block.state.BlockState after,Entity actor) {
        if(SEED_WRITES.get()>0)return true;
        if(before.is(ModFlora.ANCESTRAL_HEART.get())&&!after.is(ModFlora.ANCESTRAL_HEART.get()))return allowSeedRemoval(level,pos,actor);
        if(level instanceof ServerLevel server&&before.getBlock()!=after.getBlock())AncestralRegrowth.wound(server,pos,before,actor);
        return true;
    }

    /** Anyone but its owner striking the seed wounds it (it gives out only when its life does). */
    @SubscribeEvent public static void strikeSeed(PlayerInteractEvent.LeftClickBlock event){
        if(!(event.getLevel() instanceof ServerLevel level)||event.getAction()!=PlayerInteractEvent.LeftClickBlock.Action.START)return;
        var t=seedAt(level,event.getPos());if(t==null||event.getEntity().getUUID().equals(t.owner))return;
        float blow=(float)event.getEntity().getAttributeValue(Attributes.ATTACK_DAMAGE)*4F+4F;
        hurt(level,t,blow,event.getEntity(),true);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,ModFlora.ANCESTRAL_HEART.get().defaultBlockState()),
                event.getPos().getX()+.5,event.getPos().getY()+.5,event.getPos().getZ()+.5,12,.3,.3,.3,.1);
    }
    /** Breaking it outright is a heavy wound, not its end; only its owner can simply take it out. */
    @SubscribeEvent public static void breakSeed(BlockEvent.BreakEvent event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var t=seedAt(level,event.getPos());if(t==null)return;
        if(!allowSeedRemoval(level,event.getPos(),event.getPlayer()))event.setCanceled(true);
    }
    /** An explosion wounds the seed instead of blowing it away. */
    @SubscribeEvent public static void blastSeed(ExplosionEvent.Detonate event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        event.getAffectedBlocks().removeIf(pos->{
            var t=seedAt(level,pos);if(t==null)return false;
            Entity cause=event.getExplosion().getIndirectSourceEntity();
            if(cause==null||!cause.getUUID().equals(t.owner))hurt(level,t,AncestralEcology.maxSeedLife(t)*.05,cause,true);
            return true;
        });
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void redirect(LivingHurtEvent event){
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        ColossalTrees.Tree tree=AncestralEcology.owned(player,player.blockPosition());
        if(tree==null||!tree.redirect||tree.dead||!inside(tree,player))return;
        double absorbed=Math.min(event.getAmount(),Math.max(0,tree.life));
        if(absorbed>0)AncestralConsciousness.attacked(player.serverLevel(),tree,event.getSource().getEntity());
        tree.life-=absorbed;event.setAmount((float)Math.max(0,event.getAmount()-absorbed));
        if(event.getSource().getEntity()!=null&&!event.getSource().getEntity().getUUID().equals(tree.owner))tree.threat=event.getSource().getEntity().getUUID();
        if(tree.life<=0)AncestralEcology.kill(player.serverLevel(),tree);ColossalTrees.get(player.serverLevel()).setDirty();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void eaten(LivingDeathEvent event){
        if(!(event.getEntity().level() instanceof ServerLevel level)||event.getEntity() instanceof AncestralEntity)return;
        var victim=event.getEntity();if(victim.getPersistentData().getBoolean("rangi:ancestral_consumed"))return;
        for(var t:ColossalTrees.get(level).trees){
            if(!t.evolving||t.dead||!t.creaturesEnabled||!inside(t,victim))continue;
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(t.owner);if(friendly(t,victim,owner))continue;
            victim.getPersistentData().putBoolean("rangi:ancestral_consumed",true);t.entitiesEaten++;AncestralFlows.creature(level,t,victim.position().add(0,victim.getBbHeight()*.5,0));
            double attack=victim.getAttribute(Attributes.ATTACK_DAMAGE)==null?0:victim.getAttributeValue(Attributes.ATTACK_DAMAGE),armor=victim.getArmorValue();
            long strength=(long)Math.min(1e10,Math.max(100,victim.getMaxHealth()*20+attack*80+armor*25));
            AncestralConsciousness.feed(t,"hunt",Math.max(10,strength/20));
            AncestralEcology.gain(t,strength,Math.max(20,strength/2));ColossalTrees.get(level).setDirty();break;
        }
    }
    @SubscribeEvent public static void empoweredFood(LivingEntityUseItemEvent.Finish event){
        var stack=event.getItem();if(!stack.hasTag()||!stack.getTag().contains("rangi:ancestral_potency")||event.getEntity().level().isClientSide)return;
        var entity=event.getEntity();int power=Math.max(1,Math.min(30,stack.getTag().getInt("rangi:ancestral_potency")));
        boolean nectar=stack.is(ModFlora.WORLD_NECTAR.get());int duration=12000+power*1200;
        entity.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,duration,Math.min(63,(nectar?7:4)+power)));
        entity.addEffect(new MobEffectInstance(MobEffects.REGENERATION,1200+power*100,Math.min(10,2+power/2)));
        entity.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,duration,Math.min(4,2+power/5)));
        entity.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,duration,Math.min(63,5+power*2)));
        entity.addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST,duration,Math.min(63,3+power*2)));
        entity.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,duration));entity.heal(entity.getMaxHealth());
    }
}
