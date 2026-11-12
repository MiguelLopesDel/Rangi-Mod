package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A creature small beside the hand that takes it, held as a giant holds something small: between
 * the tips of the thumb and the index finger, the other fingers folded out of the way, the hand as
 * big as it always is (it does not shrink to what it holds). The creature hangs from the pinch,
 * squeezed across its middle, its legs kicking.
 *
 * <p>How far the index finger and the thumb bend is found so that their tips are just as far apart
 * as the creature is thick; worked out once for a hand of unit length, since the shape of a hand
 * does not change with its size or the way it points.
 */
final class PinchGrip {
    /** The biggest creature pinched, as a share of the hand's length; anything bigger is taken in the fist. */
    static final double MOST = 0.3;
    /** Where it is held, as a share of its height from the feet. */
    static final double WAIST = 0.5;

    private record Fit(double index, double thumb, Vec3 between, Vec3 across) { }

    private static final Map<Long, Fit> FITS = new HashMap<>();
    private static final Map<Entity, Long> KICKED = new WeakHashMap<>();

    final HandShape.Pose pose;
    /** The middle of the pinch, where the creature's middle is; and the way from the thumb to the index finger. */
    final Vec3 centre, across;
    final Vec3 feet;
    /** Whether the hand was laid on the creature where it is (so it is drawn where it is, only turned). */
    final boolean onIt;

    private PinchGrip(HandShape.Pose pose, Vec3 centre, Vec3 across, double tall, boolean onIt) {
        this.pose = pose;
        this.centre = centre;
        this.across = across;
        this.feet = centre.subtract(0, tall * WAIST, 0);
        this.onIt = onIt;
    }

    /** Whether a creature this big is pinched by a hand this long. */
    static boolean pinches(Entity creature, double len) {
        return Math.max(creature.getBbWidth(), creature.getBbHeight()) <= len * MOST;
    }

    /**
     * The pinch on a creature at an arm's hand: the hand laid so that the pinch closes on the creature
     * where it is (it is held there; the hand is only what is seen holding it).
     */
    static PinchGrip of(Vec3 root, Vec3 tip, Entity creature, int side, double len, int index, float partial) {
        Vec3 middle = creature.getPosition(partial).add(0, creature.getBbHeight() * WAIST, 0);
        return of(root, tip, creature.getBbWidth(), creature.getBbHeight(), side, len, index, middle);
    }

    /** The same, for a creature so wide and so tall, its middle there (or, if not given, wherever the pinch is). */
    static PinchGrip of(Vec3 root, Vec3 tip, double width, double tall, int side, double len, int index, Vec3 middle) {
        Vec3 dir = GripShape.direction(root, tip);
        Vec3 back = GripShape.back(dir, index);
        // squeezed across its body: a little less than its box, which is mostly wider than it is
        double thick = width * 0.7;
        Fit fit = fit(thick / len, side);
        double[] curls = {fit.index, fit.index + 0.2, 1.0, 1.15, fit.thumb};
        HandShape.Pose pose = new HandShape.Pose(tip, dir, back, side, len, curls, 0.05);
        // the fit was found for a hand along +z, its back up: turned to this one
        Vec3 x = dir.cross(back).normalize().scale(-1); // +x of the unit hand, toward its thumb for side 1
        Vec3 centre = tip.add(x.scale(fit.between.x * len)).add(back.scale(fit.between.y * len)).add(dir.scale(fit.between.z * len));
        Vec3 across = x.scale(fit.across.x).add(back.scale(fit.across.y)).add(dir.scale(fit.across.z));
        if (middle == null) return new PinchGrip(pose, centre, across, tall, false);
        return new PinchGrip(pose.moved(middle.subtract(centre)), middle, across, tall, true);
    }

    /** A rigid object's pinch: its pads face the narrow axis and the wrist stays above it. */
    static HandShape.Pose object(Vec3 middle,Vec3 axis,Vec3 toward,double width,double depth,double height,double len) {
        ObjectFit object=objectFit(width/len,depth/len,height/len);
        if(object==null)return null;
        Fit fit=object.fit;
        Vec3 e1=fit.across.normalize();
        Vec3 e2=object.down;
        Vec3 e3=e1.cross(e2).normalize(),third=axis.cross(toward).normalize();
        Vec3 forward=orient(new Vec3(0,0,1),e1,e2,e3,axis,toward,third);
        Vec3 back=orient(new Vec3(0,1,0),e1,e2,e3,axis,toward,third);
        Vec3 wrist=middle.subtract(orient(fit.between,e1,e2,e3,axis,toward,third).scale(len));
        return new HandShape.Pose(wrist,forward,back,1,len,
                new double[]{fit.index,1.8,1.8,1.8,fit.thumb},.05);
    }

    private record ObjectKey(long width,long depth,long height) { }
    private record ObjectFit(Fit fit,Vec3 down) { }
    private static final Map<ObjectKey,ObjectFit> OBJECT_FITS=new HashMap<>();

