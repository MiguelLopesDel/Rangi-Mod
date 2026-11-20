package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;

/** Immutable curve coefficients and local collision templates, shared by every arm. */
public final class ArmGeometry {
    private static final double[][] HIGH=curve(40,0),MEDIUM=curve(24,0),LOW=curve(16,0),COLLISION=curve(13,.12);
    private static final double[][][][] FINGERS=fingers();
    private static final double[][][][] HANDS=hands();
    private static final Vec3[] ORIGINS=origins(Legion.COUNT);
    /** Origins for legions of another size, made once per size. */
    private static final java.util.Map<Integer,Vec3[]> SIZED=new java.util.concurrent.ConcurrentHashMap<>();
    private ArmGeometry() { }
    public static double[][] samples(int lod) { return lod==0?HIGH:lod==1?MEDIUM:LOW; }
    public static double[][] collision() { return COLLISION; }
    public static double[][] fingers(Legion.Grip grip,int side) {
        int pose=grip==Legion.Grip.REACH?1:grip==Legion.Grip.FIST||grip==Legion.Grip.HOLD?2:0;
        return FINGERS[pose][side>0?1:0];
    }
    public static Vec3 origin(int index) { return ORIGINS[index]; }
    /** Where arm {@code index} of a legion of {@code count} arms comes out of (the same spread, denser or sparser). */
    public static Vec3 origin(int index,int count) {
        return (count==Legion.COUNT?ORIGINS:SIZED.computeIfAbsent(count,ArmGeometry::origins))[index];
    }
    public static double[][] hand(Legion.Grip grip,int side) {
        int pose=grip==Legion.Grip.REACH?1:grip==Legion.Grip.FIST||grip==Legion.Grip.HOLD?2:0;
        return HANDS[pose][side>0?1:0];
    }
    private static double[][][][] hands() {
        double[][][][] result=new double[3][2][18][7];
        for(int pose=0;pose<3;pose++)for(int side=0;side<2;side++) {
            var hand=HandShape.pose(Vec3.ZERO,new Vec3(0,0,1),new Vec3(0,1,0),side==0?-1:1,1,
                pose==0?.3:pose==1?.1:1.25,pose==0?.12:pose==1?.2:0);
            var palm=HandShape.palm(hand);
            int n=0;
            for(int o=-1;o<=1;o++) {
                Vec3 mid=palm.centre().add(palm.across().scale(o*.62));
                Vec3 a=mid.subtract(palm.along().scale(.9)),b=mid.add(palm.along().scale(.9));
                result[pose][side][n++]=new double[]{a.x,a.y,a.z,b.x,b.y,b.z,Math.max(palm.thick().length(),palm.across().length()*.38)};
            }
            for(double[] f:FINGERS[pose][side])for(int j=0;j<3;j++) {
                int a=j*4,b=a+4;
                result[pose][side][n++]=new double[]{f[a],f[a+1],f[a+2],f[b],f[b+1],f[b+2],Math.max(f[a+3],f[b+3])};
            }
        }
        return result;
    }
    /** Whether an arm comes out of the air over its owner's head (one in five), rather than out of their back. */
    public static boolean overhead(int index) { return index%5==2; }
    private static Vec3[] origins(int count) {
        Vec3[] points=new Vec3[count];
        for(int i=0;i<points.length;i++) {
            double r=Math.sqrt((i+.5)/points.length),a=i*2.399963229728653;
            // (one in five out of the air over and behind the head, the rest out of the back)
            points[i]=overhead(i)?new Vec3(Math.cos(a)*r*1.4,2.9+Math.sin(a)*r*.6,-.6-r*.4)
                    :new Vec3(Math.cos(a)*r*.38,1.1+Math.sin(a)*r*.5,-.38-r*.06);
        }
        return points;
    }
    private static double[][] curve(int segments,double from) {
        double[][] data=new double[segments+1][12];
        for(int i=0;i<=segments;i++) {
            double s=from+(1-from)*i/segments,u=1-s;
            double t=Math.max(0,Math.min(1,s/.1));
            data[i]=new double[]{u*u*u,3*u*u*s,3*u*s*s,s*s*s,Math.sin(Math.PI*s),Math.sin(s*7),Math.cos(s*7),
                Math.sin(s*5),Math.cos(s*5),.016+.014*Math.sin(Math.PI*Math.min(1,s*1.1))+.006*s,Math.pow(s,1.4)*.9,t*t*(3-2*t)};
        }
        return data;
    }
    private static double[][][][] fingers() {
        double[][][][] cache=new double[3][2][5][16];
        for(int pose=0;pose<3;pose++)for(int side=0;side<2;side++) {
            var hand=HandShape.pose(Vec3.ZERO,new Vec3(0,0,1),new Vec3(0,1,0),side==0?-1:1,1,
                pose==0?.3:pose==1?.1:1.25,pose==0?.12:pose==1?.2:0);
            double[] xyz=new double[39],radius=new double[13];
            for(int f=0;f<5;f++) {
                HandShape.finger(hand,f,xyz,radius);
                for(int j=0;j<4;j++){int p=j*4;cache[pose][side][f][j*4]=xyz[p*3];cache[pose][side][f][j*4+1]=xyz[p*3+1];cache[pose][side][f][j*4+2]=xyz[p*3+2];cache[pose][side][f][j*4+3]=radius[p];}
            }
        }
        return cache;
    }
}
