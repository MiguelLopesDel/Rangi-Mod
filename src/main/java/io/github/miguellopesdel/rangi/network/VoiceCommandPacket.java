package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.voice.VoiceCommands;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Only final transcripts and a recording lifecycle cross the game connection. */
public record VoiceCommandPacket(int action, long recording, String text, boolean allowExecution) {
    public static final int BEGIN = 0, FINISH = 1, CANCEL = 2;
    public void encode(FriendlyByteBuf b) { b.writeVarInt(action); b.writeLong(recording); b.writeUtf(text, 256); b.writeBoolean(allowExecution); }
    public static VoiceCommandPacket decode(FriendlyByteBuf b) {
        return new VoiceCommandPacket(b.readVarInt(), b.readLong(), b.readUtf(256), b.readBoolean());
    }
    public void handle(Supplier<NetworkEvent.Context> c) {
        var p = c.get().getSender();
        if (p != null) VoiceCommands.handle(p, this);
    }
}
