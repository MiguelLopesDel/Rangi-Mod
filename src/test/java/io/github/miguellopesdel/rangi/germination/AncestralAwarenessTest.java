package io.github.miguellopesdel.rangi.germination;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class AncestralAwarenessTest {
    private static ColossalTrees.Tree tree(){var t=new ColossalTrees.Tree(UUID.randomUUID(),new BlockPos(0,40,0),300,40);t.evolving=true;t.floor=0;return t;}
    @Test void dangerEscalatesAndCalmsWithoutChangingCombatPotential(){
        var t=tree();double damage=AncestralEcology.damage(t);t.mind.putBoolean("attacked",true);t.mind.putLong("lastAttack",100);t.mind.putInt("pressure",1);
        assertEquals(1,AncestralConsciousness.desiredState(t,101));t.mind.putInt("pressure",3);assertEquals(2,AncestralConsciousness.desiredState(t,101));
        t.seedLife=AncestralEcology.maxSeedLife(t)*.2;assertEquals(3,AncestralConsciousness.desiredState(t,101));t.seedLife=AncestralEcology.maxSeedLife(t);assertEquals(0,AncestralConsciousness.desiredState(t,700));
        assertEquals(damage,AncestralEcology.damage(t));
    }
    @Test void reservesAreSeparateBoundedAndSpentOnlyWhenAvailable(){
        var t=tree();AncestralConsciousness.feed(t,"water",Long.MAX_VALUE);assertEquals(1_000_000,AncestralConsciousness.reserve(t,"water"));
        assertEquals(0,AncestralConsciousness.reserve(t,"minerals"));assertFalse(AncestralConsciousness.spend(t,"hunt",1));
        assertTrue(AncestralConsciousness.spend(t,"water",1));assertEquals(999999,AncestralConsciousness.reserve(t,"water"));
        t.seedLife=1;assertEquals(.03,AncestralConsciousness.healing(t));assertEquals(999998,AncestralConsciousness.reserve(t,"water"));
    }
    @Test void profileAndMemoryPersistAndProduceDifferentGeometry(){
        var t=tree();var plains=AncestralTreeForm.of(t).anchors.toString();t.mind.putInt("profile",3);AncestralConsciousness.revise(t);
        assertNotEquals(plains,AncestralTreeForm.of(t).anchors.toString());AncestralConsciousness.feed(t,"hunt",350);t.mind.putInt("rooms",2);AncestralConsciousness.revise(t);
        var data=new ColossalTrees();data.trees.add(t);var copy=ColossalTrees.load(data.save(new CompoundTag())).trees.get(0);
        assertEquals(t.mind,copy.mind);assertEquals(AncestralTreeForm.of(t).rooms,AncestralTreeForm.of(copy).rooms);
    }
    @Test void roomStaircaseHasContinuousStepsAndHeadroom(){
        var t=tree();t.mind.putInt("rooms",3);AncestralConsciousness.revise(t);var form=AncestralTreeForm.of(t);
        int top=form.rooms.stream().mapToInt(AncestralHabitat.Room::floor).max().orElseThrow();
        for(int y=1;y<=top;y++){
            int[] step=AncestralHabitat.stair(y);assertEquals(ColossalTrees.WOOD,form.sample(step[0],form.ground+y,step[1]),"Missing step at "+y);
            for(int dy=1;dy<=2;dy++)assertEquals(ColossalTrees.HOLLOW,form.sample(step[0],form.ground+y+dy,step[1]),"No headroom at "+y);
            if(y>1){int[] previous=AncestralHabitat.stair(y-1);assertEquals(1,Math.abs(step[0]-previous[0])+Math.abs(step[1]-previous[1]));}
        }
    }
}
