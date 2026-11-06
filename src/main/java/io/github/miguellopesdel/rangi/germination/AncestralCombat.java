package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraftforge.registries.ForgeRegistries;

/** Encounter memory: unsuccessful contact precedes boss-specific understanding. */
public final class AncestralCombat {
    public static String species(LivingEntity entity){return String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()));}
    public static void observe(ColossalTrees.Tree t,LivingEntity target,int ticks){String key=species(target);t.knowledge.putInt(key,Math.min(72000,t.knowledge.getInt(key)+ticks));}
    public static boolean learned(ColossalTrees.Tree t,String species){return AncestralEcology.tier(t)>=3&&t.knowledge.getInt(species)>=200;}
    public static boolean strike(ServerLevel level,ColossalTrees.Tree t,LivingEntity attacker,LivingEntity target){
        String species=species(target);float amount=AncestralEcology.damage(t);boolean learned=learned(t,species);
        DamageSource source;
        if(learned){
            source=new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.ANCESTRAL_INSIGHT),attacker,attacker);
            if(species.contains("draconic")&&species.contains("guardian")){
                guardian(level,t,attacker,target,amount);
                // This boss checks the exact vanilla explosion key, not only its damage tag.
                source=level.damageSources().explosion(attacker,null);
            }
        }else source=level.damageSources().mobAttack(attacker);
        lash(level,attacker,target);
        target.invulnerableTime=0;
        float before=target.getHealth();boolean struck;
        if(target.isMultipartEntity()&&target.getParts()!=null){
            net.minecraftforge.entity.PartEntity<?> best=null;double distance=Double.MAX_VALUE;
            for(var part:target.getParts())if(part.distanceToSqr(attacker)<distance){best=part;distance=part.distanceToSqr(attacker);}
            struck=best!=null?best.hurt(source,amount):target.hurt(source,amount);
        }else struck=target.hurt(source,amount);
        if(learned)understood(target,source,before,amount);
        return struck||learned;
    }
    /**
     * What the tree has come to understand about a creature cannot be turned aside: when the
     * creature's own defence refuses or cuts the blow (as some bosses do from the front),
     * the rest lands anyway. A totem or anything that revives it on death still can.
     */
    private static void understood(LivingEntity target,DamageSource source,float before,float amount){
        if(!target.isAlive()||target instanceof net.minecraft.server.level.ServerPlayer player&&io.github.miguellopesdel.rangi.heart.HeartGuard.hasHeart(player))return;
        float left=before-amount;
        if(target.getHealth()<=Math.max(0F,left))return; // it took the blow the ordinary way
        if(left>0F){io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(()->target.setHealth(left));return;}
        if(((io.github.miguellopesdel.rangi.mixin.LivingEntityInvoker)target).rangi$checkTotemDeathProtection(source))return;
        io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(()->target.setHealth(0F));
        target.die(source);
    }
    /**
     * What a strike looks like: a root lashes from the tree (or its guardian) to the target and
     * bursts out of the ground beneath it, with a crack of wood.
     */
    static void lash(ServerLevel level,LivingEntity from,LivingEntity target){
        var root=new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                io.github.miguellopesdel.rangi.registry.ModFlora.ANCESTRAL_ROOT.get().defaultBlockState());
        net.minecraft.world.phys.Vec3 a=from.position().add(0,from.getBbHeight()*.5,0),b=target.position().add(0,target.getBbHeight()*.5,0);
        double length=a.distanceTo(b);int steps=(int)Math.min(48,Math.max(2,length*1.5));
        for(int i=0;i<=steps;i++){
            double f=i/(double)steps;net.minecraft.world.phys.Vec3 p=a.lerp(b,f).add(0,Math.sin(f*Math.PI)*Math.min(4,length*.15),0); // a whip's arc
            level.sendParticles(root,p.x,p.y,p.z,1,.05,.05,.05,0);
        }
        // the root erupting from the ground under the target
        for(int i=0;i<10;i++)level.sendParticles(root,target.getX(),target.getY()+i*target.getBbHeight()/10,target.getZ(),3,.25,.05,.25,.1);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,target.getX(),target.getY()+target.getBbHeight()*.5,target.getZ(),12,.4,.4,.4,.3);
        level.playSound(null,target.getX(),target.getY(),target.getZ(),net.minecraft.sounds.SoundEvents.EVOKER_FANGS_ATTACK,net.minecraft.sounds.SoundSource.HOSTILE,1.0F,.6F+level.random.nextFloat()*.2F);
        level.playSound(null,target.getX(),target.getY(),target.getZ(),net.minecraft.sounds.SoundEvents.ROOTED_DIRT_BREAK,net.minecraft.sounds.SoundSource.HOSTILE,1.2F,.7F);
    }
    private static Object invoke(Object object,String method,Class<?>[] types,Object...args){
        try{return object.getClass().getMethod(method,types).invoke(object,args);}catch(ReflectiveOperationException|LinkageError unavailable){return null;}
    }
    private static void guardian(ServerLevel level,ColossalTrees.Tree tree,LivingEntity attacker,LivingEntity guardian,float damage){
        Object manager=invoke(guardian,"getFightManager",new Class<?>[0]);
        Object crystals=manager==null?null:invoke(manager,"getCrystals",new Class<?>[0]);
        if(crystals instanceof Iterable<?> standing)for(Object crystal:standing)if(crystal instanceof Entity entity&&entity.isAlive()){
            // Acquired knowledge destabilizes a real crystal, then attacks through its own damage path.
            invoke(crystal,"setUnstableTime",new Class<?>[]{int.class},100);
            invoke(crystal,"setShieldPower",new Class<?>[]{float.class},0F);
            entity.hurt(level.damageSources().explosion(attacker,null),damage);
        }
        Object shield=invoke(guardian,"getShieldPower",new Class<?>[0]);
        if(shield instanceof Number value)invoke(guardian,"setShieldPower",new Class<?>[]{float.class},Math.max(0,value.floatValue()-damage));
    }
    private AncestralCombat(){}
}