    private static ObjectFit objectFit(double width,double depth,double height) {
        ObjectKey key=new ObjectKey(Math.round(width*10000),Math.round(depth*10000),Math.round(height*10000));
        ObjectFit cached=OBJECT_FITS.get(key);if(cached!=null||OBJECT_FITS.containsKey(key))return cached;
        double[] pi=new double[39],pt=new double[39],ri=new double[13],rt=new double[13];
        ObjectFit best=null;double score=Double.POSITIVE_INFINITY;
        for(double ci=.05;ci<=1.5;ci+=.025)for(double ct=0;ct<=2;ct+=.025) {
            HandShape.Pose pose=new HandShape.Pose(Vec3.ZERO,new Vec3(0,0,1),new Vec3(0,1,0),1,1,new double[]{ci,1.8,1.8,1.8,ct},.05);
            HandShape.finger(pose,0,pi,ri);HandShape.finger(pose,4,pt,rt);
            Vec3 a=new Vec3(pi[36],pi[37],pi[38]),b=new Vec3(pt[36],pt[37],pt[38]);
            double apart=a.distanceTo(b)-ri[12]-rt[12];
            double error=Math.abs(apart-width);
            if(error>.025)continue;
            Vec3 mid=a.add(b).scale(.5),axis=a.subtract(b).normalize();
            Vec3 base=mid.subtract(axis.scale(mid.dot(axis))).normalize(),side=axis.cross(base).normalize();
            for(int angle:new int[]{0,30,-30,60,-60,85,-85}) {
                double radians=Math.toRadians(angle);
                Vec3 down=base.scale(Math.cos(radians)).add(side.scale(Math.sin(radians)));
                Vec3 across=axis.cross(down).normalize();
                for(double shift:new double[]{0,.04,.08,-.04}) {
                    Vec3 centre=mid.add(down.scale(shift));
                    double contacts=objectClear(pose,centre,axis,down,across,width,depth,height);
                    double candidate=contacts+error*.05+Math.abs(angle)*.000001;
                    if(contacts>=0&&candidate<score){score=candidate;best=new ObjectFit(new Fit(ci,ct,centre,axis),down);}
                }
            }
        }
        if(OBJECT_FITS.size()>=128)OBJECT_FITS.clear();OBJECT_FITS.put(key,best);return best;
    }

    private static double objectClear(HandShape.Pose pose,Vec3 middle,Vec3 axis,Vec3 down,Vec3 across,
                                       double width,double depth,double height) {
        double[] xyz=new double[39],r=new double[13];
        double contacts=0;
        for(int finger=0;finger<5;finger++) {
            double nearest=Double.POSITIVE_INFINITY;
            HandShape.finger(pose,finger,xyz,r);
            for(int k=0;k<12;k++)for(int j=0;j<=3;j++) {
                double t=j/3.0;
                double x=xyz[k*3]+(xyz[k*3+3]-xyz[k*3])*t-middle.x;
                double y=xyz[k*3+1]+(xyz[k*3+4]-xyz[k*3+1])*t-middle.y;
                double z=xyz[k*3+2]+(xyz[k*3+5]-xyz[k*3+2])*t-middle.z;
                double radius=r[k]+(r[k+1]-r[k])*t;
                double gap=objectGap(x,y,z,axis,down,across,width,depth,height)-radius;
                if(gap<-.00001)return -1;
                nearest=Math.min(nearest,gap);
            }
            if(finger==0||finger==4){if(nearest>.012)return -1;contacts+=nearest;}
        }
        double[] palm=HandShape.palmPoints(HandShape.palm(pose),false);
        for(int i=0;i<palm.length;i+=3)if(objectGap(palm[i]-middle.x,palm[i+1]-middle.y,palm[i+2]-middle.z,
                axis,down,across,width,depth,height)<0)return -1;
        return contacts;
    }

    private static double objectGap(double x,double y,double z,Vec3 axis,Vec3 down,Vec3 across,
                                    double width,double depth,double height) {
        double u=x*axis.x+y*axis.y+z*axis.z,v=-(x*down.x+y*down.y+z*down.z),w=x*across.x+y*across.y+z*across.z;
        double dx=Math.abs(u)-width*.5,dy=Math.max(.02-height-v,v-.02),dz=Math.abs(w)-depth*.5;
        if(dx<=0&&dy<=0&&dz<=0)return Math.max(dx,Math.max(dy,dz));
        dx=Math.max(0,dx);dy=Math.max(0,dy);dz=Math.max(0,dz);return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }

    private static Vec3 orient(Vec3 p,Vec3 e1,Vec3 e2,Vec3 e3,Vec3 x,Vec3 y,Vec3 z) {
        return x.scale(p.dot(e1)).add(y.scale(p.dot(e2))).add(z.scale(p.dot(e3)));
    }

