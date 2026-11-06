package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.DivisionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A divided body remains one living entity: no cloned inventory, health pool or death loot. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class BodyDivision {
    private static final String TAG="rangi:body_division";
    public static final int TRANSITION=10;
    private static final Map<UUID,State> ACTIVE=new HashMap<>();
    private static final class State {
        final UUID owner;
        final long started;
        long until;
        boolean returning;
        Vec3 anchor;
        State(UUID owner,long started,long until){this.owner=owner;this.started=started;this.until=until;}
    }
    private BodyDivision(){ }
    public static boolean active(LivingEntity e){return e.level().isClientSide?Division.CLIENT.contains(e.getId()):ACTIVE.containsKey(e.getUUID());}
    public static boolean canAct(Entity e){return !(e instanceof LivingEntity living)||!active(living);}
    /** Eligibility is checked when casting, not again during an existing division. */
    public static boolean eligible(ServerPlayer caster, LivingEntity target) {
        if (target.getHealth() <= target.getMaxHealth() * 0.5F) return true;
        CompoundTag hits = caster.getPersistentData().getCompound("rangi:division_hits");
        String key = target.getUUID().toString();
        long now = caster.server.getLevel(net.minecraft.world.level.Level.OVERWORLD).getGameTime();
        long age = now - hits.getLong(key);
        return hits.contains(key) && age >= 0 && age <= 400;
    }
    public static boolean cast(ServerPlayer caster, LivingEntity target, int ticks) {
        if (!canAct(caster) || !eligible(caster, target)) return false;
        split(caster.getUUID(), target, ticks);
        return active(target);
    }
    /** Canceled attacks still count: a time barrier stops damage, not the hostile attempt. */
    @SubscribeEvent(priority=EventPriority.LOWEST, receiveCanceled=true)
    public static void attemptedHit(LivingAttackEvent event) {
        if (event.getEntity() instanceof ServerPlayer victim && event.getSource().getEntity() instanceof LivingEntity attacker)
            recordAttempt(victim, attacker);
    }
    @SubscribeEvent
    public static void rangedAttempt(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && !event.loadedFromDisk()
                && event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile
                && projectile.getOwner() instanceof Mob attacker && attacker.getTarget() instanceof ServerPlayer victim)
            recordAttempt(victim, attacker);
    }
    public static void recordAttempt(ServerPlayer victim, LivingEntity attacker) {
        if (attacker == victim) return;
        CompoundTag hits = victim.getPersistentData().getCompound("rangi:division_hits");
        long now = victim.server.overworld().getGameTime();
        for (String key : java.util.Set.copyOf(hits.getAllKeys())) {
            long age = now - hits.getLong(key);
            if (age < 0 || age > 400) hits.remove(key);
        }
        hits.putLong(attacker.getUUID().toString(), now);
        victim.getPersistentData().put("rangi:division_hits", hits);
    }
    @SubscribeEvent(receiveCanceled=true)
    public static void playerAttempt(AttackEntityEvent event) {
        if (event.getTarget() instanceof ServerPlayer victim) recordAttempt(victim, event.getEntity());
    }
    public static void split(UUID owner,LivingEntity target,int ticks){
        if(target.level().isClientSide||!target.isAlive()||ticks<=0)return;
        long now=target.level().getGameTime();State old=ACTIVE.get(target.getUUID());
        if(old!=null)return; // A repeated cast must not restart the animation or steal its owner.
        State s=new State(owner,now,now+ticks);s.anchor=target.position();ACTIVE.put(target.getUUID(),s);save(target,s);
        target.stopUsingItem();target.setDeltaMovement(Vec3.ZERO);target.fallDistance=0;
        if(target instanceof Mob mob){mob.getNavigation().stop();mob.setTarget(null);}
        send(target,s,true,null);
    }
    public static void clear(LivingEntity target){
        State s=ACTIVE.remove(target.getUUID());target.getPersistentData().remove(TAG);
        if(s!=null)send(target,s,false,null);
    }
    public static boolean reunite(ServerPlayer caster,LivingEntity target){
        State s=ACTIVE.get(target.getUUID());if(s==null||s.owner!=null&&!s.owner.equals(caster.getUUID()))return false;
        if(!s.returning){s.returning=true;s.until=target.level().getGameTime()+TRANSITION;save(target,s);send(target,s,false,null);}return true;
    }
    static boolean prolong(LivingEntity target,boolean forever){
        State s=ACTIVE.get(target.getUUID());if(s==null)return false;
        s.until=forever?Long.MAX_VALUE:target.level().getGameTime()+Division.TICKS;
        if(s.returning){s.returning=false;send(target,s,true,null);}save(target,s);return true;
    }
    private static void save(LivingEntity target,State s){
        CompoundTag t=new CompoundTag();if(s.owner!=null)t.putUUID("owner",s.owner);
        if(s.anchor!=null){t.putDouble("x",s.anchor.x);t.putDouble("y",s.anchor.y);t.putDouble("z",s.anchor.z);}
        t.putString("dimension",target.level().dimension().location().toString());
        t.putLong("started",s.started);t.putLong("until",s.until);t.putBoolean("returning",s.returning);
        target.getPersistentData().put(TAG,t);
    }
    private static void send(LivingEntity target,State s,boolean on,ServerPlayer viewer){
        int elapsed=(int)Math.min(TRANSITION,Math.max(0,target.level().getGameTime()-s.started));
        int remaining=ACTIVE.containsKey(target.getUUID())?(int)Math.min(Integer.MAX_VALUE,Math.max(0,s.until-target.level().getGameTime())):0;
        DivisionPacket packet=new DivisionPacket(target.getId(),target.getUUID(),on,elapsed,remaining);
        if(viewer==null)RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->target),packet);
        else RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->viewer),packet);
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        for(var entry:Map.copyOf(ACTIVE).entrySet()){
            if(!(level.getEntity(entry.getKey()) instanceof LivingEntity living))continue;
            State s=entry.getValue();long now=level.getGameTime();
            if(!living.isAlive()||now>=s.until){clear(living);continue;}
            if(!s.returning&&s.until!=Long.MAX_VALUE&&s.until-now<=TRANSITION){s.returning=true;save(living,s);send(living,s,false,null);}
            living.setDeltaMovement(Vec3.ZERO);living.fallDistance=0;living.stopUsingItem();
            living.setOldPosAndRot();living.yBodyRotO=living.yBodyRot;living.yHeadRotO=living.yHeadRot;
        }
    }
    /** Server-authoritative player movement, without continuously teleporting ordinary clients. */
    @SubscribeEvent public static void playerTick(TickEvent.PlayerTickEvent event){
        if(!(event.player instanceof ServerPlayer p)||!active(p))return;
        State state=ACTIVE.get(p.getUUID());
        if(event.phase==TickEvent.Phase.START){
            p.setDeltaMovement(Vec3.ZERO);p.xxa=0;p.zza=0;p.setJumping(false);p.stopUsingItem();
        }else{
            if(state!=null&&state.anchor!=null&&p.position().distanceToSqr(state.anchor)>1e-6)
                p.connection.teleport(state.anchor.x,state.anchor.y,state.anchor.z,p.getYRot(),p.getXRot());
            p.setDeltaMovement(Vec3.ZERO);p.fallDistance=0;p.stopUsingItem();
        }
    }

    @SubscribeEvent public static void joinWorld(EntityJoinLevelEvent e){
        if(e.getLevel().isClientSide()||!(e.getEntity() instanceof LivingEntity target)||!target.getPersistentData().contains(TAG))return;
        CompoundTag t=target.getPersistentData().getCompound(TAG);long until=t.getLong("until");
        if(!target.isAlive()||until<=e.getLevel().getGameTime()){target.getPersistentData().remove(TAG);ACTIVE.remove(target.getUUID());return;}
        State s=new State(t.hasUUID("owner")?t.getUUID("owner"):null,t.getLong("started"),until);s.returning=t.getBoolean("returning");s.anchor=t.contains("x")&&t.getString("dimension").equals(target.level().dimension().location().toString())?new Vec3(t.getDouble("x"),t.getDouble("y"),t.getDouble("z")):target.position();ACTIVE.put(target.getUUID(),s);
        if(target instanceof ServerPlayer)send(target,s,!s.returning,null);
    }
    @SubscribeEvent public static void leaveWorld(EntityLeaveLevelEvent e){
        if(e.getLevel().isClientSide())return;
        Entity target=e.getEntity();State s=ACTIVE.remove(target.getUUID());
        if(s!=null&&target instanceof LivingEntity living){
            if(target.getRemovalReason()!=null&&target.getRemovalReason().shouldDestroy())target.getPersistentData().remove(TAG);
            else save(living,s);
        }
    }
    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking e){
        if(e.getEntity() instanceof ServerPlayer viewer&&e.getTarget() instanceof LivingEntity target){State s=ACTIVE.get(target.getUUID());if(s!=null)send(target,s,!s.returning,viewer);}
    }
    @SubscribeEvent public static void stop(net.minecraftforge.event.server.ServerStoppedEvent e){ACTIVE.clear();}
    @SubscribeEvent public static void death(LivingDeathEvent e){if(!e.getEntity().level().isClientSide)clear(e.getEntity());}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attack(LivingAttackEvent e){if(e.getSource().getDirectEntity()==e.getSource().getEntity()&&!canAct(e.getSource().getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void knockback(LivingKnockBackEvent e){if(active(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void playerAttack(AttackEntityEvent e){if(active(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void interact(PlayerInteractEvent e){if(e.isCancelable()&&active(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent e){if(active(e.getPlayer()))e.setCanceled(true);}
    @SubscribeEvent public static void placing(BlockEvent.EntityPlaceEvent e){if(!canAct(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void itemUse(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Start e){if(active(e.getEntity()))e.setCanceled(true);}
}
