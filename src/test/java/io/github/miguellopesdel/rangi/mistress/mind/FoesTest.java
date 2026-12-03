package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoesTest {
    @Test
    void dangerIsMeasuredAgainstThePlayer() {
        double player = Foes.power(20, 15, 7);
        assertEquals("weak against them", Foes.danger(Foes.power(20, 2, 3), player));
        assertEquals("far beyond them: no fight they can win", Foes.danger(Foes.power(10000, 20, 60), player));
    }

    @Test
    void stageAndBuildTellASmallFoeFromAGrownOne() {
        CompoundTag small = new CompoundTag();
        small.putInt("Phase", 1);
        CompoundTag grown = new CompoundTag();
        grown.putInt("EvolutionStage", 4);
        assertEquals("in phase 1", Foes.stage(small));
        assertEquals("at stage 4", Foes.stage(grown));
        assertEquals("", Foes.stage(new CompoundTag()));
        assertEquals("", Foes.build(.6f, 1.95f));
        assertTrue(Foes.build(30, 60).startsWith("colossal"));
        assertEquals("nearly dead", Foes.hurt(5, 100));
    }

    @Test
    void aBodyInAPlayersShapeIsKnownByWhatItsMakerCalledIt() {
        assertEquals("Golem", Foes.kindOf("GolemFakePlayer"));
        assertEquals("Shadow Clone", Foes.kindOf("ShadowCloneEntity"));
        assertEquals("", Foes.kindOf("FakePlayer"));
    }

    @Test
    void aHealingFoeIsToldApartFromOneGoingDown() {
        assertTrue(FoeWatch.trend(400, 2000, 8000).startsWith("healing fast"));
        assertTrue(FoeWatch.trend(-200, 2000, 8000).contains("down in about 10 s"));
        assertEquals("", FoeWatch.trend(1, 2000, 8000));
    }
}
