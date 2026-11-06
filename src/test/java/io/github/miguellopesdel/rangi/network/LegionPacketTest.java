package io.github.miguellopesdel.rangi.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegionPacketTest {
    @Test
    void captiveIdsSurviveTheWireIncludingEmptyHands() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            LegionPacket original = new LegionPacket(42, true, 0, 1, new Vec3(1, 2, 3),
                    new float[]{0, 1, 2, 3, 4, 5, 3}, new int[]{19, -1, 71});
            original.encode(buffer);
            LegionPacket decoded = LegionPacket.decode(buffer);
            assertArrayEquals(original.captives(), decoded.captives());
            assertArrayEquals(original.arms(), decoded.arms());
            assertEquals(original.anchor(), decoded.anchor());
            assertEquals(0, buffer.readableBytes());
            buffer.clear();
            LegionPacket.gone(42).encode(buffer);
            assertFalse(LegionPacket.decode(buffer).present());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
