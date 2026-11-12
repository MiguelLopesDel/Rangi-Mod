package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.arms.ArmLootMotion;
import io.github.miguellopesdel.rangi.network.ArmLootPacket;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.Map;

/** Courier animation shares the legion mesh; its clock survives each position snapshot. */
public final class ClientArmLoot {
    private record Motion(Vec3 from, Vec3 to, long born, long released) {
        // A render frame already executing during reload may still call this constructor.
        Motion(Vec3 from, Vec3 to) { this(from,to,0,0); }
    }
    private record Delivery(Map<Integer, Motion> items, long at, long tick) { }
    private static final Map<Integer, Delivery> OWNERS = new HashMap<>();
    private static final Map<Integer, Motion> ITEMS = new HashMap<>();
    private static final Map<Integer, Long> TIMES = new HashMap<>();
    private static Object world;
    private static long frame;
    private static double renderTick;
    private ClientArmLoot() { }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) { world = current; OWNERS.clear(); ITEMS.clear(); TIMES.clear(); }
    }
    public static void beginFrame() {
        sync(); frame = Util.getMillis(); var mc = Minecraft.getInstance();
        renderTick = mc.level == null ? 0 : mc.level.getGameTime() + mc.getFrameTime();
    }
    public static boolean active() { sync(); return !OWNERS.isEmpty(); }
    private static Vec3 position(Motion motion, long at) {
        if (motion.released != 0) return motion.from.lerp(motion.to, ArmLootMotion.handoff(renderTick-motion.released));
        return motion.from.lerp(motion.to, Math.max(0, Math.min(1, (frame-at)/200.0)));
    }
    public static void accept(ArmLootPacket packet) {
        sync(); var level = Minecraft.getInstance().level;
        if (level == null) return;
        Delivery old = OWNERS.remove(packet.owner());
        long now = Util.getMillis(), tick = level.getGameTime();
        if (old != null) for(int id : old.items.keySet()) { ITEMS.remove(id); TIMES.remove(id); }
        Map<Integer, Motion> motions = new HashMap<>();
        for(int i=0;i<packet.items().length;i++) {
            int id = packet.items()[i];
            Vec3 to = new Vec3(packet.positions()[i*3], packet.positions()[i*3+1], packet.positions()[i*3+2]);
            Motion previous = old == null ? null : old.items.get(id);
            Entity entity = level.getEntity(id);
            Vec3 from = previous != null ? position(previous, old.at) : entity == null ? to : entity.position();
            Motion motion = new Motion(from,to,previous == null ? tick : previous.born,0);
            motions.put(id,motion); ITEMS.put(id,motion); TIMES.put(id,now);
        }
        Entity owner = level.getEntity(packet.owner());
        if (old != null) for(var entry : old.items.entrySet()) {
            if (motions.containsKey(entry.getKey())) continue;
            Motion motion = entry.getValue();
            if (motion.released != 0 && tick-motion.released >= ArmLootMotion.RELEASE_TICKS) continue;
            if (motion.released != 0) { motions.put(entry.getKey(),motion); continue; }
            Vec3 point = position(motion,old.at);
            Vec3 target = owner == null ? point : new Vec3(owner.getX(), Math.max(level.getMinBuildHeight()+2,owner.getY()+1), owner.getZ());
            motions.put(entry.getKey(),new Motion(point,target,motion.born,Math.max(1,tick)));
        }
        if (!motions.isEmpty()) OWNERS.put(packet.owner(),new Delivery(motions,now,tick));
    }
    public static Boolean visible(Entity entity, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) {
        if (!(entity instanceof ItemEntity) || ITEMS.isEmpty()) return null;
        Motion motion = ITEMS.get(entity.getId());
        if (motion == null) return null;
        Vec3 point = position(motion, TIMES.get(entity.getId()));
        return point.distanceToSqr(x,y,z) <= 192*192 && frustum.isVisible(new AABB(point,point).inflate(1));
    }
    public static void pose(Entity entity, float partial, PoseStack pose) {
        if (!(entity instanceof ItemEntity) || ITEMS.isEmpty()) return;
        sync(); Motion motion = ITEMS.get(entity.getId());
        if (motion == null) return;
        Vec3 point = position(motion,TIMES.get(entity.getId()));
        pose.translate(point.x-net.minecraft.util.Mth.lerp(partial,entity.xOld,entity.getX()),
                point.y-net.minecraft.util.Mth.lerp(partial,entity.yOld,entity.getY()),
                point.z-net.minecraft.util.Mth.lerp(partial,entity.zOld,entity.getZ()));
    }
    static void append(ClientArms.Frame mesh, Vec3 cam, double clock) {
        sync(); var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var owners = OWNERS.entrySet().iterator();
        while(owners.hasNext()) {
            var group = owners.next();
            Delivery delivery = group.getValue();
            Entity owner = mc.level.getEntity(group.getKey());
            // (hidden arms: the things they bring come on their own)
            boolean unseen = ClientArms.hidden(group.getKey());
            if(mc.level.getGameTime()-delivery.tick>60) {
                for(int id:delivery.items.keySet()) { ITEMS.remove(id); TIMES.remove(id); }
                owners.remove(); continue;
            }
            var entries = delivery.items.entrySet().iterator();
            while(entries.hasNext()) {
                var entry = entries.next(); Motion motion = entry.getValue();
                Vec3 point=position(motion,delivery.at);
                double age=clock-motion.born;
                if (motion.released == 0) {
                    Entity item = mc.level.getEntity(entry.getKey());
                    if ((item == null || item.isRemoved()) && age > 10) {
                        Vec3 target = owner == null ? point : new Vec3(owner.getX(),Math.max(mc.level.getMinBuildHeight()+2,owner.getY()+1),owner.getZ());
                        motion = new Motion(point,target,motion.born,Math.max(1,mc.level.getGameTime()));
                        entry.setValue(motion); ITEMS.remove(entry.getKey()); TIMES.remove(entry.getKey());
                    }
                }
                double released = motion.released == 0 ? -1 : clock-motion.released;
                if(released >= ArmLootMotion.RELEASE_TICKS) { entries.remove(); continue; }
                if(point.distanceToSqr(cam)>192*192 || !mc.levelRenderer.getFrustum().isVisible(new AABB(point,point).inflate(2))) continue;
                Vec3 travel=motion.to.subtract(motion.from).multiply(1,0,1);
                if (travel.lengthSqr() < 1e-6 && owner != null) travel=owner.position().subtract(point).multiply(1,0,1);
                if (!unseen) courier(mesh,point,travel,clock,entry.getKey(),cam,age,released);
            }
            if(delivery.items.isEmpty()) owners.remove();
        }
    }
    static void courier(ClientArms.Frame mesh, Vec3 point, Vec3 travel, double clock, int seed, Vec3 cam) {
        courier(mesh,point,travel,clock,seed,cam,24,-1);
    }
    static void courier(ClientArms.Frame mesh, Vec3 point, Vec3 travel, double clock, int seed, Vec3 cam,
                        double age, double releasedAge) {
        double grow = releasedAge < 0 ? ArmLootMotion.growth(age) : ArmLootMotion.fade(releasedAge);
        if(grow < .001) return;
        // the fingers away from where it is going (the wrist leads, toward the owner), as a hand brings something to someone
        Vec3 dir=travel.lengthSqr()<1e-6?new Vec3(0,0,1):travel.normalize().scale(-1);
        double approach = releasedAge < 0 ? 1-ArmLootMotion.reach(age) : 0;
        Vec3 wrist=point.subtract(dir.scale(.24+approach*.3)).add(0,.16-approach*.7,0);
        double curl = releasedAge < 0 ? ArmLootMotion.curl(age) : ArmLootMotion.opening(releasedAge);
        ClientArms.hand(mesh,wrist,dir,new Vec3(0,-1,0),1,1.1,curl,.1,
                clock,seed,grow,wrist,cam);
        // A short rounded wrist makes the carrier read as a hand reaching out of shadow.
        Vec3 root=wrist.subtract(dir.scale(.65)).add(0,-.8,0);
        ClientArms.SurfacePath sleeve=mesh.tube(9,10,false);
        for(int i=0;i<9;i++) {
            double t=i/8.0;
            Vec3 p=root.lerp(wrist,t).add(0,Math.sin(Math.PI*t)*.1*grow,0);
            sleeve.coordinates[i*3]=p.x-cam.x;sleeve.coordinates[i*3+1]=p.y-cam.y;sleeve.coordinates[i*3+2]=p.z-cam.z;
            sleeve.radius[i]=(.07+.04*Math.sin(Math.PI*t))*grow;
            sleeve.alpha[i]=(float)(grow*(.2+.8*t));
        }
    }
}
