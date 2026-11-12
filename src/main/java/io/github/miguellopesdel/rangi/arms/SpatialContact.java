package io.github.miguellopesdel.rangi.arms;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Exact sphere queries over collision boxes, pruning empty space rather than visiting its blocks. */
public final class SpatialContact implements Contact.Solid {
    private final Node root;
    private static final SpatialContact EMPTY=new SpatialContact(List.of());
    public SpatialContact(List<AABB> boxes) {
        AABB[] copy=boxes.toArray(AABB[]::new);
        root=copy.length==0?null:build(copy,0,copy.length);
    }
    private static final class Node {
        final AABB bounds;
        final Node left,right;
        final AABB[] boxes;
        Node(AABB bounds,Node left,Node right,AABB[] boxes){this.bounds=bounds;this.left=left;this.right=right;this.boxes=boxes;}
    }
    private static Node build(AABB[] boxes,int from,int to) {
        AABB bounds=boxes[from];for(int i=from+1;i<to;i++)bounds=bounds.minmax(boxes[i]);
        if(to-from<=8)return new Node(bounds,null,null,Arrays.copyOfRange(boxes,from,to));
        int axis=bounds.getXsize()>=bounds.getYsize()&&bounds.getXsize()>=bounds.getZsize()?0:bounds.getYsize()>=bounds.getZsize()?1:2;
        Arrays.sort(boxes,from,to,Comparator.comparingDouble(b->axis==0?b.minX+b.maxX:axis==1?b.minY+b.maxY:b.minZ+b.maxZ));
        int mid=(from+to)>>>1;
        return new Node(bounds,build(boxes,from,mid),build(boxes,mid,to),null);
    }
    public double clearance(double x,double y,double z,double radius) {
        return nearest(root,x,y,z,radius+.3)-radius;
    }
    private static double nearest(Node node,double x,double y,double z,double best) {
        if(node==null||Contact.signed(node.bounds,x,y,z)>=best)return best;
        if(node.boxes!=null) {
            for(AABB box:node.boxes)best=Math.min(best,Contact.signed(box,x,y,z));
            return best;
        }
        double a=Contact.signed(node.left.bounds,x,y,z),b=Contact.signed(node.right.bounds,x,y,z);
        if(a<=b){best=nearest(node.left,x,y,z,best);return nearest(node.right,x,y,z,best);}
        best=nearest(node.right,x,y,z,best);return nearest(node.left,x,y,z,best);
    }
    @Override public List<AABB> boxes(int x,int y,int z) {
        ArrayList<AABB> found=new ArrayList<>();collect(root,new AABB(x,y,z,x+1,y+1,z+1),found);return found;
    }
    private static void collect(Node n,AABB area,List<AABB> out) {
        if(n==null||!n.bounds.intersects(area))return;
        if(n.boxes!=null){for(AABB b:n.boxes)if(b.intersects(area))out.add(b);return;}
        collect(n.left,area,out);collect(n.right,area,out);
    }

    /**
     * The sections whose blocks changed, in order (a ring: an index that has fallen further behind than it
     * holds forgets everything). Written as blocks change, read by indices before they are used.
     */
    public static final class Changes {
        private static final int KEEP=8192;
        private static final long[] LOG=new long[KEEP];
        private static long next;
        public static synchronized void block(BlockPos pos) {
            LOG[(int)(next++%KEEP)]=BlockPos.asLong(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);
        }
        /** A column loaded (or sent again): every section of it. */
        public static synchronized void column(int x,int z,int minSection,int maxSection) {
            for(int y=minSection;y<maxSection;y++)LOG[(int)(next++%KEEP)]=BlockPos.asLong(x,y,z);
        }
        static synchronized long now(){return next;}
        /** How many block changes have been heard of so far (it moves on whenever one is). */
        public static synchronized long seen(){return next;}
        /** Drops from an index the sections changed since it last looked; returns where it has now looked to. */
        static synchronized long forget(long seen,Long2ObjectOpenHashMap<SpatialContact> sections) {
            if(next-seen>KEEP)sections.clear();
            else for(long s=seen;s<next;s++)sections.remove(LOG[(int)(s%KEEP)]);
            return next;
        }
        private Changes(){}
    }

