package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.network.PassageSyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Authority of Passage: a direct opening between two places, ignoring the distance between them.
 * Not a teleport: it stays open, and whatever goes in one mouth comes out of the other keeping its
 * place and momentum (turned to the other mouth). Any entity can use it, players, creatures,
 * items, arrows. Both places must be marked in person. Passages are permanent (saved).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Passages {
    private static final double RANGE = 64.0;
    private static final int COOLDOWN = 10;

    /** One mouth of a passage: on a block face, facing out along the face's normal. */
    public record End(ResourceKey<Level> dimension, Vec3 centre, Direction face) {
        public Vec3 normal() {
            return Vec3.atLowerCornerOf(face.getNormal());
        }

        /** In-plane "up": world up on walls, north on floors and ceilings. */
        public Vec3 up() {
            return face.getAxis() == Direction.Axis.Y ? new Vec3(0, 0, -1) : new Vec3(0, 1, 0);
        }

        public Vec3 right() {
            return up().cross(normal()).normalize();
        }

        public double halfWidth() {
            return face.getAxis() == Direction.Axis.Y ? 0.95 : 0.8;
        }

        public double halfHeight() {
            return face.getAxis() == Direction.Axis.Y ? 0.95 : 1.3;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("dim", dimension.location().toString());
            t.putDouble("x", centre.x);
            t.putDouble("y", centre.y);
            t.putDouble("z", centre.z);
            t.putInt("face", face.ordinal());
            return t;
        }

        static End load(CompoundTag t) {
            return new End(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(t.getString("dim"))),
                    new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), Direction.values()[t.getInt("face") % 6]);
        }
    }

    public record Passage(UUID id, UUID owner, End a, End b) {
    }

    /** The world's passages (overworld data storage: data/rangi_passages.dat). */
    public static final class Data extends SavedData {
        final List<Passage> passages = new ArrayList<>();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(Data::load, Data::new, "rangi_passages");
        }

        static Data load(CompoundTag tag) {
            Data d = new Data();
            for (Tag v : tag.getList("passages", Tag.TAG_COMPOUND)) {
                CompoundTag t = (CompoundTag) v;
                d.passages.add(new Passage(t.getUUID("id"), t.getUUID("owner"), End.load(t.getCompound("a")), End.load(t.getCompound("b"))));
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Passage p : passages) {
                CompoundTag t = new CompoundTag();
                t.putUUID("id", p.id());
                t.putUUID("owner", p.owner());
                t.put("a", p.a().save());
                t.put("b", p.b().save());
                list.add(t);
            }
            tag.put("passages", list);
            return tag;
        }
    }

    /** First mouths marked, waiting for their second one (by owner). */
    private static final Map<UUID, End> PENDING = new HashMap<>();
    private static final Map<UUID, Long> COOLING = new HashMap<>();

    private Passages() {
    }

    /** Where a mouth on this block face goes: centred on the face, a wall mouth raised to body height. */
    static End mouth(Level level, BlockHitResult hit) {
        Direction face = hit.getDirection();
        Vec3 c = Vec3.atCenterOf(hit.getBlockPos()).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.51));
        if (face.getAxis() != Direction.Axis.Y) {
            c = c.add(0, 0.5, 0);
        }
        return new End(level.dimension(), c, face);
    }

    /** V: mark the first mouth, then the second (anywhere you have been: another dimension too). */
    public static void use(ServerPlayer player) {
        BlockHitResult hit = Targeting.block(player, RANGE);
        if (hit == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        End end = mouth(player.level(), hit);
        End first = PENDING.remove(player.getUUID());
        if (first == null) {
            PENDING.put(player.getUUID(), end);
            player.displayClientMessage(Component.translatable("rangi.message.passage_first").withStyle(ChatFormatting.GOLD), true);
            player.serverLevel().playSound(null, end.centre().x, end.centre().y, end.centre().z, SoundEvents.AMETHYST_BLOCK_RESONATE,
                    SoundSource.PLAYERS, 1.0F, 0.8F);
            return;
        }
        if (first.dimension().equals(end.dimension()) && first.centre().distanceToSqr(end.centre()) < 4) {
            PENDING.put(player.getUUID(), first);
            return; // the same spot twice
        }
        Data data = Data.get(player.server);
        data.passages.add(new Passage(UUID.randomUUID(), player.getUUID(), first, end));
        data.setDirty();
        player.displayClientMessage(Component.translatable("rangi.message.passage_open").withStyle(ChatFormatting.GOLD), true);
        player.serverLevel().playSound(null, end.centre().x, end.centre().y, end.centre().z, SoundEvents.END_PORTAL_SPAWN,
                SoundSource.PLAYERS, 0.6F, 1.6F);
        broadcast(player.server);
    }

    /** R: close the passage whose mouth you aim at (yours), or forget a half-marked one. */
    public static void close(ServerPlayer player) {
        if (PENDING.remove(player.getUUID()) != null) {
            player.displayClientMessage(Component.translatable("rangi.message.passage_cancel").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Vec3 aim = Targeting.point(player, RANGE);
        Data data = Data.get(player.server);
        Passage best = null;
        double bestDist = 36;
        for (Passage p : data.passages) {
            if (!p.owner().equals(player.getUUID())) {
                continue;
            }
            for (End e : List.of(p.a(), p.b())) {
                double d = e.dimension().equals(player.level().dimension()) ? e.centre().distanceToSqr(aim) : Double.MAX_VALUE;
                if (d < bestDist) {
                    bestDist = d;
                    best = p;
                }
            }
        }
        if (best != null) {
            data.passages.remove(best);
            data.setDirty();
            broadcast(player.server);
            player.displayClientMessage(Component.translatable("rangi.message.passage_closed").withStyle(ChatFormatting.GRAY), true);
        }
    }

    // ------------------------------------------------------------------ going through

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        COOLING.values().removeIf(t -> t < now);
        for (Passage p : List.copyOf(Data.get(server).passages)) {
            through(server, p.a(), p.b(), now);
            through(server, p.b(), p.a(), now);
        }
    }

    private static void through(MinecraftServer server, End in, End out, long now) {
        ServerLevel level = server.getLevel(in.dimension());
        ServerLevel target = server.getLevel(out.dimension());
        if (level == null || target == null) {
            return;
        }
        Vec3 n = in.normal(), r = in.right(), u = in.up();
        AABB area = new AABB(in.centre(), in.centre()).inflate(2.5);
        for (Entity e : level.getEntities((Entity) null, area, e -> e.isAlive() && !e.isSpectator() && !e.isPassenger()
                && !COOLING.containsKey(e.getUUID()))) {
            Vec3 c = e.getBoundingBox().getCenter().subtract(in.centre());
            double dn = c.dot(n), du = c.dot(r), dv = c.dot(u);
            double depth = in.face().getAxis() == Direction.Axis.Y ? e.getBbHeight() / 2 : e.getBbWidth() / 2;
            double ex = du / in.halfWidth(), ey = dv / in.halfHeight();
            if (dn < -0.4 || dn > depth + 0.2 || ex * ex + ey * ey > 1.0 || motion(e).dot(n) > 0.05) {
                continue;
            }
            send(e, target, in, out, du, dv, now);
        }
    }

    /** Out of the other mouth: same place across it, momentum turned to face out of it. */
    private static void send(Entity e, ServerLevel target, End in, End out, double du, double dv, long now) {
        Vec3 v = motion(e);
        double vn = v.dot(in.normal()), vr = v.dot(in.right()), vu = v.dot(in.up());
        Vec3 nOut = out.normal(), rOut = out.right(), uOut = out.up();
        // walking in through one side comes out the other way round: right becomes left
        Vec3 velocity = nOut.scale(Math.max(0.1, -vn)).add(rOut.scale(-vr)).add(uOut.scale(vu));
        double depth = out.face().getAxis() == Direction.Axis.Y ? e.getBbHeight() / 2 : e.getBbWidth() / 2;
        Vec3 centre = out.centre().add(nOut.scale(depth + 0.15)).add(rOut.scale(-du)).add(uOut.scale(dv));
        Vec3 feet = centre.subtract(0, e.getBbHeight() / 2, 0);
        float yaw = e.getYRot();
        if (in.face().getAxis() != Direction.Axis.Y && out.face().getAxis() != Direction.Axis.Y) {
            yaw += (float) (yawOf(nOut) - yawOf(in.normal().scale(-1)));
        } else if (out.face().getAxis() != Direction.Axis.Y) {
            yaw = (float) yawOf(nOut);
        }
        COOLING.put(e.getUUID(), now + COOLDOWN);
        if (e instanceof ServerPlayer player) {
            if (target != player.level()) {
                player.teleportTo(target, feet.x, feet.y, feet.z, yaw, player.getXRot());
            } else {
                player.connection.teleport(feet.x, feet.y, feet.z, yaw, player.getXRot());
            }
            player.setDeltaMovement(velocity);
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
            player.fallDistance = 0.0F;
        } else if (target != e.level()) {
            e.teleportTo(target, feet.x, feet.y, feet.z, Set.of(), yaw, e.getXRot());
        } else {
            e.moveTo(feet.x, feet.y, feet.z, yaw, e.getXRot());
            e.setYHeadRot(yaw);
            e.setDeltaMovement(velocity);
            e.hurtMarked = true;
        }
        target.playSound(null, feet.x, feet.y, feet.z, SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.NEUTRAL, 0.4F, 1.4F);
    }

    /** Players move on their own client: their real motion is how far they went since last tick. */
    private static Vec3 motion(Entity e) {
        return e instanceof ServerPlayer ? e.position().subtract(e.xo, e.yo, e.zo) : e.getDeltaMovement();
    }

    private static double yawOf(Vec3 v) {
        return Math.toDegrees(Math.atan2(-v.x, v.z));
    }

    // ------------------------------------------------------------------ everyone sees them

    public static void broadcast(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            send(p);
        }
    }

    static void send(ServerPlayer player) {
        List<End> ends = new ArrayList<>();
        for (Passage p : Data.get(player.server).passages) {
            for (End e : List.of(p.a(), p.b())) {
                if (e.dimension().equals(player.level().dimension())) {
                    ends.add(e);
                }
            }
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PassageSyncPacket(ends));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p);
        }
    }
}
