package io.github.miguellopesdel.rangi.keep;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerOrdersTest {
    @Test
    void theServersOrderLetsThatCopyGo() {
        ServerOrders.enter();
        ServerOrders.removing(27);
        assertTrue(ServerOrders.given(27));
        assertFalse(ServerOrders.given(28), "only the copy the order names");
        ServerOrders.removed();
        ServerOrders.leave();
        assertFalse(ServerOrders.given(27));
    }

    @Test
    void aRemovalOutsideTheGamesOwnWaysIsNotAnOrder() {
        ServerOrders.removing(27);
        assertFalse(ServerOrders.given(27));
        ServerOrders.removed();
    }

    @Test
    void anotherModNamingTheCopyWithTheEraseNumberIsNotLetThrough() {
        assertFalse(ServerOrders.given(-2147483647));
        assertFalse(ServerOrders.given(Integer.MIN_VALUE));
    }
}
