package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.entity.ScanState;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> caster: what the eye currently sees (outlined on the caster's screen). */
public record ScanPacket(int focusId, int[] ids) {
    /** Marks stay a little longer than the scan interval so outlines do not flicker. */
    private static final long HOLD_TICKS = 8;

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(focusId);
        buf.writeVarIntArray(ids);
    }

    public static ScanPacket decode(FriendlyByteBuf buf) {
        return new ScanPacket(buf.readVarInt(), buf.readVarIntArray(256));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (Minecraft.getInstance().level == null) {
                return;
            }
            long now = Minecraft.getInstance().level.getGameTime(), until = now + HOLD_TICKS;
            // (marks that ran out go: else every creature ever scanned stays listed)
            ScanState.SCANNED.values().removeIf(t -> t < now);
            for (int id : ids) {
                ScanState.SCANNED.put(id, until);
            }
            ScanState.focusId = focusId;
        });
    }
}
