package io.github.miguellopesdel.rangi.germination;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.level.Level;
import java.util.UUID;

/** A real living target for AI: the stationary consciousness or a mobile root guardian. */
public final class AncestralEntity extends IronGolem {
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> AVATAR=net.minecraft.network.syncher.SynchedEntityData.defineId(AncestralEntity.class,net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    /** The seed's own living target (an avatar that stands for the seed, not the tree's body). */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> SEED=net.minecraft.network.syncher.SynchedEntityData.defineId(AncestralEntity.class,net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    /** How hungrily the seed is absorbing right now (0 to 1): its render beats and glows with it. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Float> ACTIVITY=net.minecraft.network.syncher.SynchedEntityData.defineId(AncestralEntity.class,net.minecraft.network.syncher.EntityDataSerializers.FLOAT);
    private UUID organism;
    private boolean avatar,seed;
    private long eatenBefore=-1;
    public AncestralEntity(EntityType<? extends IronGolem> type,Level level){super(type,level);setPersistenceRequired();setPlayerCreated(true);}
    @Override protected void defineSynchedData(){super.defineSynchedData();entityData.define(AVATAR,false);entityData.define(SEED,false);entityData.define(ACTIVITY,0F);}
    public float activity(){return entityData.get(ACTIVITY);}
    public void bind(ColossalTrees.Tree tree,boolean avatar){bind(tree,avatar,false);}
    /** Binds it to its tree: a guardian, the tree's living target (avatar), or the seed's (avatar and seed). */
    public void bind(ColossalTrees.Tree tree,boolean avatar,boolean seed){this.organism=tree.id;this.avatar=avatar;this.seed=avatar&&seed;entityData.set(AVATAR,avatar);entityData.set(SEED,this.seed);setNoAi(avatar);setNoGravity(avatar);}
    public boolean seed(){return entityData.get(SEED);}
    public boolean avatar(){return entityData.get(AVATAR);}
    public ColossalTrees.Tree tree(){return level() instanceof ServerLevel server&&organism!=null?ColossalTrees.get(server).byId(organism):null;}
    @Override public void addAdditionalSaveData(CompoundTag tag){super.addAdditionalSaveData(tag);if(organism!=null)tag.putUUID("organism",organism);tag.putBoolean("avatar",avatar);tag.putBoolean("seed",seed);}
    @Override public void readAdditionalSaveData(CompoundTag tag){super.readAdditionalSaveData(tag);if(tag.hasUUID("organism"))organism=tag.getUUID("organism");avatar=tag.getBoolean("avatar");seed=avatar&&tag.getBoolean("seed");entityData.set(AVATAR,avatar);entityData.set(SEED,seed);setNoAi(avatar);setNoGravity(avatar);}
    @Override public boolean canAttackType(EntityType<?> type){return type!=io.github.miguellopesdel.rangi.registry.ModEntities.ANCESTRAL_SPIRIT.get();}
    @Override public boolean canAttack(LivingEntity target){
        var t=tree();return t!=null&&!(target instanceof AncestralEntity)&&!target.getUUID().equals(t.owner)&&super.canAttack(target);
    }
    /** A tree's guardian is never smothered, drowned or broken by a fall. */
    @Override public boolean isInvulnerableTo(DamageSource source){
        return source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)||source.is(net.minecraft.world.damagesource.DamageTypes.DROWN)
                ||source.is(net.minecraft.world.damagesource.DamageTypes.FALL)||super.isInvulnerableTo(source);
    }
    @Override public boolean hurt(DamageSource source,float amount){
        var t=tree();if(t==null||t.dead)return false;
        if(source.getEntity()!=null&&source.getEntity().getUUID().equals(t.owner))return false;
        if(avatar){AncestralLife.hurt((ServerLevel)level(),t,amount,source.getEntity(),seed);invulnerableTime=10;level().broadcastEntityEvent(this,(byte)2);return true;}
        if(source.getEntity() instanceof LivingEntity attacker){t.threat=attacker.getUUID();AncestralConsciousness.attacked((ServerLevel)level(),t,attacker);ColossalTrees.get((ServerLevel)level()).setDirty();}
        return super.hurt(source,amount);
    }
    @Override public boolean doHurtTarget(Entity target){
        var t=tree();if(t==null||!(target instanceof LivingEntity living))return false;
        level().broadcastEntityEvent(this,(byte)4);
        return AncestralCombat.strike((ServerLevel)level(),t,this,living);
    }
    @Override public void die(DamageSource source){
        if(avatar&&level() instanceof ServerLevel server){
            var t=tree();
            if(t!=null&&!t.dead){
                double remaining=seed?t.seedLife:t.life;
                if(remaining>0){setHealth((float)Math.max(1,100*remaining/(seed?AncestralEcology.maxSeedLife(t):AncestralEcology.maxLife(t))));return;}
                AncestralEcology.kill(server,t);
            }
        }
        super.die(source);
    }
    @Override protected void dropAllDeathLoot(DamageSource source){ }
    @Override public int getExperienceReward(){return 0;}
    @Override public void tick(){
        super.tick();if(level().isClientSide)return;var t=tree();
        if(t==null||t.dead||avatar&&!seed){discard();return;} // the body's old target is retired: the seed is the tree's one
        if(avatar&&seed){
            // stands for the seed, wherever it has been dragged
            setPos(t.seed.getX()+.5,t.seed.getY()+1,t.seed.getZ()+.5);setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            setHealth((float)Math.max(1,100*t.seedLife/AncestralEcology.maxSeedLife(t)));
            long eaten=t.blocksEaten+t.entitiesEaten*20;
            float now=eatenBefore<0?0F:Math.min(1F,(eaten-eatenBefore)/30F);eatenBefore=eaten;
            now=Math.max(now,AncestralConsciousness.state(t)*.3F);
            float was=entityData.get(ACTIVITY),next=was+(now-was)*(now>was?.3F:.03F);
            if(Math.abs(now-was)<.04F)next=now;
            if(Math.abs(next-was)>.001F)entityData.set(ACTIVITY,next);
        }
        else if(avatar){setPos(t.door().getX()+.5,t.door().getY(),t.door().getZ()+.5);setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);setHealth((float)Math.max(1,100*t.life/AncestralEcology.maxLife(t)));}
        else{
            if(t.threat!=null&&((ServerLevel)level()).getEntity(t.threat) instanceof LivingEntity threat&&!threat.getUUID().equals(t.owner))setTarget(threat);
            if(distanceToSqr(t.base.getX(),t.base.getY(),t.base.getZ())>Math.pow(t.reach()+96,2)||isInWall()){
                // strayed too far, or shut in by blocks: back to a free post by the tree
                net.minecraft.core.BlockPos post=AncestralLife.post((ServerLevel)level(),t,this,random.nextDouble()*Math.PI*2);
                if(post!=null)moveTo(post.getX()+.5,post.getY(),post.getZ()+.5);
            }
            if(tickCount%100==0){getAttribute(Attributes.MAX_HEALTH).setBaseValue(Math.min(1024,100+AncestralEcology.tier(t)*50));heal(20);}
        }
    }
}
