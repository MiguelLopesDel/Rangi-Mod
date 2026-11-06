package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.authority.BodyDivision;
import io.github.miguellopesdel.rangi.authority.Germination;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.ChatFormatting;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/** Active growth: roots, support, parasitic seeds and living territory share one lifecycle. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class HyperGermination extends SavedData {
    public static final int ROOTS=2, PARASITE=3, GROVE=4, COLOSSUS=5;
    private record Aura(UUID owner, BlockPos center, long until, boolean grove) { }
    private final List<Aura> auras=new ArrayList<>();
    public static HyperGermination get(ServerLevel level){return level.getDataStorage().computeIfAbsent(HyperGermination::load,HyperGermination::new,"rangi_hyper_germination");}
    public static HyperGermination load(CompoundTag tag){
        HyperGermination data=new HyperGermination();
        for(Tag value:tag.getList("auras",Tag.TAG_COMPOUND)){
            CompoundTag t=(CompoundTag)value;data.auras.add(new Aura(t.getUUID("owner"),BlockPos.of(t.getLong("pos")),t.getLong("until"),t.getBoolean("grove")));
        }return data;
    }
    @Override public CompoundTag save(CompoundTag tag){
        ListTag list=new ListTag();for(Aura a:auras){CompoundTag t=new CompoundTag();t.putUUID("owner",a.owner);t.putLong("pos",a.center.asLong());t.putLong("until",a.until);t.putBoolean("grove",a.grove);list.add(t);}tag.put("auras",list);return tag;
    }
    public static void use(ServerPlayer p,int mode){
        if(!BodyDivision.canAct(p))return;
        LivingEntity target=Targeting.creature(p,64);
        if(mode==PARASITE){if(target!=null)seed(p,target);else message(p,"rangi.message.no_target");return;}
        if(mode==ROOTS&&target!=null){roots(p,target);return;}
        if(mode==Germination.RESTORE&&target!=null){bloom(p,target.blockPosition().below());return;}
        BlockHitResult hit=Targeting.block(p,64);
        if(hit==null){message(p,"rangi.message.no_target");return;}
        BlockPos pos=hit.getBlockPos();
        if(mode==COLOSSUS){if(p.isShiftKeyDown())AncestralManagement.protect(p,pos);else ColossalTrees.plant(p,pos);return;}
        if(mode==ROOTS){
            if(p.isShiftKeyDown())ladder(p,hit);else bridge(p,pos.above());return;
        }
        if(!Germination.organic(p.level().getBlockState(pos))){message(p,"rangi.message.germination_barren");return;}
        if(mode==GROVE)grove(p,pos.above());else bloom(p,pos);
    }
    public static void secondary(ServerPlayer p){
        int mode=RangiPowers.mode(p,RangiAbility.GERMINATION);
        if(mode==COLOSSUS){ColossalTrees.harvest(p,p.blockPosition());return;}
        if(mode==PARASITE){
            if(!p.getPersistentData().hasUUID("rangi:germination_target"))return;
            UUID id=p.getPersistentData().getUUID("rangi:germination_target");
            for(ServerLevel level:p.server.getAllLevels()) if(level.getEntity(id) instanceof LivingEntity target){
                if(p.isShiftKeyDown()){target.getPersistentData().remove("rangi:parasite");target.removeEffect(MobEffects.GLOWING);message(p,"rangi.message.germination_recalled");}
                else p.displayClientMessage(Component.translatable("rangi.message.germination_tracking",target.getDisplayName(),level.dimension().location().toString(),target.getBlockX(),target.getBlockY(),target.getBlockZ()),true);
                return;
            }
            message(p,"rangi.message.germination_unloaded");return;
        }
        LivingGrowthData.get(p.serverLevel()).release(p.serverLevel(),p.getUUID());
        HyperGermination data=get(p.serverLevel());data.auras.removeIf(a->a.owner.equals(p.getUUID()));data.setDirty();
        p.getPersistentData().remove("rangi:root_bridge");message(p,"rangi.message.germination_recalled");
    }
    private static void message(ServerPlayer p,String key){p.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GREEN),true);}
    public static boolean ally(LivingEntity entity,ServerPlayer owner){
        return entity==owner || owner!=null&&(entity.isAlliedTo(owner)||owner.isAlliedTo(entity)
                ||entity instanceof TamableAnimal tame&&owner.getUUID().equals(tame.getOwnerUUID()));
    }
    public static boolean hostileForDeath(LivingEntity entity,ServerPlayer owner){
        return !entity.isSpectator()&&!ally(entity,owner)
                &&(entity instanceof Enemy || entity instanceof Mob mob&&mob.getTarget()!=null&&ally(mob.getTarget(),owner));
    }
    public static boolean hostile(LivingEntity entity,ServerPlayer owner){return entity.isAlive()&&hostileForDeath(entity,owner);}
    public static void roots(ServerPlayer p,LivingEntity target){
        int r=Math.max(2,(int)Math.ceil(target.getBbWidth()/2)+1);
        BlockPos feet=target.blockPosition();LivingGrowthData data=LivingGrowthData.get(p.serverLevel());
        for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++)if(Math.abs(x)==r||Math.abs(z)==r)
            for(int y=0;y<Math.min(12,Math.ceil(target.getBbHeight())+1);y++)
                data.place(p,feet.offset(x,y,z),ModFlora.LIVING_WOOD.get().defaultBlockState(),400);
        target.getPersistentData().putLong("rangi:rooted_until",p.level().getGameTime()+400);
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,400,9));
        target.setDeltaMovement(Vec3.ZERO);
        p.serverLevel().sendParticles(ParticleTypes.COMPOSTER,target.getX(),target.getY(),target.getZ(),50,r,1,r,.1);
    }
    public static void seed(ServerPlayer p,LivingEntity target){
        CompoundTag seed=new CompoundTag();seed.putUUID("owner",p.getUUID());seed.putLong("until",p.level().getGameTime()+2400);
        seed.putDouble("x",target.getX());seed.putDouble("y",target.getY());seed.putDouble("z",target.getZ());
        target.getPersistentData().put("rangi:parasite",seed);p.getPersistentData().putUUID("rangi:germination_target",target.getUUID());
        target.addEffect(new MobEffectInstance(MobEffects.GLOWING,2400));message(p,"rangi.message.germination_seeded");
    }
    private static void bridge(ServerPlayer p,BlockPos end){
        CompoundTag old=p.getPersistentData().getCompound("rangi:root_bridge");
        if(!old.contains("pos")||!old.getString("dimension").equals(p.level().dimension().location().toString())){
            CompoundTag t=new CompoundTag();t.putLong("pos",end.asLong());t.putString("dimension",p.level().dimension().location().toString());
            p.getPersistentData().put("rangi:root_bridge",t);message(p,"rangi.message.germination_bridge_start");return;
        }
        BlockPos start=BlockPos.of(old.getLong("pos"));p.getPersistentData().remove("rangi:root_bridge");
        if(start.distSqr(end)>64*64||Math.abs(start.getY()-end.getY())>Math.max(Math.abs(start.getX()-end.getX()),Math.abs(start.getZ()-end.getZ()))){message(p,"rangi.message.germination_bridge_far");return;}
        Vec3 from=Vec3.atLowerCornerOf(start),delta=Vec3.atLowerCornerOf(end).subtract(from);
        int steps=Math.max(1,(int)Math.ceil(delta.length()*2));LivingGrowthData data=LivingGrowthData.get(p.serverLevel());
        Direction side=Math.abs(delta.x)>Math.abs(delta.z)?Direction.NORTH:Direction.EAST;
        for(int i=0;i<=steps;i++){
            BlockPos at=BlockPos.containing(from.add(delta.scale(i/(double)steps))).below();
            for(int width=-1;width<=1;width++)data.place(p,at.relative(side,width),ModFlora.LIVING_WOOD.get().defaultBlockState(),1200);
        }
    }
    private static void ladder(ServerPlayer p,BlockHitResult hit){
        Direction face=hit.getDirection();if(face.getAxis().isVertical()){message(p,"rangi.message.germination_wall");return;}
        BlockPos front=hit.getBlockPos().relative(face);LivingGrowthData data=LivingGrowthData.get(p.serverLevel());
        for(int y=Math.max(p.level().getMinBuildHeight(),Math.min(p.getBlockY(),front.getY())-2);y<=Math.min(p.level().getMaxBuildHeight()-1,front.getY()+24);y++){
            BlockPos at=new BlockPos(front.getX(),y,front.getZ());
            if(p.level().getBlockState(at.relative(face.getOpposite())).isFaceSturdy(p.level(),at.relative(face.getOpposite()),face))
                data.place(p,at,ModFlora.ROOT_LADDER.get().defaultBlockState().setValue(LadderBlock.FACING,face),1200);
        }
    }
    public static void bloom(ServerPlayer p,BlockPos pos){
        Germination.restore(p.serverLevel(),pos,32);
        HyperGermination data=get(p.serverLevel());data.auras.removeIf(a->!a.grove&&a.owner.equals(p.getUUID()));
        data.auras.add(new Aura(p.getUUID(),pos.immutable(),p.level().getGameTime()+1200,false));data.setDirty();
        LivingGrowthData growth=LivingGrowthData.get(p.serverLevel());
        for(int i=0;i<24;i++){double angle=i*Math.PI*2/24;BlockPos at=pos.offset((int)(Math.cos(angle)*6),1,(int)(Math.sin(angle)*6));growth.place(p,at,ModFlora.LIVING_BLOSSOM.get().defaultBlockState(),1200);}
    }
    public static void grove(ServerPlayer p,BlockPos center){
        HyperGermination data=get(p.serverLevel());data.auras.removeIf(a->a.grove&&a.owner.equals(p.getUUID()));
        data.auras.add(new Aura(p.getUUID(),center.immutable(),p.level().getGameTime()+2400,true));data.setDirty();
        LivingGrowthData growth=LivingGrowthData.get(p.serverLevel());
        for(int x=-14;x<=14;x++)for(int z=-14;z<=14;z++){
            int distance=x*x+z*z;
            if(distance>196)continue;
            if(distance>155&&Math.abs(x)>2&&Math.abs(z)>2){
                for(int y=0;y<5;y++)growth.place(p,center.offset(x,y,z),ModFlora.LIVING_WOOD.get().defaultBlockState(),2400);
            }
            if(distance>9)growth.place(p,center.offset(x,7+(int)(3*(1-distance/196.0)),z),ModFlora.LIVING_LEAVES.get().defaultBlockState(),2400);
        }
    }
    @SubscribeEvent(receiveCanceled=true)
    public static void exertion(net.minecraftforge.event.entity.living.LivingAttackEvent event){
        if(event.getSource().getEntity() instanceof LivingEntity actor && actor.getPersistentData().contains("rangi:parasite")){
            CompoundTag seed=actor.getPersistentData().getCompound("rangi:parasite");seed.putInt("growth",Math.min(100,seed.getInt("growth")+8));
        }
    }
    @SubscribeEvent public static void livingTick(LivingEvent.LivingTickEvent event){
        LivingEntity target=event.getEntity();if(!(target.level() instanceof ServerLevel level))return;
        long now=level.getGameTime();CompoundTag data=target.getPersistentData();
        long rooted=data.getLong("rangi:rooted_until");
        if(rooted>now){Vec3 velocity=target.getDeltaMovement();target.setDeltaMovement(velocity.x*.05,Math.min(0,velocity.y)-.15,velocity.z*.05);}
        else if(rooted!=0)data.remove("rangi:rooted_until");
        if(!data.contains("rangi:parasite")||now%10!=0)return;
        CompoundTag seed=data.getCompound("rangi:parasite");
        if(now>=seed.getLong("until")){data.remove("rangi:parasite");return;}
        Vec3 old=new Vec3(seed.getDouble("x"),seed.getDouble("y"),seed.getDouble("z"));
        int growth=Math.min(100,seed.getInt("growth")+1+(int)Math.min(12,target.position().distanceTo(old)*4)+(target.swinging?6:0));
        seed.putInt("growth",growth);seed.putDouble("x",target.getX());seed.putDouble("y",target.getY());seed.putDouble("z",target.getZ());
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,30,Math.min(9,growth/10)));
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,30,Math.min(5,growth/15)));
        level.sendParticles(ParticleTypes.COMPOSTER,target.getX(),target.getY()+1,target.getZ(),8,.4,.7,.4,.02);
        if(growth>=30){ServerPlayer owner=level.getServer().getPlayerList().getPlayer(seed.getUUID("owner"));
            target.hurt(owner==null?level.damageSources().magic():level.damageSources().indirectMagic(owner,owner),Math.max(4,growth/5F));}
    }
    static void pulse(ServerLevel level,ServerPlayer owner,BlockPos center,boolean grove){
        double radius=grove?24:20;
        if(owner.position().distanceToSqr(Vec3.atCenterOf(center))<=radius*radius)bless(owner,grove);
        for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,new AABB(center).inflate(radius))){
            if(target==owner)continue;
            if(ally(target,owner))bless(target,grove);
            else if(hostile(target,owner)){
                target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,60,3));target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,60,grove?6:2));
                if(grove){target.hurt(level.damageSources().indirectMagic(owner,owner),16);target.setDeltaMovement(target.getDeltaMovement().scale(.1));}
            }
        }
    }
    private static void bless(LivingEntity target,boolean grove){
        target.heal(grove?6:10);target.addEffect(new MobEffectInstance(MobEffects.REGENERATION,60,2));target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,60,1));
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        HyperGermination data=get(level);long now=level.getGameTime();
        if(data.auras.removeIf(a->now>=a.until))data.setDirty();if(now%20!=0)return;
        for(Aura aura:data.auras){
            if(!level.hasChunkAt(aura.center))continue;
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(aura.owner);if(owner==null||owner.level()!=level)continue;
            pulse(level,owner,aura.center,aura.grove);
            level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,aura.center.getX(),aura.center.getY()+3,aura.center.getZ(),60,12,3,12,.02);
        }
    }
}
