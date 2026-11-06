package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.limbo.LimboManagement;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Bounded requests only: ownership, coordinates and file IDs are checked by the server. */
public record LimboActionPacket(Action action,String text,String id,BlockPos a,BlockPos b,int page,boolean flag,boolean other) {
    public enum Action { OPEN, REFRESH, TELEPORT, ENTITY, ISLAND, HOME, CORNER_A, CORNER_B, CAPTURE, CAPTURE_MAIN,
        REBUILD_MAIN, RESTORE, PASTE, PROTECT, PERMISSIONS, DEFINE_MAIN, DELETE, CANCEL }
    public static LimboActionPacket simple(Action action){return new LimboActionPacket(action,"","",BlockPos.ZERO,BlockPos.ZERO,0,false,false);}
    public void encode(FriendlyByteBuf buf){buf.writeEnum(action);buf.writeUtf(text,64);buf.writeUtf(id,64);buf.writeBlockPos(a);buf.writeBlockPos(b);buf.writeInt(page);buf.writeBoolean(flag);buf.writeBoolean(other);}
    public static LimboActionPacket decode(FriendlyByteBuf buf){return new LimboActionPacket(buf.readEnum(Action.class),buf.readUtf(64),buf.readUtf(64),buf.readBlockPos(),buf.readBlockPos(),buf.readInt(),buf.readBoolean(),buf.readBoolean());}
    public void handle(Supplier<NetworkEvent.Context> context){var player=context.get().getSender();if(player!=null)LimboManagement.handle(player,this);}
}
