package io.github.miguellopesdel.rangi.command;

import io.github.miguellopesdel.rangi.ability.AbilityGroup;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AbilityNameTest {
    @Test
    void aGroupNamesAllItsMembersAndAnAbilityItself() {
        assertArrayEquals(new RangiAbility[]{RangiAbility.ARMS}, RangiCommand.named("arms"));
        assertArrayEquals(new RangiAbility[]{RangiAbility.LAUNCH, RangiAbility.PERSISTENCE}, RangiCommand.named("time_stop"));
        assertArrayEquals(new RangiAbility[]{RangiAbility.PASSAGE}, RangiCommand.named("PASSAGE"));
        assertNull(RangiCommand.named("nothing_such"));
    }

    @Test
    void everyAbilityAndGroupCanBeNamed() {
        for (RangiAbility a : RangiAbility.values()) assertNotNull(RangiCommand.named(a.id()), a.id());
        for (AbilityGroup g : AbilityGroup.values()) assertNotNull(RangiCommand.named(g.id()), g.id());
    }
}