    /**
     * How far to bend the index finger and the thumb of a hand of unit length for their tips to be so
     * far apart (as near as they come), the pinch as far out before the palm as it goes; and where
     * the middle of the pinch is and the way across it, in that hand's frame.
     */
    private static Fit fit(double gap,int side) {return fit(gap,side,false);}

    private static Fit fit(double gap, int side,boolean solid) {
        long key = Math.round(gap * 1000) * 4 + (side > 0 ? 1 : 0)+(solid?2:0);
        Fit known = FITS.get(key);
        if (known != null) return known;
        double[] pi = new double[HandShape.FINGER_POINTS * 3], ri = new double[HandShape.FINGER_POINTS];
        double[] pt = new double[HandShape.FINGER_POINTS * 3], rt = new double[HandShape.FINGER_POINTS];
        int end = (HandShape.FINGER_POINTS - 1) * 3;
        Fit best = null;
        double bestScore = Double.MAX_VALUE;
        for (double ci = 0.2; ci <= 1.5; ci += 0.025)
            for (double ct = 0; ct <= 2.0; ct += 0.025) {
                HandShape.Pose p = new HandShape.Pose(Vec3.ZERO, new Vec3(0, 0, 1), new Vec3(0, 1, 0), side, 1,
                        new double[]{ci, ci + 0.2, 1.0, 1.15, ct}, 0.05);
                HandShape.finger(p, 0, pi, ri);
                HandShape.finger(p, 4, pt, rt);
                // the pads of the tips, not their middles, close on it
                double surface = solid?ri[HandShape.FINGER_POINTS-1]+rt[HandShape.FINGER_POINTS-1]
                        :ri[HandShape.FINGER_POINTS - 2] * 0.8 + rt[HandShape.FINGER_POINTS - 2] * 0.8;
                Vec3 a = new Vec3(pi[end], pi[end + 1], pi[end + 2]), b = new Vec3(pt[end], pt[end + 1], pt[end + 2]);
                double apart = a.distanceTo(b) - surface;
                Vec3 mid = a.add(b).scale(0.5);
                // as near the gap as can be; then out before the palm, below it, and not bent more than it needs
                double score = Math.abs(apart - gap) * (solid?100:10) - mid.z * 0.4 + mid.y * 0.2 + Math.abs(ci - 0.8) * 0.02;
                if (score < bestScore) {
                    bestScore = score;
                    Vec3 way = a.subtract(b);
                    best = new Fit(ci, ct, mid, way.lengthSqr() < 1e-9 ? new Vec3(1, 0, 0) : way.normalize());
                }
            }
        if(FITS.size()>=256)FITS.clear();
        FITS.put(key, best);
        return best;
    }

    /** The arm up to the wrist, and the hand pinching. */
    void draw(ClientArms.Frame frame, Vec3 root, Vec3 rise, double clock, double phase, double grown, double scale, Vec3 cam,
              io.github.miguellopesdel.rangi.arms.Contact.Solid keepClear) {
        Vec3 tip = pose.wrist();
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 c = tip.subtract(pose.forward().scale(Math.min(reach * 0.3, 6)));
        if (keepClear != null) {
            Vec3[] clear = io.github.miguellopesdel.rangi.arms.Contact.clearArm(keepClear, root, rise, c, tip, 0.45, 0.85);
            root = clear[0];
            rise = clear[1];
            c = clear[2];
        }
        ClientArms.arm(frame, root, rise, c, tip, scale, clock, phase, grown, cam);
        // the hand itself kept out of the world (a finger that would go into it bends away)
        ClientArms.hand(frame, keepClear == null ? pose : io.github.miguellopesdel.rangi.arms.Contact.keepOut(keepClear, pose, centre), grown, root, cam);
    }

    /** Draws the creature hanging from the pinch, turned square to it, its legs kicking. */
    void pose(Entity entity, float partial, PoseStack stack) {
        double x = net.minecraft.util.Mth.lerp(partial, entity.xOld, entity.getX());
        double y = net.minecraft.util.Mth.lerp(partial, entity.yOld, entity.getY());
        double z = net.minecraft.util.Mth.lerp(partial, entity.zOld, entity.getZ());
        if (!onIt) stack.translate(feet.x - x, feet.y - y, feet.z - z);
        if (entity instanceof LivingEntity living) {
            // squeezed from side to side: it faces square to the pinch
            Vec3 flat = new Vec3(across.x, 0, across.z);
            Vec3 face = flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0).cross(flat).normalize();
            float own = net.minecraft.util.Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot);
            float facing = (float) Math.toDegrees(Math.atan2(-face.x, face.z));
            stack.mulPose(Axis.YP.rotationDegrees(own - facing));
            Long last = KICKED.get(entity);
            if (last == null || last != entity.tickCount) {
                KICKED.put(entity, (long) entity.tickCount);
                living.walkAnimation.update(1.0F, 0.4F);
            }
        }
    }
}
