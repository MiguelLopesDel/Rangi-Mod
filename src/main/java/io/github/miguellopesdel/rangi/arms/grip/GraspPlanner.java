package io.github.miguellopesdel.rangi.arms.grip;

import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Bounded contact planning against occupied surfaces. No block names or whole-piece box contacts. */
public final class GraspPlanner {
    public record Plan(List<GraspHand> hands,boolean supported) {
        public Plan {hands=List.copyOf(hands);}
    }
    public record Prepared(Plan holding,List<List<GraspHand>> extractionOptions) {
        public Prepared {extractionOptions=extractionOptions.stream().map(List::copyOf).toList();}
        public List<GraspHand> extraction(){return extractionOptions.isEmpty()?List.of():extractionOptions.get(0);}
    }
    public static Prepared prepare(GraspGeometry geometry) {
        return new Prepared(plan(geometry),approaches(geometry));
    }
    private static final double GAP=.006,MIN_LENGTH=7.8;
    private GraspPlanner() { }

    public static Plan plan(GraspGeometry geometry) {
        if(geometry.isEmpty())return new Plan(List.of(),false);
        if(geometry.bounds.getYsize()>Math.max(geometry.bounds.getXsize(),geometry.bounds.getZsize())*2) {
            var enclosing=clamp(geometry);if(enclosing.size()==2)return new Plan(enclosing,true);
        }
        double length=Math.max(MIN_LENGTH,Math.max(geometry.bounds.getXsize(),geometry.bounds.getZsize())/5);
        int nx=Math.max(1,(int)Math.ceil(geometry.bounds.getXsize()/(length*.5)));
        int nz=Math.max(1,(int)Math.ceil(geometry.bounds.getZsize()/(length*.5)));
        ArrayList<GraspHand> hands=new ArrayList<>();
        Set<GraspGeometry.Patch> used=new HashSet<>();
        for(int ix=0;ix<nx;ix++)for(int iz=0;iz<nz;iz++) {
            double tx=nx==1?geometry.centre.x:geometry.bounds.minX+(ix+.5)*geometry.bounds.getXsize()/nx;
            double tz=nz==1?geometry.centre.z:geometry.bounds.minZ+(iz+.5)*geometry.bounds.getZsize()/nz;
            ArrayList<GraspGeometry.Patch> candidates=new ArrayList<>(geometry.supports());
            candidates.sort(Comparator.comparingDouble(p->square(p.point().x-tx)+square(p.point().z-tz)));
            int tries=0;
            for(var patch:candidates) {
                if(used.contains(patch))continue;
                if(++tries>12)break;
                Vec3 direction=new Vec3(patch.point().x-geometry.centre.x,0,patch.point().z-geometry.centre.z);
                if(direction.lengthSqr()<.01)direction=new Vec3(ix<nx/2.0?-1:1,0,0);
                if(Math.abs(direction.x)>Math.abs(direction.z))direction=new Vec3(Math.signum(direction.x),0,0);
                else direction=new Vec3(0,0,Math.signum(direction.z));
                Vec3 anchor=new Vec3(Math.max(patch.face().minX+.01,Math.min(patch.face().maxX-.01,tx)),patch.point().y,Math.max(patch.face().minZ+.01,Math.min(patch.face().maxZ-.01,tz)));
                GraspHand hand=support(geometry,anchor,direction,length);
                if(hand==null)continue;
                boolean crowded=false;
                for(GraspHand other:hands)if(other.palm.centre().multiply(1,0,1).distanceToSqr(hand.palm.centre().multiply(1,0,1))<square(length*.25)){crowded=true;break;}
                if(crowded)continue;
                used.add(patch);hands.add(hand);break;
            }
        }
        return new Plan(hands,!hands.isEmpty()&&supportContains(geometry,hands));
    }

