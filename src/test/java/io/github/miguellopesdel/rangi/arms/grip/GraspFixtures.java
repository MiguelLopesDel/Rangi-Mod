package io.github.miguellopesdel.rangi.arms.grip;
import net.minecraft.world.phys.AABB;
import java.util.*;
public final class GraspFixtures {
    public static GraspGeometry geometry(String kind) {
        ArrayList<AABB> boxes=new ArrayList<>();
        switch(kind) {
            case "cube" -> boxes.add(new AABB(-.5,0,-.5,.5,1,.5));
            case "trunk" -> {for(int y=0;y<6;y++)boxes.add(new AABB(-.5,y,-.5,.5,y+1,.5));}
            case "slab" -> boxes.add(new AABB(-.5,0,-.5,.5,.5,.5));
            case "pane" -> boxes.add(new AABB(-.03125,0,-.5,.03125,1,.5));
            case "stairs" -> {boxes.add(new AABB(-.5,0,-.5,.5,.5,.5));boxes.add(new AABB(0,.5,-.5,.5,1,.5));}
            case "beam" -> {for(int z=-5;z<=5;z++)boxes.add(new AABB(-.5,0,z-.5,.5,1,z+.5));}
            case "fence" -> {boxes.add(new AABB(-.125,0,-.125,.125,1.5,.125));boxes.add(new AABB(-.5,.5,-.0625,.5,.6875,.0625));}
            case "leaves","house","frame" -> {
                int height=kind.equals("house")?5:kind.equals("leaves")?4:1;
                for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)for(int y=0;y<height;y++) {
                    if(kind.equals("house")&&Math.abs(x)<3&&Math.abs(z)<3&&y<height-1)continue;
                    if(kind.equals("frame")&&Math.abs(x)<3&&Math.abs(z)<3)continue;
                    if(kind.equals("leaves")&&(Math.abs(x)+Math.abs(z)+y>6||x==0&&z==0&&y==0))continue;
                    boxes.add(new AABB(x-.5,y,z-.5,x+.5,y+1,z+.5));
                }
            }
            default -> throw new IllegalArgumentException(kind);
        }
        return new GraspGeometry(boxes);
    }
    public static final List<String> KINDS=List.of("cube","trunk","slab","pane","stairs","beam","fence","leaves","house","frame");
}
