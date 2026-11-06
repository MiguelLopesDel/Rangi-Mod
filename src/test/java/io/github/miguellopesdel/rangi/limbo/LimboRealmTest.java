package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class LimboRealmTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap(){VanillaTestBootstrap.initialize();}
    @Test void territoryIncludesItsEntireBoundaryAndRejectsAdjacentBlocks() {
        var region=new LimboRealmData.Region("main","Base",new BlockPos(-10,-200,-30),new BlockPos(20,400,50),false,false);
        assertTrue(region.contains(new BlockPos(-10,-200,-30)));assertTrue(region.contains(new BlockPos(20,400,50)));
        assertFalse(region.contains(new BlockPos(21,64,0)));assertFalse(region.contains(new BlockPos(0,401,0)));
        assertFalse(region.contains(new BlockPos(0,64,-31)));
    }
    @Test void ownershipIsIndependentOfWhetherAnotherPlayerHasRangiPowers() {
        var data=new LimboRealmData();data.owner=UUID.randomUUID();assertTrue(data.isOwner(data.owner));assertFalse(data.isOwner(UUID.randomUUID()));assertFalse(data.isOwner(null));
    }
    @Test void permissionsRemainIndependentAndPersistThroughNbt() throws Exception {
        var data=new LimboRealmData();data.owner=UUID.randomUUID();data.ownerName="alice";
        data.regions.add(new LimboRealmData.Region("main","Base",new BlockPos(-3,-128,-4),new BlockPos(5,300,6),false,false));
        data.permissions("main",true,false);assertTrue(data.main().visitors());assertFalse(data.main().entities());
        data.permissions("main",false,true);assertFalse(data.main().visitors());assertTrue(data.main().entities());
        data.cornerA=new BlockPos(-2,-64,12);data.cornerB=new BlockPos(4,80,20);data.original=UUID.randomUUID().toString();
        data.blueprints.add(new LimboRealmData.Blueprint(data.original,"test",data.cornerA,data.cornerB,true,1234,2));
        var named=new LimboRealmData.Named(UUID.randomUUID(),"bob",123.5,40,-120.5,true);data.atlas.put(named.id(),named);data.islandChunks.put(-12L,256);
        var load=LimboRealmData.class.getDeclaredMethod("load",CompoundTag.class);load.setAccessible(true);
        var restored=(LimboRealmData)load.invoke(null,data.save(new CompoundTag()));
        assertEquals(data.owner,restored.owner);assertEquals(data.regions,restored.regions);assertEquals(data.blueprints,restored.blueprints);
        assertEquals(data.atlas,restored.atlas);assertEquals(data.cornerA,restored.cornerA);assertEquals(data.islandChunks,restored.islandChunks);assertEquals(data.original,restored.original);
        restored.permissions("unknown",true,true);assertEquals(1,restored.regions.size());
    }
    @Test void ownerVisitorAndEntityPermissionsAreEnforcedSeparately() {
        var data=new LimboRealmData();data.owner=UUID.randomUUID();UUID visitor=UUID.randomUUID();BlockPos p=new BlockPos(1,65,1);
        data.regions.add(new LimboRealmData.Region("main","Base",new BlockPos(0,60,0),new BlockPos(10,90,10),false,false));
        assertTrue(LimboProtection.permits(data,p,data.owner,true));assertFalse(LimboProtection.permits(data,p,visitor,true));
        assertFalse(LimboProtection.permits(data,p,null,false));assertTrue(LimboProtection.permits(data,new BlockPos(11,65,1),visitor,true));
        data.permissions("main",true,false);assertTrue(LimboProtection.permits(data,p,visitor,true));assertFalse(LimboProtection.permits(data,p,null,false));
        data.permissions("main",false,true);assertFalse(LimboProtection.permits(data,p,visitor,true));assertTrue(LimboProtection.permits(data,p,null,false));
    }
    @Test void overlappingRegionsUseTheMostRestrictivePolicy() {
        var data=new LimboRealmData();data.owner=UUID.randomUUID();BlockPos p=new BlockPos(1,65,1);
        data.regions.add(new LimboRealmData.Region("a","A",new BlockPos(0,60,0),new BlockPos(10,90,10),true,true));
        data.regions.add(new LimboRealmData.Region("b","B",new BlockPos(1,60,1),new BlockPos(2,90,2),false,false));
        assertFalse(LimboProtection.permits(data,p,UUID.randomUUID(),true));assertFalse(LimboProtection.permits(data,p,null,false));
        assertTrue(LimboProtection.permits(data,p,data.owner,true));
    }
    @Test void reversedSelectionsAndNegativeCoordinatesHaveCorrectBounds() {
        BlockPos a=new BlockPos(-35,120,-17),b=new BlockPos(20,-64,50);
        assertEquals(new BlockPos(-35,-64,-17),LimboBlueprints.min(a,b));assertEquals(new BlockPos(20,120,50),LimboBlueprints.max(a,b));
        assertTrue(LimboBlueprints.inside(new BlockPos(-35,0,0),LimboBlueprints.min(a,b),LimboBlueprints.max(a,b)));
        assertFalse(LimboBlueprints.inside(new BlockPos(-36,0,0),LimboBlueprints.min(a,b),LimboBlueprints.max(a,b)));
    }
}
