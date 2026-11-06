package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.limbo.LimboExiles;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Server -> owner: the creatures they have exiled (opens or refreshes the exile screen). */
public record ExileListPacket(List<Entry> entries) {
    public record Entry(UUID id, ResourceLocation type, Component name, float health, float maxHealth, Vec3 pos, boolean home,
                        boolean awake, String fromDim, Vec3 from, long ageTicks) { }

    public static ExileListPacket of(ServerPlayer player, List<LimboExiles.Record> records) {
        ServerLevel limbo = player.server.getLevel(ModWorldgen.LIMBO);
        long now = player.server.overworld().getGameTime();
        List<Entry> out = new ArrayList<>();
        for (LimboExiles.Record r : records) {
            Component name;
            try {
                name = Component.Serializer.fromJson(r.nameJson);
            } catch (RuntimeException e) {
                name = null;
            }
            out.add(new Entry(r.entity, r.type, name == null ? Component.literal(r.type.getPath()) : name, r.health, r.maxHealth, r.pos, r.home,
                    limbo != null && limbo.getEntity(r.entity) != null, r.fromDim, r.from, Math.max(0, now - r.exiledAt)));
        }
        return new ExileListPacket(out);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeCollection(entries, (b, e) -> {
            b.writeUUID(e.id());
            b.writeResourceLocation(e.type());
            b.writeComponent(e.name());
            b.writeFloat(e.health());
            b.writeFloat(e.maxHealth());
            writeVec(b, e.pos());
            b.writeBoolean(e.home());
            b.writeBoolean(e.awake());
            b.writeUtf(e.fromDim());
            writeVec(b, e.from());
            b.writeVarLong(e.ageTicks());
        });
    }

    public static ExileListPacket decode(FriendlyByteBuf buf) {
        return new ExileListPacket(buf.readList(b -> new Entry(b.readUUID(), b.readResourceLocation(), b.readComponent(), b.readFloat(),
                b.readFloat(), readVec(b), b.readBoolean(), b.readBoolean(), b.readUtf(), readVec(b), b.readVarLong())));
    }

    private static void writeVec(FriendlyByteBuf b, Vec3 v) {
        b.writeDouble(v.x);
        b.writeDouble(v.y);
        b.writeDouble(v.z);
    }

    private static Vec3 readVec(FriendlyByteBuf b) {
        return new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ExileScreen.receive(this));
    }
}
