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
        for(String kind:List.of("block","trunk","house","leaves","frame","slab","stairs","beam"))for(boolean raised:new boolean[]{false,true}) {
            int width=Set.of("house","leaves","frame").contains(kind)?7:1,height=kind.equals("house")?5:kind.equals("leaves")?4:kind.equals("trunk")?6:1;
            List<AABB> occupied=new ArrayList<>();
            if(kind.equals("slab"))occupied.add(new AABB(-.5,0,-.5,.5,.5,.5));
            else if(kind.equals("stairs")){occupied.add(new AABB(-.5,0,-.5,.5,.5,.5));occupied.add(new AABB(0,.5,-.5,.5,1,.5));}
            else if(kind.equals("beam"))for(int z=-5;z<=5;z++)occupied.add(new AABB(-.5,0,z-.5,.5,1,z+.5));
            else for(int x=-width/2;x<=width/2;x++)for(int z=-width/2;z<=width/2;z++)for(int y=0;y<height;y++) {
                if(kind.equals("house")&&Math.abs(x)<3&&Math.abs(z)<3&&y<height-1)continue;
                if(kind.equals("frame")&&Math.abs(x)<3&&Math.abs(z)<3)continue;
                if(kind.equals("leaves")&&(Math.abs(x)+Math.abs(z)+y>6||x==0&&z==0&&y==0))continue;
                occupied.add(new AABB(x-.5,y,z-.5,x+.5,y+1,z+.5));
            }
            var piece=new ClientUproot.Piece();piece.minX=piece.minZ=-(width/2);piece.maxX=piece.maxZ=width/2;piece.maxY=height-1;
            piece.tornAt=raised?0:-1;
            piece.geometry=new io.github.miguellopesdel.rangi.arms.grip.GraspGeometry(occupied);
            var prepared=io.github.miguellopesdel.rangi.arms.grip.GraspPlanner.prepare(piece.geometry);
            piece.grasp=prepared.holding();piece.extraction=prepared.extraction();piece.extractionOptions=prepared.extractionOptions();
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
                pieceGap=Math.min(pieceGap,piece.geometry.gap(x,y-(raised?6:0),z,r));
            }
            String meta=String.format(Locale.ROOT,"{\"width\":%d,\"height\":%d,\"bottom\":%d,\"palms\":%d,\"floorGap\":%.6f,\"pieceGap\":%s}",width,height,raised?6:0,frame.palms.size(),floorGap,Double.isFinite(pieceGap)?String.format(Locale.ROOT,"%.6f",pieceGap):"null");
            StringBuilder parts=new StringBuilder("[");for(var box:occupied){if(parts.length()>1)parts.append(',');parts.append(String.format(Locale.ROOT,"[%.6f,%.6f,%.6f,%.6f,%.6f,%.6f]",box.minX,box.minY+(raised?6:0),box.minZ,box.maxX,box.maxY+(raised?6:0),box.maxZ));}parts.append(']');
            meta=meta.substring(0,meta.length()-1)+",\"kind\":\""+kind+"\",\"boxes\":"+parts+",\"supported\":"+piece.grasp.supported()+",\"initialHands\":"+piece.extraction.size()+"}";
            Files.writeString(output.resolve(name+".json"),meta);System.out.println(name+" palms="+frame.palms.size()+" supported="+piece.grasp.supported()+" initial="+piece.extractionOptions.size()+" floorGap="+floorGap+" pieceGap="+pieceGap);
        }
    }
}
