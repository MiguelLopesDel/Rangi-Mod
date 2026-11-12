package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import java.util.function.Supplier;

public record VoiceResultPacket(long recording, String key, String detail, int scope) {
    public void encode(FriendlyByteBuf b) { b.writeLong(recording); b.writeUtf(key, 80); b.writeUtf(detail, 512); b.writeInt(scope); }
    public static VoiceResultPacket decode(FriendlyByteBuf b) { return new VoiceResultPacket(b.readLong(), b.readUtf(80), b.readUtf(512), b.readInt()); }
    public void handle(Supplier<NetworkEvent.Context> c) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.voice.ClientVoice.result(this));
    }
}
