package io.github.miguellopesdel.rangi.arms;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class PreparedLegionOrderTest {
    @Test void preparedOrderIsConsumedOnlyByItsOwnerAndOnlyOnce() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        Legion.prepareVoiceOrder(a,Legion.Behavior.GUARD.ordinal());
        assertEquals(Legion.Behavior.STILL,Legion.takePreparedOrder(b,Legion.Behavior.STILL));
        assertEquals(Legion.Behavior.GUARD,Legion.takePreparedOrder(a,Legion.Behavior.ATTACK));
        assertEquals(Legion.Behavior.ATTACK,Legion.takePreparedOrder(a,Legion.Behavior.ATTACK));
    }
    @Test void newOrderReplacesThePreparedOneAndInvalidOrdersAreIgnored() {
        UUID owner=UUID.randomUUID();
        Legion.prepareVoiceOrder(owner,Legion.Behavior.GUARD.ordinal());
        Legion.prepareVoiceOrder(owner,Legion.Behavior.ATTACK.ordinal());
        Legion.prepareVoiceOrder(owner,-1);
        assertEquals(Legion.Behavior.ATTACK,Legion.takePreparedOrder(owner,Legion.Behavior.STILL));
    }
}
