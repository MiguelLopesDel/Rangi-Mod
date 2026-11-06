package io.github.miguellopesdel.rangi.germination;

import net.minecraft.core.BlockPos;
import java.util.*;

/** Shared deterministic geometry for growth, restoration, fruit attachment and visual checks. */
final class AncestralTreeForm {
    static final int BOUGHS=12;
    private static final ThreadLocal<Map<ColossalTrees.Tree,AncestralTreeForm>> CACHE=ThreadLocal.withInitial(WeakHashMap::new);
    private static final double[] RISE={.64,.76,.69,.60,.78,.66,.73,.62,.75,.68,.79,.71};
    private static final double[] LENGTH={1.10,1.14,1.06,1.12,1.08,1.16,1.09,1.13,1.05,1.15,1.11,1.07};
    final int radius,height,ground,entryRise,revision,profile;
    final List<AncestralHabitat.Room> rooms=new ArrayList<>();
    private final List<Limb>[] scars;
    final boolean closed;
    final double fruitScale;
    private final long seed;
    private final List<Limb>[] wood;
    private final List<Cloud>[] foliage;
    private final List<Limb>[] stems;
    final List<Anchor> anchors=new ArrayList<>();
    record Point(double x,double y,double z){Point mix(Point to,double t){return new Point(x+(to.x-x)*t,y+(to.y-y)*t,z+(to.z-z)*t);}}
    record Anchor(int index,BlockPos support,BlockPos center){}
    private static final class Limb {
        final Point a,b;final double ra,rb,length;
        final double minX,maxX,minY,maxY,minZ,maxZ;
        Limb(Point a,Point b,double ra,double rb){this.a=a;this.b=b;this.ra=ra;this.rb=rb;
            double r=Math.max(ra,rb);minX=Math.min(a.x,b.x)-r;maxX=Math.max(a.x,b.x)+r;minY=Math.min(a.y,b.y)-r;maxY=Math.max(a.y,b.y)+r;minZ=Math.min(a.z,b.z)-r;maxZ=Math.max(a.z,b.z)+r;
            length=(b.x-a.x)*(b.x-a.x)+(b.y-a.y)*(b.y-a.y)+(b.z-a.z)*(b.z-a.z);
        }
        boolean contains(int x,int y,int z){
            if(x<minX||x>maxX||y<minY||y>maxY||z<minZ||z>maxZ)return false;
            double t=length==0?0:Math.max(0,Math.min(1,((x-a.x)*(b.x-a.x)+(y-a.y)*(b.y-a.y)+(z-a.z)*(b.z-a.z))/length));
            double dx=x-a.x-(b.x-a.x)*t,dy=y-a.y-(b.y-a.y)*t,dz=z-a.z-(b.z-a.z)*t,r=ra+(rb-ra)*t;
            return dx*dx+dy*dy+dz*dz<=r*r;
        }
    }
    private record Cloud(Point center,double rx,double ry,double rz){
        boolean contains(int x,int y,int z){double dx=(x-center.x)/rx,dy=(y-center.y)/ry,dz=(z-center.z)/rz;return dx*dx+dy*dy+dz*dz<=1;}
    }
    static AncestralTreeForm of(ColossalTrees.Tree tree){
        var cache=CACHE.get();AncestralTreeForm form=cache.get(tree);
        if(form==null||form.revision!=tree.mind.getInt("revision")||form.radius!=tree.radius||form.entryRise!=Math.max(0,tree.entryRise)||form.height!=tree.height||form.ground!=Math.max(0,tree.base.getY()-tree.floor())||form.seed!=tree.id.getLeastSignificantBits()){
            form=new AncestralTreeForm(tree);cache.put(tree,form);
        }return form;
    }
    @SuppressWarnings("unchecked") private AncestralTreeForm(ColossalTrees.Tree tree){
        radius=tree.radius;height=tree.height;revision=tree.mind.getInt("revision");profile=tree.mind.getInt("profile");closed=AncestralConsciousness.state(tree)>=2;entryRise=Math.max(0,tree.entryRise);ground=Math.max(0,tree.base.getY()-tree.floor());seed=tree.id.getLeastSignificantBits();
        fruitScale=Math.max(.75,Math.min(2,radius/40.0));
        scars=new List[height];wood=new List[height];foliage=new List[height];stems=new List[height];
        double above=Math.max(1,height-ground),r=radius,phase=((seed>>>8)&1023)/1023.0*.16;
        List<Point> supports=new ArrayList<>();List<Double> supportWidths=new ArrayList<>();
        for(int i=0;i<BOUGHS;i++){
            double angle=i*Math.PI*2/BOUGHS+phase+((i*7%5)-2)*.025,tip=RISE[i],reach=r*LENGTH[i]*2.0*(profile==3?1.02:profile==2?(i%2==0?1.02:.86):1);
            if(profile==1)angle+=Math.sin(angle-tree.mind.getInt("heading")*Math.PI/2)*-.12;
            Point a=polar(angle-.12,r*.48,ground+above*(.28+(i%3)*.025));
            Point b=polar(angle-.09,r*1.22,ground+above*(tip-.14));
            Point c=polar(angle+.025,reach*.91,ground+above*(tip-.025));
            Point d=polar(angle,reach,ground+above*tip);
            limb(wood,a,b,r*.24,r*.18);limb(wood,b,c,r*.18,r*.115);limb(wood,c,d,r*.115,r*.06);
            // Forks are curved wooden limbs, with each end buried in a separate leafy cloud.
            Point fork=polar(angle+.19,reach*.93,ground+above*(tip+.025));
            limb(wood,b,c.mix(fork,.6),r*.10,r*.065);limb(wood,c.mix(fork,.6),fork,r*.065,r*.035);
            cloud(new Cloud(polar(angle,reach,ground+above*(tip+.065)),r*(.58+(i%3)*.025),above*(.085+(i%3)*.010),r*(.53+(i%2)*.025)));
            cloud(new Cloud(polar(angle+.13,reach*.87,ground+above*(tip+.025)),r*.43,above*.080,r*.42));
            if(profile==3){Point extra=polar(angle-.22,reach*.88,ground+above*(tip+.015));limb(wood,c.mix(b,.4),extra,r*.11,r*.04);cloud(new Cloud(extra,r*.35,above*.07,r*.34));}
            supports.add(b.mix(c,.82));supportWidths.add(r*.14);
        }
        for(int i=0;i<5;i++){
            double angle=i*Math.PI*2/5+.28;
            cloud(new Cloud(polar(angle,r*.75,ground+above*(.84+(i%2)*.025)),r*.75,above*.12,r*.70));
        }
        cloud(new Cloud(new Point(r*.04,ground+above*.865,-r*.08),r*.90,above*.135,r*.85));
        for(int i=0;i<9;i++){
            double angle=i*Math.PI*2/9+.18;
            int[] terrain=tree.mind.getIntArray("rootHeights");double rootY=profile==2&&terrain.length==16?terrain[(int)Math.round(i*16.0/9)%16]:-.5;
            double reach=profile==1?1.53+.22*Math.cos(angle-tree.mind.getInt("heading")*Math.PI/2):1.53;
            Point a=polar(angle,r*.79,ground+r*.27),b=polar(angle+.07,r*1.18,ground+r*.10+rootY*.4),c=polar(angle+.10,r*reach,ground+rootY);
            limb(wood,a,b,r*.16,r*.09);limb(wood,b,c,r*.09,r*.025);
        }
        for(int room=0;room<Math.min(AncestralHabitat.CAPACITY,tree.mind.getInt("rooms"));room++){
            Point support=supports.get(room*5%BOUGHS);
            rooms.add(new AncestralHabitat.Room((int)Math.round(support.x),(int)Math.round(support.y-ground)+3,(int)Math.round(support.z)));
        }
        var memory=tree.mind.getCompound("scars");
        for(String key:memory.getAllKeys()){
            var scar=memory.getCompound(key);BlockPos at=BlockPos.of(scar.getLong("pos")).subtract(tree.origin());
            double bump=1+Math.min(4,scar.getInt("hits"));
            Point a=new Point(at.getX(),at.getY(),at.getZ()),b=new Point(at.getX()+Math.sin(at.getY())*bump,at.getY()+bump,at.getZ()+Math.cos(at.getY())*bump);
            limb(scars,a,b,bump,bump*.5);
        }
        // A real empty pocket below each bough is chosen before adding its hanging petiole.
        for(int i=0;i<supports.size();i++){
            Point support=supports.get(i);double radial=Math.max(1,Math.hypot(support.x,support.z));
            int x=(int)Math.round(support.x+support.x/radial*8*fruitScale),z=(int)Math.round(support.z+support.z/radial*8*fruitScale);
            int first=(int)Math.floor(support.y-supportWidths.get(i)-4*fruitScale);
            for(int drop=0;drop<=20*fruitScale;drop++){
                BlockPos center=new BlockPos(x,first-drop,z);
                if(!clearBunch(center))continue;
                BlockPos attach=new BlockPos((int)Math.round(support.x),(int)Math.round(support.y),(int)Math.round(support.z));
                anchors.add(new Anchor(i,attach,center));
                limb(stems,support,new Point(x,center.getY()+fruitScale,z),Math.max(.6,fruitScale*.6),Math.max(.5,fruitScale*.5));
                break;
            }
        }
    }
    private static Point polar(double angle,double distance,double y){return new Point(Math.cos(angle)*distance,y,Math.sin(angle)*distance);}
    private void limb(List<Limb>[] bins,Point a,Point b,double ra,double rb){
        Limb limb=new Limb(a,b,ra,rb);
        for(int y=Math.max(0,(int)Math.floor(limb.minY));y<=Math.min(height-1,(int)Math.ceil(limb.maxY));y++){
            if(bins[y]==null)bins[y]=new ArrayList<>();bins[y].add(limb);
        }
    }
    private void cloud(Cloud cloud){
        for(int y=Math.max(0,(int)Math.floor(cloud.center.y-cloud.ry));y<=Math.min(height-1,(int)Math.ceil(cloud.center.y+cloud.ry));y++){
            if(foliage[y]==null)foliage[y]=new ArrayList<>();foliage[y].add(cloud);
        }
    }
    private static double smooth(double low,double high,double value){double t=Math.max(0,Math.min(1,(value-low)/(high-low)));return t*t*(3-2*t);}
    int sample(int x,int y,int z){
        int base=sampleBody(x,y,z);
        if(base==ColossalTrees.NONE&&y>=0&&y<height&&stems[y]!=null)for(Limb stem:stems[y])if(stem.contains(x,y,z))return ColossalTrees.WOOD;
        return base;
    }
    private int sampleBody(int x,int y,int z){
        if(y<0||y>=height)return ColossalTrees.NONE;
        double d=Math.sqrt(x*x+z*z),angle=Math.atan2(z,x),above=Math.max(1,height-ground),rise=(y-ground)/above,r=radius;
        if(d<=4.5&&y>=1&&y<=5)return ColossalTrees.HOLLOW;
        if(d<=3.5&&y>5&&y<=ground+4){double turn=Math.atan2(Math.sin(angle-y*.6),Math.cos(angle-y*.6));return d>=1.2&&Math.abs(turn)<.5?ColossalTrees.WOOD:ColossalTrees.HOLLOW;}
        int habitat=AncestralHabitat.sample(x,y-ground,z,rooms,closed);
        if(habitat!=-1)return habitat;
        int interior=AncestralInterior.sample(x,y-ground,z,radius,height-ground,entryRise);
        if(interior!=-1)return interior;
        double trunk=y<ground?r*1.05:r*(1-.10*Math.max(0,rise))*(1-.82*smooth(.34,.71,rise))+r*.18*Math.pow(Math.max(0,1-Math.max(0,rise)/.13),2);
        double shift=smooth(0,.4,rise),cx=r*.035*Math.sin(rise*3.6+.4)*shift,cz=r*.04*Math.sin(rise*4.2-.7)*shift;
        double localD=Math.hypot(x-cx,z-cz),ridge=r*.04*Math.pow(Math.abs(Math.sin(angle*13+.5*Math.max(0,rise))),6);
        if(rise<.72&&localD<=trunk+ridge)return ColossalTrees.WOOD;
        if(wood[y]!=null)for(Limb limb:wood[y])if(limb.contains(x,y,z))return ColossalTrees.WOOD;
        if(scars[y]!=null)for(Limb scar:scars[y])if(scar.contains(x,y,z))return ColossalTrees.WOOD;
        if(foliage[y]!=null)for(Cloud cloud:foliage[y])if(cloud.contains(x,y,z))return ColossalTrees.LEAVES;
        return ColossalTrees.NONE;
    }
    private boolean clearBunch(BlockPos center){
        int horizontal=(int)Math.ceil(5*fruitScale),bottom=(int)Math.floor(-8*fruitScale),top=(int)Math.ceil(3*fruitScale);
        for(int y=bottom;y<=top;y++)for(int x=-horizontal;x<=horizontal;x++)for(int z=-horizontal;z<=horizontal;z++)
            if(fruitVoxel(x,y,z,fruitScale)&&sampleBody(center.getX()+x,center.getY()+y,center.getZ()+z)!=ColossalTrees.NONE)return false;
        return true;
    }
    static boolean fruitVoxel(int x,int y,int z,double scale){
        double px=x/scale,py=y/scale,pz=z/scale;
        return sphere(px+2,py,pz,2.25)||sphere(px-2,py+.7,pz-1.2,2.25)||sphere(px,py+3.4,pz+1,2.0)||sphere(px-1,py+6,pz-.4,1.65);
    }
    private static boolean sphere(double x,double y,double z,double r){return x*x+y*y+z*z<=r*r;}
}
