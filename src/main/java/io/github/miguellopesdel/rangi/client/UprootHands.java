package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;

/** Grips in the piece's local frame; turning a piece never changes where its fingers hold it. */
final class UprootHands {
    private static final double LENGTH=7.8;
    private UprootHands() { }

    static void append(ClientArms.Frame frame,ClientUproot.Piece piece,ClientUproot.Pose at,
                       double grown,double clock,Vec3 camera,Contact.Solid world,long now) {
        double x0=piece.minX-.5,x1=piece.maxX+.5,z0=piece.minZ-.5,z1=piece.maxZ+.5;
        double width=x1-x0,depth=z1-z0,top=piece.maxY+1;
        boolean narrowX=width<=depth;
        Vec3 normal=narrowX?new Vec3(1,0,0):new Vec3(0,0,1);
        Vec3 along=narrowX?new Vec3(0,0,1):new Vec3(1,0,0);
        double thickness=Math.min(width,depth),length=Math.max(width,depth);
        Vec3 centre=new Vec3((x0+x1)*.5,0,(z0+z1)*.5);
        boolean waiting=piece.tornAt<0;
        double t=waiting?0:Math.min(1,Math.max(0,(now-piece.tornAt)/300.0));
        t=t*t*(3-2*t);
        if(thickness<=LENGTH*PinchGrip.MOST) {
            int count=Math.max(1,(int)Math.ceil(length/(LENGTH*.65)));
            boolean fitted=true;
            for(int i=0;i<count;i++) {
                double offset=((i+.5)/count-.5)*length;
                Vec3 middle=centre.add(along.scale(offset)).add(0,waiting?top+.45:top-.156,0);
                // Approach above the piece with the pinch open; lower and close only after extraction.
                middle=middle.add(0,(top+.45-middle.y)*(1-t),0);
                HandShape.Pose local=PinchGrip.object(middle,normal,new Vec3(0,-1,0),thickness,length,top,LENGTH);
                if(local==null){fitted=false;break;}
                if(t<1){double[] curls=local.curl().clone();for(int f=0;f<5;f++)curls[f]*=.4+.6*Math.min(1,t*2);local=new HandShape.Pose(local.wrist(),local.forward(),local.back(),local.side(),local.len(),curls,local.spread());}
                draw(frame,transform(local,at),at.turn(along),grown,clock,i,camera,world);
            }
            if(fitted)return;
        }
        {
            double len=Math.max(3,Math.min(LENGTH,Math.max(top*1.6,thickness*.9)));
            int pairs=Math.max(1,(int)Math.ceil(length/(len*.5)));
            for(int i=0;i<pairs;i++)for(int side:new int[]{-1,1}) {
                Vec3 out=normal.scale(side);
                double offset=((i+.5)/pairs-.5)*length;
                HandShape.Pose unit=HandShape.pose(Vec3.ZERO,new Vec3(0,1,0),out,side,len,1,0.04);
                double outward=len*.042+.025;
                double y=top-bottomAtSide(unit,out,outward);
                Vec3 wrist=centre.add(out.scale(thickness*.5+outward)).add(along.scale(offset)).add(0,y+(waiting?.3:0),0);
                HandShape.Pose local=new HandShape.Pose(wrist,unit.forward(),unit.back(),side,len,unit.curl(),unit.spread());
                draw(frame,transform(local,at),at.turn(out),grown,clock,i*2+(side>0?1:0),camera,world);
            }
        }
    }

    /** Lowest finger surface that crosses the side plane must meet the upper edge, never its wall. */
    private static double bottomAtSide(HandShape.Pose hand,Vec3 normal,double outward) {
        double lowest=Double.POSITIVE_INFINITY;
        double[] xyz=new double[39],radius=new double[13];
        for(int finger=0;finger<5;finger++) {
            HandShape.finger(hand,finger,xyz,radius);
            for(int k=0;k<12;k++) {
                int a=k*3,b=a+3;
                double n0=xyz[a]*normal.x+xyz[a+2]*normal.z+outward;
                double n1=xyz[b]*normal.x+xyz[b+2]*normal.z+outward;
                double r=Math.max(radius[k],radius[k+1]),y0=xyz[a+1],y1=xyz[b+1];
                if(n0>=r&&n1>=r)continue;
                if(n0>r)y0+=(y1-y0)*(n0-r)/(n0-n1);
                else if(n1>r)y1=y0+(y1-y0)*(r-n0)/(n1-n0);
                lowest=Math.min(lowest,Math.min(y0,y1)-r);
            }
        }
        return Double.isFinite(lowest)?lowest-.025:hand.len()*.38;
    }

    private static HandShape.Pose transform(HandShape.Pose p,ClientUproot.Pose at) {
        return new HandShape.Pose(at.world(p.wrist()),at.turn(p.forward()),at.turn(p.back()),
                p.side(),p.len()*at.scale(),p.curl(),p.spread());
    }

    private static void draw(ClientArms.Frame frame,HandShape.Pose hand,Vec3 outward,double grown,
                             double clock,int index,Vec3 camera,Contact.Solid world) {
        // A blocked approach waits above the obstacle; it never digs a space for a hand.
        Contact.Shape shape=Contact.Shape.of(hand);
        Vec3 displacement=Vec3.ZERO;
        for(int i=0;i<40&&shape.clearance(world,displacement)<.002;i++)displacement=displacement.add(0,.25,0);
        if(shape.clearance(world,displacement)<0)return;
        hand=hand.moved(displacement);
        Vec3 wrist=hand.wrist(),root=wrist.add(outward.scale(hand.len()*1.2)).add(0,hand.len()*.9,0);
        Vec3 b=root.lerp(wrist,.35).add(0,hand.len()*.35,0),c=wrist.subtract(hand.forward().scale(hand.len()*.3));
        Vec3[] path=Contact.clearArm(world,root,b,c,wrist,1.2,1);
        if(!Contact.clearCurveAt(world,path[0],path[1],path[2],wrist,1.2,1))return;
        double scale=Math.max(2,1+(hand.len()*.042/.022-1)/.9);
        ClientArms.arm(frame,path[0],path[1],path[2],wrist,scale,clock,index*1.7,grown,camera);
        ClientArms.hand(frame,hand,grown,path[0],camera);
        frame.puffs.add(new ClientArms.Puff(path[0].subtract(camera),.4*grown,(float)(.3*grown)));
    }
}
