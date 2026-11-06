package io.github.miguellopesdel.rangi.germination;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class AncestralFruitGeometryTest {
    private static ColossalTrees.Tree tree(int radius){var t=new ColossalTrees.Tree(new UUID(0,1),new BlockPos(0,40,0),300,radius);t.evolving=true;t.floor=0;return t;}
    @Test void initialAndMaximumTreesHaveRealBoughSupportsAndClearFruitPockets(){
        for(int radius:new int[]{40,110}){
            var t=tree(radius);var form=AncestralTreeForm.of(t);
            assertEquals(12,form.anchors.size(),"Some boughs cannot carry fruit at radius "+radius);
            for(var a:form.anchors){
                assertEquals(ColossalTrees.WOOD,form.sample(a.support().getX(),a.support().getY(),a.support().getZ()));
                assertEquals(ColossalTrees.NONE,form.sample(a.center().getX(),a.center().getY(),a.center().getZ()),"Fruit centre is buried in its own tree");
                int r=(int)Math.ceil(5*form.fruitScale);
                for(int y=(int)Math.floor(-8*form.fruitScale);y<=Math.ceil(3*form.fruitScale);y++)for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++){
                    if(!AncestralTreeForm.fruitVoxel(x,y,z,form.fruitScale))continue;
                    assertNotEquals(ColossalTrees.LEAVES,form.sample(a.center().getX()+x,a.center().getY()+y,a.center().getZ()+z),"Foliage conceals a fruit bunch");
                }
            }
        }
    }
    @Test void forkedUpperTrunkHasOpeningsBetweenItsIndividualLimbs(){
        var t=tree(40);boolean fork=false;
        for(double rise=.48;rise<=.64;rise+=.02){
            int y=40+(int)(260*rise),wood=0;
            for(int degree=0;degree<360;degree++){
                double angle=Math.toRadians(degree);int x=(int)Math.round(Math.cos(angle)*t.radius*.65),z=(int)Math.round(Math.sin(angle)*t.radius*.65);
                if(ColossalTrees.shape(t,x,y,z)==ColossalTrees.WOOD)wood++;
            }
            if(wood>4&&wood<330)fork=true;
        }
        assertTrue(fork,"Upper wood still forms a continuous cone");
    }
    @Test void crownAndMajorBoughsReachFarBeyondTheTrunk(){
        var t=tree(40);int leaves=0,wood=0;
        for(int y=140;y<t.height;y+=2)for(int x=t.radius*3/2;x<t.reach();x++){
            int kind=ColossalTrees.shape(t,x,y,0);
            if(kind==ColossalTrees.LEAVES)leaves++;
            if(kind==ColossalTrees.WOOD)wood++;
        }
        assertTrue(leaves>100,"Canopy still hugs the trunk");
        assertTrue(wood>10,"No giant side bough reaches outside the trunk");
    }
    @Test void centralHallAndPrivateCorridorExistAtBothTrunkSizes(){
        for(int radius:new int[]{40,110}){
            var t=tree(radius);int y=40;
            assertEquals(ColossalTrees.HOLLOW,ColossalTrees.shape(t,radius/4,y+8,0),"Trunk centre has no usable hall");
            assertEquals(ColossalTrees.WOOD,ColossalTrees.shape(t,radius/4,y,0),"Hall has no floor");
            for(int z=(int)(radius*.75);z<=AncestralInterior.gate(radius)+4;z++){
                assertEquals(ColossalTrees.WOOD,ColossalTrees.shape(t,0,y+6,z),"Private gate can be bypassed above");
                assertEquals(ColossalTrees.WOOD,ColossalTrees.shape(t,3,y+2,z),"Private gate can be bypassed from its side");
            }
            for(int z=4;z<AncestralInterior.end(radius)-3;z++){
                int expected=z==AncestralInterior.gate(radius)?ColossalTrees.PASSAGE:ColossalTrees.HOLLOW;
                assertEquals(expected,ColossalTrees.shape(t,0,y+2,z),"Corridor is blocked at "+z);
            }
        }
    }
    @Test void geometryAndFruitPositionsRemainStableAfterSerialization(){
        var t=tree(40);var data=new ColossalTrees();data.trees.add(t);
        var copy=ColossalTrees.load(data.save(new net.minecraft.nbt.CompoundTag())).trees.get(0);
        assertEquals(AncestralTreeForm.of(t).anchors,AncestralTreeForm.of(copy).anchors);
        assertEquals(t.radius,copy.radius);assertEquals(t.height,copy.height);
    }
}
