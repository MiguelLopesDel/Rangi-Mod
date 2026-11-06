package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.LawRule;
import io.github.miguellopesdel.rangi.law.Laws;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server -> client: every Domain of Laws in the player's dimension (replaces the previous list). */
public record LawSyncPacket(List<Laws.Domain> domains) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(domains.size());
        for (Laws.Domain d : domains) {
            buf.writeUUID(d.owner());
            buf.writeVarInt(d.ownerEntity());
            buf.writeResourceKey(d.dimension());
            buf.writeDouble(d.centre().x);
            buf.writeDouble(d.centre().y);
            buf.writeDouble(d.centre().z);
            buf.writeDouble(d.radius());
            buf.writeEnum(d.rule());
        }
    }

    public static LawSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 1024);
        List<Laws.Domain> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Laws.Domain(buf.readUUID(), buf.readVarInt(), buf.readResourceKey(Registries.DIMENSION),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readDouble(), buf.readEnum(LawRule.class)));
        }
        return new LawSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientLaws.accept(this));
    }
}