    private static boolean supportContains(GraspGeometry g,List<GraspHand> hands) {
        ArrayList<Vec3> points=new ArrayList<>();
        for(GraspHand h:hands)for(var c:h.contacts)if(c.finger()<0)points.add(c.point());
        points.sort(Comparator.comparingDouble((Vec3 p)->p.x).thenComparingDouble(p->p.z));
        if(points.isEmpty())return false;
        ArrayList<Vec3> hull=new ArrayList<>();
        for(Vec3 p:points){while(hull.size()>=2&&cross(hull.get(hull.size()-2),hull.get(hull.size()-1),p)<=0)hull.remove(hull.size()-1);hull.add(p);}
        int lower=hull.size();
        for(int i=points.size()-2;i>=0;i--){Vec3 p=points.get(i);while(hull.size()>lower&&cross(hull.get(hull.size()-2),hull.get(hull.size()-1),p)<=0)hull.remove(hull.size()-1);hull.add(p);}
        if(hull.size()>1)hull.remove(hull.size()-1);
        if(hull.size()==1)return hull.get(0).multiply(1,0,1).distanceTo(g.centre.multiply(1,0,1))<.04;
        if(hull.size()==2) {
            Vec3 a=hull.get(0),b=hull.get(1);double len=square(b.x-a.x)+square(b.z-a.z);
            double t=len==0?0:Math.max(0,Math.min(1,((g.centre.x-a.x)*(b.x-a.x)+(g.centre.z-a.z)*(b.z-a.z))/len));
            return Math.hypot(g.centre.x-a.x-(b.x-a.x)*t,g.centre.z-a.z-(b.z-a.z)*t)<.04;
        }
        for(int i=0;i<hull.size();i++)if(cross(hull.get(i),hull.get((i+1)%hull.size()),g.centre)<-.002)return false;
        return true;
    }
    private static double cross(Vec3 a,Vec3 b,Vec3 c){return (b.x-a.x)*(c.z-a.z)-(b.z-a.z)*(c.x-a.x);}

    private static List<GraspHand> clamp(GraspGeometry geometry) {
        ArrayList<GraspHand> pair=new ArrayList<>();
        double length=Math.min(MIN_LENGTH,Math.max(3,geometry.bounds.getYsize()*.8+1.8));
        for(int side:new int[]{-1,1}) {
            double angle=-side*Math.PI/2;
            var rotate=new GraspTransform(Vec3.ZERO,0,0,angle,1);
            var back=new GraspTransform(Vec3.ZERO,0,0,-angle,1);
            ArrayList<net.minecraft.world.phys.AABB> boxes=new ArrayList<>();for(var box:geometry.boxes())boxes.add(rotate.bounds(box));
            var turned=new GraspGeometry(boxes);
            ArrayList<GraspGeometry.Patch> candidates=new ArrayList<>(turned.supports());
            candidates.sort(Comparator.comparingDouble(p->square(p.point().x-turned.centre.x)+square(p.point().z-turned.centre.z)));
            double targetX=turned.centre.x;
            if(geometry.bounds.getYsize()>Math.max(geometry.bounds.getXsize(),geometry.bounds.getZsize())*2)
                targetX=rotate.point(geometry.centre.add(0,side*geometry.bounds.getYsize()*.27,0)).x;
            final double target=targetX;
            candidates.sort(Comparator.comparingDouble(p->square(p.point().x-target)+square(p.point().z-turned.centre.z)));
            GraspHand chosen=null;int tries=0;
            for(var patch:candidates) {
                if(++tries>12)break;
                Vec3 anchor=new Vec3(Math.max(patch.face().minX+.01,Math.min(patch.face().maxX-.01,targetX)),patch.point().y,
                        Math.max(patch.face().minZ+.01,Math.min(patch.face().maxZ-.01,turned.centre.z)));
                GraspHand hand=support(turned,anchor,new Vec3(0,0,side),length);
                if(hand!=null){chosen=hand.transformed(back,GraspHand.Role.CLAMP);break;}
            }
            if(chosen==null)return List.of();pair.add(chosen);
        }
        return List.copyOf(pair);
    }

    public static List<GraspHand> extraction(GraspGeometry g) {
        var plans=approaches(g);return plans.isEmpty()?List.of():plans.get(0);
    }
    private static List<List<GraspHand>> approaches(GraspGeometry g) {
        ArrayList<List<GraspHand>> approaches=new ArrayList<>();
        var pair=clamp(g);if(pair.size()==2)approaches.add(pair);
        ArrayList<net.minecraft.world.phys.AABB> boxes=new ArrayList<>(g.boxes());
        boxes.sort(Comparator.comparingDouble((net.minecraft.world.phys.AABB b)->-b.maxY));
        int attempts=0;
        for(var box:boxes) {
            if(++attempts>16)break;
            for(boolean x:new boolean[]{box.getXsize()<=box.getZsize(),box.getXsize()>box.getZsize()}) {
                Vec3 axis=x?new Vec3(1,0,0):new Vec3(0,0,1);
                Vec3 middle=new Vec3((box.minX+box.maxX)*.5,box.maxY-Math.min(.156,box.getYsize()*.25),(box.minZ+box.maxZ)*.5);
                HandShape.Pose pose=GraspPinch.pose(middle,axis,new Vec3(0,-1,0),x?box.getXsize():box.getZsize(),x?box.getZsize():box.getXsize(),box.getYsize(),MIN_LENGTH);
                if(pose==null)continue;
                GraspHand hand=GraspHand.pinch(pose,g);
                if(hand!=null)approaches.add(List.of(hand));
            }
        }
        return List.copyOf(approaches);
    }

