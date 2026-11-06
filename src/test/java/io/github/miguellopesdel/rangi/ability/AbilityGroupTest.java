package io.github.miguellopesdel.rangi.ability;

import io.github.miguellopesdel.rangi.client.ClientAbilityState;
import io.github.miguellopesdel.rangi.network.AbilityStatePacket;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AbilityGroupTest {
    private static int mask(RangiAbility... abilities) {
        int mask = 0;
        for (var a : abilities) mask |= 1 << a.ordinal();
        return mask;
    }
    @AfterEach void resetClient() { ClientAbilityState.reset(); }

    @Test void groupsPartitionAllExistingAbilitiesWithoutChangingSavedIds() {
        EnumSet<RangiAbility> seen = EnumSet.noneOf(RangiAbility.class);
        for (var group : AbilityGroup.values()) for (var ability : group.members()) {
            assertTrue(seen.add(ability), "Ability occurs in more than one group: " + ability);
            assertEquals(group, AbilityGroup.of(ability));
        }
        assertEquals(EnumSet.allOf(RangiAbility.class), seen);
        assertEquals(14, AbilityGroup.values().length);
        assertEquals(2, RangiAbility.LAUNCH.ordinal());
        assertEquals(19, RangiAbility.PERSISTENCE.ordinal());
        assertEquals(20, RangiAbility.REVELATION.ordinal());
        assertEquals(21, RangiAbility.FIRMAMENT.ordinal());
        assertEquals(22, RangiAbility.ARMS.ordinal());
        assertEquals(List.of(RangiAbility.HIERARCHY, RangiAbility.SUPREMACY, RangiAbility.SENTENCE, RangiAbility.EXCLUSION),
                AbilityGroup.JUDGMENT.members());
    }
    @Test void individuallyGrantedAbilitiesNeverUnlockOtherMembersOfTheirGroup() {
        int granted = mask(RangiAbility.LAUNCH, RangiAbility.HEART);
        assertEquals(List.of(AbilityGroup.HEART, AbilityGroup.TIME_STOP), AbilityGroup.available(granted));
        var techniques = AbilityGroup.TIME_STOP.choices(granted);
        assertEquals(LaunchMode.values().length, techniques.size());
        assertTrue(techniques.stream().allMatch(c -> c.ability() == RangiAbility.LAUNCH));
        assertFalse(AbilityGroup.validChoice(granted, RangiAbility.PERSISTENCE.ordinal(), 0));
        assertTrue(AbilityGroup.SPACE.choices(granted).isEmpty());
        assertTrue(AbilityGroup.available(0).isEmpty());
    }
    @Test void everyUnlockAndTechniqueCanBeSelectedAndInvalidRequestsAreRejected() {
        int all = mask(RangiAbility.values());
        for (var group : AbilityGroup.values()) for (var choice : group.choices(all)) {
            assertTrue(AbilityGroup.validChoice(all, choice.ability().ordinal(), choice.mode()));
            assertFalse(AbilityGroup.validChoice(all & ~(1 << choice.ability().ordinal()), choice.ability().ordinal(), choice.mode()));
        }
        assertFalse(AbilityGroup.validChoice(all, -1, 0));
        assertFalse(AbilityGroup.validChoice(all, RangiAbility.values().length, 0));
        assertFalse(AbilityGroup.validChoice(all, Integer.MAX_VALUE, 0));
        assertFalse(AbilityGroup.validChoice(all, RangiAbility.LAUNCH.ordinal(), -1));
        assertFalse(AbilityGroup.validChoice(all, RangiAbility.LAUNCH.ordinal(), LaunchMode.values().length));
        assertTrue(AbilityGroup.validChoice(all, RangiAbility.PERSISTENCE.ordinal(), 0));
        assertFalse(AbilityGroup.validChoice(all, RangiAbility.PERSISTENCE.ordinal(), 1));
    }
    @Test void persistenceFollowsTheLastStoppedTimeTechnique() {
        var choices = AbilityGroup.TIME_STOP.choices(mask(RangiAbility.LAUNCH, RangiAbility.PERSISTENCE));
        assertEquals(new AbilityGroup.Choice(RangiAbility.LAUNCH, LaunchMode.BODY_LOCK.ordinal()), choices.get(choices.size()-2));
        assertEquals(new AbilityGroup.Choice(RangiAbility.PERSISTENCE, 0), choices.get(choices.size()-1));
        assertEquals(new AbilityGroup.Choice(RangiAbility.LAUNCH, 0), choices.get(0));
    }
    @Test void returningToAGroupRemembersTheTechniqueButRespectsRevocationAndDisconnect() {
        int all = mask(RangiAbility.values());
        ClientAbilityState.update(state(RangiAbility.PERSISTENCE, all));
        ClientAbilityState.update(state(RangiAbility.HEART, all));
        assertEquals(RangiAbility.PERSISTENCE, ClientAbilityState.preferred(AbilityGroup.TIME_STOP));
        ClientAbilityState.update(state(RangiAbility.HEART, mask(RangiAbility.LAUNCH, RangiAbility.HEART)));
        assertEquals(RangiAbility.LAUNCH, ClientAbilityState.preferred(AbilityGroup.TIME_STOP));
        ClientAbilityState.reset();
        assertTrue(ClientAbilityState.groups().isEmpty());
        ClientAbilityState.update(state(RangiAbility.HEART, all));
        assertEquals(RangiAbility.LAUNCH, ClientAbilityState.preferred(AbilityGroup.TIME_STOP));
    }
    @Test void variantPacketCarriesTheAbilityAndItsModeTogether() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var request = new SelectVariantPacket(RangiAbility.DIVISION.ordinal(), 2);
            request.encode(buffer);
            assertEquals(request, SelectVariantPacket.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
    private static AbilityStatePacket state(RangiAbility selected, int granted) {
        return new AbilityStatePacket(selected.ordinal(), granted, 0, 0, 0, 0, 0, 0, 0, new int[RangiAbility.values().length]);
    }
}
