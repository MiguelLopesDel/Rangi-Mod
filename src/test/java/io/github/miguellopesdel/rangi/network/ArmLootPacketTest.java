package io.github.miguellopesdel.rangi.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArmLootPacketTest {
    @Test
    void snapshotsPreservePositionsAtLargeWorldCoordinatesAndCanClearCouriers() {
        FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            ArmLootPacket packet=new ArmLootPacket(7,new int[]{15,92},new double[]{29999999.125,72.25,-189.875,-3,2,1});
            packet.encode(buffer);
            ArmLootPacket decoded=ArmLootPacket.decode(buffer);
            assertEquals(packet.owner(),decoded.owner());
            assertArrayEquals(packet.items(),decoded.items());
            assertArrayEquals(packet.positions(),decoded.positions());
            assertEquals(0,buffer.readableBytes());
            buffer.clear();new ArmLootPacket(7,new int[0],new double[0]).encode(buffer);
            assertEquals(0,ArmLootPacket.decode(buffer).items().length);
            assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test
    void malformedSnapshotsCannotAllocateUnboundedCouriersOrPlaceThemAtNan() {
        FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(7);buffer.writeVarInt(Integer.MAX_VALUE);
            assertThrows(IllegalArgumentException.class,()->ArmLootPacket.decode(buffer));
            buffer.clear();buffer.writeVarInt(7);buffer.writeVarInt(1);buffer.writeVarInt(1);
            buffer.writeDouble(Double.NaN);buffer.writeDouble(0);buffer.writeDouble(0);
            assertThrows(IllegalArgumentException.class,()->ArmLootPacket.decode(buffer));
        }finally{buffer.release();}
    }
}