    private static GraspHand support(GraspGeometry g,Vec3 anchor,Vec3 forward,double length) {
        double[] curls={0,0,0,0,0};
        Vec3 back=new Vec3(0,-1,0);
        Vec3 wrist=anchor.subtract(forward.scale(.22*length)).add(0,-.042*length+.004,0);
        HandShape.Pose pose=new HandShape.Pose(wrist,forward,back,1,length,curls,.04);
        Vec3 highest=PalmSupport.highest(HandShape.palm(pose));
        wrist=wrist.add(anchor.x-highest.x,0,anchor.z-highest.z);
        pose=new HandShape.Pose(wrist,forward,back,1,length,curls,.04);
        PalmSupport.Fit support=PalmSupport.fit(g,HandShape.palm(pose));
        if(support==null)return null;
        wrist=wrist.add(0,support.shift(),0);pose=new HandShape.Pose(wrist,forward,back,1,length,curls,.04);
        ArrayList<GraspHand.ContactPoint> contacts=new ArrayList<>(support.contacts());
        var palm=HandShape.palm(pose);
        double[][] points=new double[5][39],radii=new double[5][13];
        for(int finger=0;finger<5;finger++) {
            double best=0;
            for(double curl=0;curl<=(finger==4?1.0:.85);curl+=.025) {
                curls[finger]=curl;sample(pose,finger,points[finger],radii[finger]);
                if(GraspHand.fingerClearance(g,points[finger],radii[finger])<GAP)break;
                best=curl;
            }
            curls[finger]=best;sample(pose,finger,points[finger],radii[finger]);
            if(GraspHand.fingerClearance(g,points[finger],radii[finger])<-.001)return null;
            double d=Double.POSITIVE_INFINITY;int where=0;
            for(int k=0;k<13;k++){double gap=g.gap(points[finger][k*3],points[finger][k*3+1],points[finger][k*3+2],radii[finger][k]);if(gap<d){d=gap;where=k;}}
            if(d<.05) {
                Vec3 centre=new Vec3(points[finger][where*3],points[finger][where*3+1],points[finger][where*3+2]);
                var hit=g.nearest(centre,radii[finger][where]+.1);
                if(hit!=null)contacts.add(new GraspHand.ContactPoint(finger,centre.subtract(hit.normal().scale(radii[finger][where])),hit.point(),hit.normal(),d));
            }
        }
        GraspHand hand=new GraspHand(GraspHand.Role.SUPPORT,wrist,forward.scale(-1),palm,points,radii,contacts,length);
        return hand.clearance(g)>=-.001?hand:null;
    }

    private static void sample(HandShape.Pose pose,int finger,double[] xyz,double[] radius) {
        // The solver owns effective joint flexion; remove the idle pose's automatic finger cascade.
        double bias=finger==0?-.06:finger==2?.07:finger==3?.15:0;
        double flex=pose.curl()[finger];
        double[] controlled=pose.curl().clone();
        if(finger<4&&flex<1.25)controlled[finger]=(flex-bias)/(1-bias/1.25);
        HandShape.Pose exact=new HandShape.Pose(pose.wrist(),pose.forward(),pose.back(),pose.side(),pose.len(),controlled,pose.spread());
        HandShape.finger(exact,finger,xyz,radius);
        if(finger==4)for(int k=0;k<13;k++) {
            // The thumb's metacarpal emerges below the load-bearing palm before opposing the fingers.
            xyz[k*3]+=pose.back().x*pose.len()*.08;
            xyz[k*3+1]+=pose.back().y*pose.len()*.08;
            xyz[k*3+2]+=pose.back().z*pose.len()*.08;
        }
    }
    private static double palmClearance(GraspGeometry g,HandShape.Pose pose) {
        double[] p=HandShape.palmPoints(HandShape.palm(pose),false);double min=Double.POSITIVE_INFINITY;
        for(int i=0;i<p.length;i+=3)min=Math.min(min,g.gap(p[i],p[i+1],p[i+2],0));
        return min;
    }
    private static double square(double x){return x*x;}
}
