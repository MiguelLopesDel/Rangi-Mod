package io.github.miguellopesdel.rangi.network;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UprootMountainPacketTest {
    @Test
    void aMountainsColumnsComeThroughWholeAndSmall() {
        BlockPos at = new BlockPos(-2600, 120, 840);
        int n = 0;
        int[] columns = new int[361 * 361 * 4];
        for (int x = -180; x <= 180; x++)
            for (int z = -180; z <= 180; z++) {
                if (x * x + z * z > 180 * 180) continue;
                columns[n++] = at.getX() + x;
                columns[n++] = at.getZ() + z;
                columns[n++] = -62;
                columns[n++] = 64 + (int) (130 * (1 - Math.hypot(x, z) / 181));
            }
        columns = java.util.Arrays.copyOf(columns, n);
        byte[] packed = UprootMountainPacket.pack(at, columns);
        assertArrayEquals(columns, UprootMountainPacket.unpack(at, n / 4, packed));
        // well under what one packet may carry (a mountain this wide is some hundred thousand columns)
        assertTrue(packed.length < 512 * 1024, "too big to send: " + packed.length);
        System.out.println(n / 4 + " columns in " + packed.length + " bytes");
    }
}
