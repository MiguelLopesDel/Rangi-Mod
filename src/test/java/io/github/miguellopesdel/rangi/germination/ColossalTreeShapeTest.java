package io.github.miguellopesdel.rangi.germination;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class ColossalTreeShapeTest {
    @Test void fullSizedTreeHasAMassiveCrownAndAHollowAccessibleTrunk(){
        var tree=new ColossalTrees.Tree(UUID.randomUUID(),BlockPos.ZERO,192,56);
        int leaves=0,wood=0,minX=999,maxX=-999,maxY=0;
        for(int y=0;y<tree.height;y++)for(int x=-tree.radius;x<=tree.radius;x++)for(int z=-tree.radius;z<=tree.radius;z++){
            int kind=ColossalTrees.shape(tree,x,y,z);if(kind==0)continue;
            if(kind==1)wood++;else leaves++;
            minX=Math.min(minX,x);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);
        }
        assertTrue(leaves>150_000,"The crown is too sparse: "+leaves);
        assertTrue(wood>10_000,"The trunk and boughs lack mass: "+wood);
        assertTrue(maxX-minX>=100,"The crown is too narrow");
        assertEquals(191,maxY);
        assertEquals(0,ColossalTrees.shape(tree,0,10,0),"The trunk has no hollow interior");
        assertEquals(0,ColossalTrees.shape(tree,0,3,15),"Buttress roots block the entrance");
    }
    @Test void serializedTreeResumesItsExactGrowthAndDoesNotRefillHarvestedStock(){
        var data=new ColossalTrees();var tree=new ColossalTrees.Tree(UUID.randomUUID(),new BlockPos(12,70,-8),192,56);
        tree.scan=1024;tree.depth=17;tree.scanTop=90;tree.cursor=76543;tree.fuel=1000;tree.apples=0;tree.fruit=3;tree.nectar=1;tree.sleeping=true;
        data.trees.add(tree);
        var copy=ColossalTrees.load(data.save(new net.minecraft.nbt.CompoundTag())).trees.get(0);
        assertEquals(tree.owner,copy.owner);assertEquals(tree.base,copy.base);assertEquals(tree.cursor,copy.cursor);
        assertEquals(tree.scan,copy.scan);assertEquals(tree.depth,copy.depth);assertEquals(tree.scanTop,copy.scanTop);
        assertEquals(0,copy.apples);assertEquals(3,copy.fruit);assertEquals(1,copy.nectar);assertTrue(copy.sleeping);
    }
    private static int trunkWidth(ColossalTrees.Tree t,int y){
        int min=999,max=-999;
        for(int x=-t.reach();x<=t.reach();x++)if(ColossalTrees.shape(t,x,y,0)==1&&Math.abs(x)<=t.radius*1.3){min=Math.min(min,x);max=Math.max(max,x);}
        return max-min+1;
    }
    @Test void ancestralTrunkIsEightyAcrossAtFirstAndTwoHundredTwentyAtMost(){
        for(int[] c:new int[][]{{40,280,80},{110,280,220}}){
            // grows from 40 blocks under the surface (its seed's depth)
            var t=new ColossalTrees.Tree(UUID.randomUUID(),new BlockPos(0,40,0),c[1],c[0]);t.evolving=true;t.floor=0;
            int ground=40,above=c[1]-ground;
            int width=trunkWidth(t,ground+(int)(above*.3));
            assertTrue(Math.abs(width-c[2])<=c[2]*.15,"Trunk is "+width+" across, not about "+c[2]);
            assertEquals(ColossalTrees.WOOD,ColossalTrees.shape(t,0,ground+above/3,0),"The trunk is not solid");
            assertEquals(ColossalTrees.WOOD,ColossalTrees.shape(t,c[0]/2,ground+above/3,0),"The trunk is not solid");
            // the owner's way in: closed doorway, corridor, shaft down to the seed's chamber
            int outer=0;for(int z=0;z<=t.reach();z++)if(ColossalTrees.shape(t,0,ground+2,z)==ColossalTrees.PASSAGE)outer=z;
            assertTrue(outer>c[0],"The doorway is not closed by owner-only wood");
            assertEquals(ColossalTrees.HOLLOW,ColossalTrees.shape(t,0,ground+2,c[0]/2),"No corridor behind the doorway");
            assertEquals(ColossalTrees.HOLLOW,ColossalTrees.shape(t,0,ground/2,0),"No shaft down to the seed");
            assertEquals(ColossalTrees.HOLLOW,ColossalTrees.shape(t,3,2,0),"No chamber round the seed");
            int crownMin=999,crownMax=-999;
            for(int y=ground;y<t.height;y+=3)for(int x=-t.reach();x<=t.reach();x+=2)if(ColossalTrees.shape(t,x,y,0)==ColossalTrees.LEAVES){crownMin=Math.min(crownMin,x);crownMax=Math.max(crownMax,x);}
            assertTrue(crownMax-crownMin>width*1.3,"The crown ("+(crownMax-crownMin)+") is not wider than the trunk ("+width+")");
        }
    }
}
