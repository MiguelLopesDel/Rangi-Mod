package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.authority.Division;
import io.github.miguellopesdel.rangi.network.DivisionPacket;
import io.github.miguellopesdel.rangi.mixin.AgeableModelAccessor;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

import java.util.*;

/** Closed model parts separate at their joints; shared renderer models are restored after every draw. */
public final class ClientBodyDivision {
    private static final Map<Integer,View> VIEWS=new HashMap<>();
    private static final Deque<Frame> FRAMES=new ArrayDeque<>();
    private static Object world;
    private static final Map<EntityModel<?>,List<Binding>> BINDINGS=new WeakHashMap<>();
    private static final Frame WHOLE=new Frame(null,0);
    private static final class View {
        final UUID uuid;
        final Map<EntityModel<?>,List<Pose>> frozen=new IdentityHashMap<>();
        float separation;
        boolean returning;
        int missing;
        View(UUID uuid,float separation){this.uuid=uuid;this.separation=separation;}
    }
    private record Pose(PartPose position,float xScale,float yScale,float zScale) {
        static Pose of(ModelPart part){return new Pose(part.storePose(),part.xScale,part.yScale,part.zScale);}
        void apply(ModelPart part){part.loadPose(position);part.xScale=xScale;part.yScale=yScale;part.zScale=zScale;}
    }
    private record Binding(ModelPart part,float x,float y,float z){ }
    private record Saved(List<Binding> parts,List<Pose> poses){ }
    private static final class Frame {
        final View view;
        final float amount;
        final Map<EntityModel<?>,Saved> restore=new IdentityHashMap<>();
        Frame(View view,float amount){this.view=view;this.amount=amount;}
    }
    private ClientBodyDivision(){ }
    private static void sync(){Object next=Minecraft.getInstance().level;if(world!=next){world=next;VIEWS.clear();FRAMES.clear();Division.CLIENT.clear();}}
    public static void update(DivisionPacket packet){
        sync();View view=VIEWS.get(packet.entityId());
        if(packet.on()){
            if(view==null||!view.uuid.equals(packet.uuid())){view=new View(packet.uuid(),Math.max(0,Math.min(10,packet.elapsed())));VIEWS.put(packet.entityId(),view);}
            view.returning=false;Division.CLIENT.add(packet.entityId());
        }else if(packet.remaining()>0){
            if(view==null||!view.uuid.equals(packet.uuid())){view=new View(packet.uuid(),Math.min(10,packet.remaining()));VIEWS.put(packet.entityId(),view);}
            view.returning=true;Division.CLIENT.add(packet.entityId());
        }else if(view!=null&&view.uuid.equals(packet.uuid())){VIEWS.remove(packet.entityId());Division.CLIENT.remove(packet.entityId());}
    }
    public static void tick(){
        sync();var level=Minecraft.getInstance().level;if(level==null)return;
        VIEWS.entrySet().removeIf(entry->{
            View view=entry.getValue();Entity entity=level.getEntity(entry.getKey());
            boolean stale=entity!=null&&!entity.getUUID().equals(view.uuid)||entity==null&&++view.missing>40;
            if(entity!=null)view.missing=0;
            view.separation=Math.max(0,Math.min(10,view.separation+(view.returning?-1:1)));
            if(stale||view.returning&&view.separation==0){Division.CLIENT.remove(entry.getKey());return true;}return false;
        });
    }
    public static float apart(Entity entity,float partial){
        View view=VIEWS.get(entity.getId());if(view==null||!view.uuid.equals(entity.getUUID()))return 0;
        float t=Math.max(0,Math.min(1,(view.separation+(view.returning?-partial:partial))/10));return t*t*(3-2*t);
    }
    public static boolean frozen(Entity entity){View view=VIEWS.get(entity.getId());return view!=null&&view.uuid.equals(entity.getUUID());}
    public static void begin(LivingEntity entity,float partial){View view=VIEWS.get(entity.getId());FRAMES.push(view!=null&&view.uuid.equals(entity.getUUID())?new Frame(view,apart(entity,partial)):WHOLE);}
    public static void end(){
        Frame frame=FRAMES.poll();if(frame==null)return;
        frame.restore.values().forEach(saved->{for(int i=0;i<saved.parts.size();i++)saved.poses.get(i).apply(saved.parts.get(i).part);});
    }
    public static boolean anatomical(Entity entity){
        if(!(entity instanceof LivingEntity))return false;
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        return renderer instanceof LivingEntityRenderer<?,?> living&&!bindings(living.getModel()).isEmpty();
    }
    public static void pose(EntityModel<?> model){
        Frame frame=FRAMES.peek();if(frame==null||frame.view==null)return;
        List<Binding> parts=bindings(model);if(parts.isEmpty())return;
        if(!frame.restore.containsKey(model))frame.restore.put(model,new Saved(parts,parts.stream().map(p->Pose.of(p.part)).toList()));
        List<Pose> frozen=frame.view.frozen.computeIfAbsent(model,key->parts.stream().map(p->Pose.of(p.part)).toList());
        for(int i=0;i<parts.size();i++){
            Binding p=parts.get(i);frozen.get(i).apply(p.part);
            p.part.x+=p.x*frame.amount;p.part.y+=p.y*frame.amount;p.part.z+=p.z*frame.amount;
        }
    }
    private static List<Binding> bindings(EntityModel<?> model){return BINDINGS.computeIfAbsent(model,ClientBodyDivision::createBindings);}
    private static List<Binding> createBindings(EntityModel<?> model){
        if(model instanceof HumanoidModel<?> m){
            List<Binding> out=new ArrayList<>(List.of(new Binding(m.head,0,-10,0),new Binding(m.hat,0,-10,0),
                    new Binding(m.body,0,0,0),new Binding(m.rightArm,-6,-1,1),new Binding(m.leftArm,6,-1,-1),
                    new Binding(m.rightLeg,-5,-2,2),new Binding(m.leftLeg,5,-2,-2)));
            if(model instanceof PlayerModel<?> p)out.addAll(List.of(new Binding(p.rightSleeve,-6,-1,1),new Binding(p.leftSleeve,6,-1,-1),
                    new Binding(p.rightPants,-5,-2,2),new Binding(p.leftPants,5,-2,-2),new Binding(p.jacket,0,0,0)));
            return out;
        }
        if(model instanceof QuadrupedModel<?> && model instanceof AgeableModelAccessor access){
            List<ModelPart> head=new ArrayList<>(),body=new ArrayList<>();access.rangi$headParts().forEach(head::add);access.rangi$bodyParts().forEach(body::add);
            if(head.isEmpty()||body.size()<5)return List.of();
            return List.of(new Binding(head.get(0),0,-10,-8),new Binding(body.get(0),0,0,0),new Binding(body.get(1),-4,-2,5),
                    new Binding(body.get(2),4,-2,5),new Binding(body.get(3),-4,-2,-5),new Binding(body.get(4),4,-2,-5));
        }
        if(model instanceof HierarchicalModel<?> hierarchical){
            ModelPart root=hierarchical.root();List<Binding> out=new ArrayList<>();
            named(root,out,"head",0,-7,-2);named(root,out,"body",0,0,0);named(root,out,"body0",0,0,0);named(root,out,"body1",0,2,3);
            named(root,out,"right_arm",-6,-1,1);named(root,out,"left_arm",6,-1,-1);
            named(root,out,"right_leg",-5,-2,2);named(root,out,"left_leg",5,-2,-2);
            named(root,out,"right_hind_leg",-4,-2,5);named(root,out,"left_hind_leg",4,-2,5);
            named(root,out,"right_front_leg",-4,-2,-5);named(root,out,"left_front_leg",4,-2,-5);
            named(root,out,"right_middle_hind_leg",-6,1,3);named(root,out,"left_middle_hind_leg",6,1,3);
            named(root,out,"right_middle_front_leg",-6,1,-3);named(root,out,"left_middle_front_leg",6,1,-3);
            return out.size()>=4?out:List.of();
        }
        return List.of();
    }
    private static void named(ModelPart root,List<Binding> out,String name,float x,float y,float z){if(root.hasChild(name))out.add(new Binding(root.getChild(name),x,y,z));}

    /** Spatial fallback for renderers without an accessible bone model: six regions, never three height bands. */
    public static Vector3f[] offsets(LivingEntity e,float partial){
        float k=apart(e,partial),s=Math.max(.6F,e.getBbWidth());
        float yaw=(float)Math.toRadians(e.yBodyRot),rx=-(float)Math.cos(yaw),rz=-(float)Math.sin(yaw);
        return new Vector3f[]{new Vector3f(0,.5F*k,0),new Vector3f(),new Vector3f(rx*s*k*.65F,.08F*k,rz*s*k*.65F),
                new Vector3f(-rx*s*k*.65F,.08F*k,-rz*s*k*.65F),new Vector3f(rx*s*k*.32F,.12F*k,rz*s*k*.32F),
                new Vector3f(-rx*s*k*.32F,.12F*k,-rz*s*k*.32F)};
    }
}