    /**
     * An index of loaded sections, kept from tick to tick and rebuilt a section at a time as its blocks change
     * (refresh() before use). No chunk requests are made for empty or unloaded space, and unloaded space is
     * not remembered as empty.
     */
    public static final class World implements Contact.Solid {
        private final Level level;
        private final LongOpenHashSet selected;
        private final double press;
        private final Long2ObjectOpenHashMap<SpatialContact> sections=new Long2ObjectOpenHashMap<>();
        private final Contact.Solid fallback;
        private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
        private long seen=Changes.now();
        public World(Level level,LongOpenHashSet selected,double press) {
            this.level=level;this.selected=new LongOpenHashSet(selected);this.press=press;
            fallback=Contact.of(level);
        }
        public World fork(){return new World(level,selected,press);}
        /** Forgets the sections whose blocks changed since the last look. On the thread that uses it. */
        public void refresh(){seen=Changes.forget(seen,sections);}
        public Level level(){return level;}
        @Override public List<AABB> boxes(int x,int y,int z) {
            if(selected.contains(BlockPos.asLong(x,y,z)))return List.of(new AABB(x+press,y+press,z+press,x+1-press,y+1-press,z+1-press));
            return fallback.boxes(x,y,z);
        }
        public double clearance(double x,double y,double z,double radius) {
            double best=radius+.3,reach=best+1;
            int x0=(int)Math.floor((x-reach)/16),x1=(int)Math.floor((x+reach)/16);
            int y0=Math.max(level.getMinSection(),(int)Math.floor((y-reach)/16)),y1=Math.min(level.getMaxSection()-1,(int)Math.floor((y+reach)/16));
            int z0=(int)Math.floor((z-reach)/16),z1=(int)Math.floor((z+reach)/16);
            for(int sx=x0;sx<=x1;sx++)for(int sz=z0;sz<=z1;sz++) {
                for(int sy=y0;sy<=y1;sy++) {
                    // Include protruding collision shapes while rejecting sections outside the nearest range.
                    double dx=Math.max(sx*16-1-x,x-(sx+1)*16-1),dy=Math.max(sy*16-1-y,y-(sy+1)*16-1),dz=Math.max(sz*16-1-z,z-(sz+1)*16-1);
                    double bound=dx<=0&&dy<=0&&dz<=0?Math.max(dx,Math.max(dy,dz)):Math.sqrt(Math.max(0,dx)*Math.max(0,dx)+Math.max(0,dy)*Math.max(0,dy)+Math.max(0,dz)*Math.max(0,dz));
                    if(bound>=best)continue;
                    long key=BlockPos.asLong(sx,sy,sz);
                    SpatialContact indexed=sections.get(key);
                    if(indexed==null) {
                        var chunk=level.getChunkSource().getChunk(sx,sz,ChunkStatus.FULL,false);
                        if(chunk==null)continue;
                        var section=chunk.getSection(level.getSectionIndexFromSectionY(sy));
                        if(section.hasOnlyAir()){sections.put(key,EMPTY);continue;}
                        List<AABB> boxes=new ArrayList<>();
                        for(int by=0;by<16;by++)for(int bz=0;bz<16;bz++) {
                            int run=-1;
                            for(int bx=0;bx<=16;bx++) {
                                int wx=sx*16+bx,wy=sy*16+by,wz=sz*16+bz;
                                var state=bx==16?null:section.getBlockState(bx,by,bz);
                                boolean chosen=bx<16&&selected.contains(BlockPos.asLong(wx,wy,wz));
                                net.minecraft.world.phys.shapes.VoxelShape shape=null;
                                if(state!=null&&!state.isAir()&&!chosen){cursor.set(wx,wy,wz);shape=state.getCollisionShape(level,cursor);}
                                boolean full=shape==net.minecraft.world.phys.shapes.Shapes.block();
                                if(full){if(run<0)run=bx;continue;}
                                if(run>=0){boxes.add(new AABB(sx*16+run,wy,wz,wx,wy+1,wz+1));run=-1;}
                                if(chosen)boxes.add(new AABB(wx+press,wy+press,wz+press,wx+1-press,wy+1-press,wz+1-press));
                                else if(shape!=null&&!shape.isEmpty())for(AABB box:shape.toAabbs())boxes.add(box.move(wx,wy,wz));
                            }
                        }
                        indexed=new SpatialContact(boxes);sections.put(key,indexed);
                    }
                    best=nearest(indexed.root,x,y,z,best);
                }
            }
            return best-radius;
        }
    }
}
