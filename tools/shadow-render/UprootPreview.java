package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Contact;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Exports the actual indexed arm surfaces for previews without a game or graphics context. */
public final class UprootPreview {
    public static void main(String[] args)throws Exception {
        Path output=Path.of(args[0]);Files.createDirectories(output);
        for(String kind:List.of("block","trunk","house"))for(boolean raised:new boolean[]{false,true}) {
            int width=kind.equals("house")?7:1,height=kind.equals("house")?5:kind.equals("trunk")?6:1;
            var piece=new ClientUproot.Piece();piece.minX=piece.minZ=-(width/2);piece.maxX=piece.maxZ=width/2;piece.maxY=height-1;
            piece.tornAt=raised?0:-1;
            var pose=new ClientUproot.Pose(new Vec3(0,raised?6:0,0),0,0,0,1);
            Contact.Solid floor=(x,y,z)->y<0?List.of(new AABB(x,y,z,x+1,y+1,z+1)):List.of();
            var frame=new ClientArms.Frame();
            ClientUproot.hands(frame,piece,pose,1,20,Vec3.ZERO,floor,1000);
            ShadowMesh mesh=ShadowMesh.begin();
            for(var tube:frame.tubes)mesh.tube(tube);for(var palm:frame.palms)mesh.palm(palm);
            var vf=ShadowMesh.class.getDeclaredField("vertices");var inf=ShadowMesh.class.getDeclaredField("indices");vf.setAccessible(true);inf.setAccessible(true);
            ByteBuffer vertices=((ByteBuffer)vf.get(mesh)).duplicate().order(ByteOrder.nativeOrder()),indices=((ByteBuffer)inf.get(mesh)).duplicate().order(ByteOrder.nativeOrder());
            int n=vertices.position()/32,m=indices.position()/4;
            String name=kind+(raised?"-held":"-ground");
            try(var out=new DataOutputStream(Files.newOutputStream(output.resolve(name+".mesh")))) {
                out.writeInt(n);out.writeInt(m);
                for(int i=0;i<n;i++){for(int a=0;a<3;a++)out.writeFloat(vertices.getFloat(i*32+a*4));for(int a=0;a<3;a++)out.writeFloat(vertices.get(i*32+28+a)/127f);}
                for(int i=0;i<m;i++)out.writeInt(indices.getInt(i*4));
            }
            double floorGap=Double.POSITIVE_INFINITY,pieceGap=Double.POSITIVE_INFINITY;
            AABB object=new AABB(-width*.5,raised?6:0,-width*.5,width*.5,(raised?6:0)+height,width*.5);
            for(var tube:frame.tubes)for(int i=0;i<tube.radius.length;i++) {
                double[] p=tube.coordinates;double r=tube.radius[i];floorGap=Math.min(floorGap,p[i*3+1]-r);
                if(!raised)continue;
                double x=p[i*3],y=p[i*3+1],z=p[i*3+2];
                double dx=Math.max(object.minX-x,x-object.maxX),dy=Math.max(object.minY-y,y-object.maxY),dz=Math.max(object.minZ-z,z-object.maxZ);
                double distance=dx<=0&&dy<=0&&dz<=0?Math.max(dx,Math.max(dy,dz)):Math.sqrt(Math.pow(Math.max(0,dx),2)+Math.pow(Math.max(0,dy),2)+Math.pow(Math.max(0,dz),2));
                pieceGap=Math.min(pieceGap,distance-r);
            }
            String meta=String.format(Locale.ROOT,"{\"width\":%d,\"height\":%d,\"bottom\":%d,\"palms\":%d,\"floorGap\":%.6f,\"pieceGap\":%s}",width,height,raised?6:0,frame.palms.size(),floorGap,Double.isFinite(pieceGap)?String.format(Locale.ROOT,"%.6f",pieceGap):"null");
            Files.writeString(output.resolve(name+".json"),meta);System.out.println(name+" "+meta);
        }
    }
}
