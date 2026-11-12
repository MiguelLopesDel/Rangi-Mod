package io.github.miguellopesdel.rangi.arms;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class ExperienceClustersTest {
    @Test void countedOrbsKeepEveryPointWhenPacked() {
        CompoundTag kept=new CompoundTag();
        kept.putShort("Value",(short)7);kept.putInt("Count",40);
        kept.putShort("Health",(short)5);kept.putShort("Age",(short)600);
        long first=ExperienceClusters.amount(kept.getShort("Value"),kept.getInt("Count"));
        long second=ExperienceClusters.amount(11,35);
        int combined=ExperienceClusters.combined(first,second);
        ExperienceClusters.combine(kept,combined,200);
        assertEquals(first+second,ExperienceClusters.amount(kept.getShort("Value"),kept.getInt("Count")));
        assertEquals(665,kept.getShort("Value"));assertEquals(1,kept.getInt("Count"));
        assertEquals(5,kept.getShort("Health"));assertEquals(200,kept.getShort("Age"));
    }
    @Test void valuesNeverWrapTheSavedSignedShortOrTheCountedTotal() {
        assertEquals(32767,ExperienceClusters.combined(30000,2767));
        assertEquals(-1,ExperienceClusters.combined(30000,2768));
        assertEquals(-1,ExperienceClusters.combined(Long.MAX_VALUE,1));
        assertEquals(-1,ExperienceClusters.combined(10,Long.MAX_VALUE));
        assertEquals(70366596661249L,ExperienceClusters.amount(32767,Integer.MAX_VALUE));
        assertEquals(-1,ExperienceClusters.combined(0,10));
    }
    @Test void randomBatchesPreserveTotalExperienceAcrossSplitsAndNbtRoundTrips() {
        Random random=new Random(123908);
        long offered=0,stored=0;int bundle=0;
        for(int i=0;i<10000;i++) {
            int value=1+random.nextInt(2477),count=1+random.nextInt(12);
            int amount=(int)ExperienceClusters.amount(value,count);offered+=amount;
            int next=ExperienceClusters.combined(bundle,amount);
            if(next<0){stored+=bundle;bundle=amount;}else bundle=next;
            CompoundTag data=new CompoundTag();ExperienceClusters.combine(data,bundle,0);
            assertEquals(bundle,ExperienceClusters.amount(data.getShort("Value"),data.getInt("Count")));
        }
        assertEquals(offered,stored+bundle);
    }
    @Test void spatialCellsRemainLocalAndSeparateVerticalLayersAndNegativeCoordinates() {
        assertEquals(ExperienceClusters.cell(.1,.1,.1),ExperienceClusters.cell(3.9,3.9,3.9));
        assertNotEquals(ExperienceClusters.cell(.1,.1,.1),ExperienceClusters.cell(4,.1,.1));
        assertNotEquals(ExperienceClusters.cell(.1,.1,.1),ExperienceClusters.cell(.1,4,.1));
        assertNotEquals(ExperienceClusters.cell(-.1,.1,.1),ExperienceClusters.cell(.1,.1,.1));
        assertNotEquals(ExperienceClusters.cell(0,-65,0),ExperienceClusters.cell(0,-61,0));
    }
}
