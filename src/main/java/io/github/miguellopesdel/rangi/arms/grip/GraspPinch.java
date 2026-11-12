package io.github.miguellopesdel.rangi.arms.grip;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
/** Shared anatomical pinch profiles used only when their actual pad contacts are validated. */
public final class GraspPinch {
    private GraspPinch() { }
    private record Fit(double index,double thumb,Vec3 between,Vec3 across) { }
    /** A rigid object's pinch: its pads face the narrow axis and the wrist stays above it. */
    public static HandShape.Pose pose(Vec3 middle,Vec3 axis,Vec3 toward,double width,double depth,double height,double len) {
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
    private static final Map<ObjectKey,java.util.Optional<ObjectFit>> OBJECT_FITS=new java.util.concurrent.ConcurrentHashMap<>();

    private static ObjectFit objectFit(double width,double depth,double height) {
        ObjectKey key=new ObjectKey(Math.round(width*10000),Math.round(depth*10000),Math.round(height*10000));
        java.util.Optional<ObjectFit> cached=OBJECT_FITS.get(key);if(cached!=null)return cached.orElse(null);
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
        if(OBJECT_FITS.size()>=128)OBJECT_FITS.clear();OBJECT_FITS.put(key,java.util.Optional.ofNullable(best));return best;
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

}
