package io.github.miguellopesdel.rangi.germination;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class AncestralProgressionTest {
    private static ColossalTrees.Tree tree(){var t=new ColossalTrees.Tree(UUID.randomUUID(),new BlockPos(0,80,0),144,40);t.evolving=true;return t;}
    @Test void growthStartsAtEightyAndCapsAtTwoHundredTwenty(){
        var t=tree();assertEquals(40,AncestralEcology.desiredRadius(t));t.biomass=4_000_000;assertEquals(110,AncestralEcology.desiredRadius(t));
        t.biomass=AncestralEcology.POINT_LIMIT;t.merges=100;assertEquals(110,AncestralEcology.desiredRadius(t));
    }
    @Test void bulkAbsorptionCannotInstantlyGrantCombatStrength(){
        var t=tree();double life=AncestralEcology.maxLife(t),damage=AncestralEcology.damage(t);
        AncestralEcology.gain(t,AncestralEcology.POINT_LIMIT,AncestralEcology.POINT_LIMIT);
        assertEquals(life,AncestralEcology.maxLife(t));assertEquals(damage,AncestralEcology.damage(t));
        for(int second=0;second<10;second++)AncestralDevelopment.advance(t);
        assertTrue(AncestralEcology.maxLife(t)<life*1.05);assertTrue(AncestralEcology.damage(t)<damage*1.05);
    }
    @Test void loadedNourishedTimeEventuallyReachesTheOriginalPotentialLimits(){
        var t=tree();AncestralEcology.gain(t,AncestralEcology.POINT_LIMIT,AncestralEcology.POINT_LIMIT);
        for(int second=0;second<18000;second++){t.fuel=2_000_000;AncestralConsciousness.feed(t,"vegetation",100);AncestralDevelopment.advance(t);}
        assertEquals(1e12,AncestralEcology.maxLife(t));assertEquals(1e9,AncestralEcology.damage(t));
    }
    @Test void pauseAndLackOfFoodStopDevelopment(){
        var t=tree();AncestralEcology.gain(t,1000000,100000);t.growthPaused=true;
        for(int i=0;i<1200;i++)AncestralDevelopment.tick(t);assertEquals(0,t.development);
        t.growthPaused=false;t.fuel=0;for(int i=0;i<1200;i++)AncestralDevelopment.tick(t);assertEquals(0,t.development);
        t.fuel=100;for(int i=0;i<20;i++)AncestralDevelopment.tick(t);assertTrue(t.development>0);
    }
    @Test void oldOverpoweredTreesKeepTheirResourcesButMatureTheirCombatStrengthAgain(){
        var t=tree();t.biomass=1000000;t.life=1e8;t.seedLife=1e7;
        var n=new CompoundTag();AncestralEcology.write(t,n);n.remove("development");AncestralEcology.read(t,n);
        assertEquals(1000000,t.biomass);assertEquals(0,t.development);
        assertEquals(AncestralEcology.maxLife(t),t.life);assertEquals(AncestralEcology.maxSeedLife(t),t.seedLife);
    }
    @Test void repeatedExtremeNutritionNeverOverflows(){
        var t=tree();for(int i=0;i<20;i++)AncestralEcology.gain(t,Long.MAX_VALUE,Long.MAX_VALUE);
        assertEquals(AncestralEcology.POINT_LIMIT,t.biomass);assertTrue(Double.isFinite(AncestralEcology.maxLife(t)));assertTrue(Float.isFinite(AncestralEcology.damage(t)));
        assertTrue(t.fuel>=0);assertTrue(AncestralEcology.damage(t)<=1e9);
    }
    @Test void knowledgeRequiresBothExposureAndPower(){
        var t=tree();String species="example:ancient_guardian";t.knowledge.putInt(species,1000);assertFalse(AncestralCombat.learned(t,species));
        t.biomass=100000;t.development=4;t.knowledge.putInt(species,199);assertFalse(AncestralCombat.learned(t,species));t.knowledge.putInt(species,200);assertTrue(AncestralCombat.learned(t,species));
    }
    @Test void organismsPersistDefenseKnowledgeGraftsAndResources(){
        var data=new ColossalTrees();var t=tree();t.seed=t.base.below(40);t.seedGoal=t.seed;t.life=3000;t.seedLife=1200;t.biomass=50000;t.offensive=3000;t.development=2;t.developmentTicks=13;
        t.growthPaused=true;t.redirect=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.knowledge.putInt("example:boss",240);
        CompoundTag graft=new CompoundTag();graft.putLong("seed",new BlockPos(20,30,20).asLong());graft.putInt("goalY",0);t.grafts.add(graft);data.trees.add(t);
        var copy=ColossalTrees.load(data.save(new CompoundTag())).trees.get(0);
        assertEquals(t.id,copy.id);assertEquals(t.seed,copy.seed);assertEquals(3000,copy.life);assertEquals(1200,copy.seedLife);assertEquals(2,copy.development);assertEquals(13,copy.developmentTicks);
        assertTrue(copy.growthPaused&&copy.redirect);assertFalse(copy.terrainEnabled||copy.creaturesEnabled);assertEquals(240,copy.knowledge.getInt("example:boss"));assertEquals(1,copy.grafts.size());
    }
    @Test void oldTreesReceiveABuriedSeedWithoutLosingOwnership(){
        var t=tree();t.evolving=false;AncestralEcology.read(t,new CompoundTag());assertTrue(t.evolving);assertEquals(t.base.below(40),t.seedGoal);assertEquals(0,t.cursor);assertTrue(t.life>0);
    }
    @Test void historicalProtectionAndAuthorshipSurviveReload(){
        var data=new AncestralLandData();UUID owner=UUID.randomUUID();BlockPos pos=new BlockPos(3,4,5);data.record(pos,owner);data.protect(owner,new BlockPos(10,0,10),new BlockPos(20,30,20));data.generated(new BlockPos(5,6,7),owner);
        var copy=AncestralLandData.load(data.save(new CompoundTag()));assertTrue(copy.protectedAt(pos));assertTrue(copy.protectedAt(new BlockPos(12,20,18)));assertEquals(owner,copy.author(new BlockPos(5,6,7)));
        assertFalse(copy.protectedAt(new BlockPos(5,6,7)),"Generated roots must not claim the surrounding terrain");
    }
}
