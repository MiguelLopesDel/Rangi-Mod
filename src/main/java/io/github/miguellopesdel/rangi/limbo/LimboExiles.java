package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.ExileListPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Every creature anyone has exiled, remembered by the world: whose exile it is, where it was
 * taken from and where it was last seen in the Limbo. Unlike walking the loaded entities, this
 * finds them all, even those standing in chunks nobody is near. Asking for one that is not
 * loaded loads its ground for a moment and waits for it to wake.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LimboExiles extends SavedData {
    private static final String NAME = "rangi_limbo_exiles";
    /** A creature asked for in an unloaded chunk is waited for this long before giving up. */
    private static final int WAKE_TICKS = 200;

    /** One exile as remembered. */
    public static final class Record {
        public final UUID entity;
        public final UUID owner;
        public ResourceLocation type;
        public String nameJson;
        public Vec3 pos;
        public float health, maxHealth;
        public boolean home;
        public final String fromDim;
        public final Vec3 from;
        public final long exiledAt;

        Record(UUID entity, UUID owner, ResourceLocation type, String nameJson, Vec3 pos, float health, float maxHealth,
               boolean home, String fromDim, Vec3 from, long exiledAt) {
            this.entity = entity;
            this.owner = owner;
            this.type = type;
            this.nameJson = nameJson;
            this.pos = pos;
            this.health = health;
            this.maxHealth = maxHealth;
            this.home = home;
            this.fromDim = fromDim;
            this.from = from;
            this.exiledAt = exiledAt;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("entity", entity);
            t.putUUID("owner", owner);
            t.putString("type", type.toString());
            t.putString("name", nameJson);
            putVec(t, "pos", pos);
            t.putFloat("health", health);
            t.putFloat("maxHealth", maxHealth);
            t.putBoolean("home", home);
            t.putString("fromDim", fromDim);
            putVec(t, "from", from);
            t.putLong("at", exiledAt);
            return t;
        }

        static Record load(CompoundTag t) {
            return new Record(t.getUUID("entity"), t.getUUID("owner"), new ResourceLocation(t.getString("type")), t.getString("name"),
                    vec(t, "pos"), t.getFloat("health"), t.getFloat("maxHealth"), t.getBoolean("home"), t.getString("fromDim"),
                    vec(t, "from"), t.getLong("at"));
        }

        /** Takes what the living creature shows now. */
        void see(Entity e) {
            pos = e.position();
            nameJson = Component.Serializer.toJson(e.getDisplayName());
            if (e instanceof LivingEntity l) {
                health = l.getHealth();
                maxHealth = l.getMaxHealth();
            }
        }
    }

    private final Map<UUID, Record> records = new LinkedHashMap<>();

    public static LimboExiles get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(LimboExiles::load, LimboExiles::new, NAME);
    }

    private LimboExiles() {
    }

    private static LimboExiles load(CompoundTag tag) {
        LimboExiles data = new LimboExiles();
        for (Tag t : tag.getList("exiles", Tag.TAG_COMPOUND)) {
            Record r = Record.load((CompoundTag) t);
            data.records.put(r.entity, r);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        records.values().forEach(r -> list.add(r.save()));
        tag.put("exiles", list);
        return tag;
    }

    // ------------------------------------------------------------------ remembering

    /** Called when a creature arrives in exile. */
    public static void remember(ServerPlayer owner, Entity arrived, boolean home, String fromDim, Vec3 from) {
        LimboExiles data = get(owner.server);
        Record existing = data.records.get(arrived.getUUID());
        Record r = existing != null ? existing : new Record(arrived.getUUID(), owner.getUUID(), EntityType.getKey(arrived.getType()),
                "", arrived.position(), 0, 0, home, fromDim, from, owner.server.overworld().getGameTime());
        r.home = home;
        r.type = EntityType.getKey(arrived.getType());
        r.see(arrived);
        data.records.put(r.entity, r);
        data.setDirty();
    }

    public static void forget(MinecraftServer server, UUID entity) {
        LimboExiles data = get(server);
        if (data.records.remove(entity) != null) data.setDirty();
    }

    /** This owner's exiles, refreshed from the living ones that are loaded; the gone are forgotten. */
    public static List<Record> of(ServerPlayer owner) {
        LimboExiles data = get(owner.server);
        ServerLevel limbo = owner.server.getLevel(ModWorldgen.LIMBO);
        List<Record> out = new ArrayList<>();
        boolean changed = false;
        if (limbo != null) {
            // exiles from before this record existed, standing where they are loaded
            for (Entity e : limbo.getAllEntities()) {
                CompoundTag tag = e.getPersistentData().getCompound(LimboPowers.EXILE_TAG);
                if (!e.isAlive() || data.records.containsKey(e.getUUID()) || !tag.hasUUID("owner") || !tag.getUUID("owner").equals(owner.getUUID())) continue;
                Record r = new Record(e.getUUID(), owner.getUUID(), EntityType.getKey(e.getType()), "", e.position(), 0, 0, false,
                        tag.getString("dim"), new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")), owner.server.overworld().getGameTime());
                r.see(e);
                data.records.put(r.entity, r);
                changed = true;
            }
        }
        for (Iterator<Record> it = data.records.values().iterator(); it.hasNext(); ) {
            Record r = it.next();
            if (!r.owner.equals(owner.getUUID())) continue;
            Entity e = limbo == null ? null : limbo.getEntity(r.entity);
            if (e != null) {
                if (!e.isAlive() || !LimboPowers.exiled(e)) {
                    it.remove();
                    changed = true;
                    continue;
                }
                r.see(e);
                changed = true;
            } else if (elsewhere(owner.server, r.entity)) {
                it.remove(); // it left the Limbo by some other way
                changed = true;
                continue;
            }
            out.add(r);
        }
        if (changed) data.setDirty();
        return out;
    }

    private static boolean elsewhere(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension() == ModWorldgen.LIMBO) continue;
            if (level.getEntity(id) != null) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level && LimboPowers.exiled(event.getEntity())) {
            forget(level.getServer(), event.getEntity().getUUID());
        }
    }

    // ------------------------------------------------------------------ the screen

    public static void sendList(ServerPlayer player) {
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), ExileListPacket.of(player, of(player)));
    }

    /** Takes you into the Limbo beside one of your exiles. */
    public static void visit(ServerPlayer player, UUID id) {
        Record r = mine(player, id);
        ServerLevel limbo = player.server.getLevel(ModWorldgen.LIMBO);
        if (r == null || limbo == null) return;
        Entity e = limbo.getEntity(id);
        Vec3 at = e != null ? e.position() : r.pos;
        limbo.getChunk((int) Math.floor(at.x) >> 4, (int) Math.floor(at.z) >> 4);
        Vec3 beside = at.add(1.5, 0, 0);
        Limbo.enterAt(player, limbo, beside);
        player.displayClientMessage(Component.translatable("rangi.message.exile_visit", name(r)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** Brings one exile out where you are aiming (waiting for it to wake if its ground was not loaded). */
    public static void bring(ServerPlayer player, UUID id) {
        Record r = mine(player, id);
        if (r == null || pending(r.entity)) return;
        PENDING.add(new Pending(player.getUUID(), r.entity, r.pos, LimboPowers.releasePointOf(player),
                player.level().dimension().location().toString(), 0));
    }

    /** Brings every exile of yours out where you are aiming. */
    public static int bringAll(ServerPlayer player) {
        List<Record> mine = of(player);
        Vec3 aim = LimboPowers.releasePointOf(player);
        for (Record r : mine) {
            if (pending(r.entity)) continue;
            PENDING.add(new Pending(player.getUUID(), r.entity, r.pos, aim, player.level().dimension().location().toString(), 0));
        }
        return mine.size();
    }

    /**
     * Whether an exile is on its way out already (asked twice, it would be looked for again once it had left, and
     * its keeper told it was lost).
     */
    private static boolean pending(UUID entity) {
        for (Pending p : PENDING) if (p.entity().equals(entity)) return true;
        return false;
    }

    private static Record mine(ServerPlayer player, UUID id) {
        Record r = get(player.server).records.get(id);
        return r != null && r.owner.equals(player.getUUID()) ? r : null;
    }

    static Component name(Record r) {
        try {
            Component c = Component.Serializer.fromJson(r.nameJson);
            if (c != null) return c;
        } catch (RuntimeException ignored) {
            // fall back to the type's name
        }
        EntityType<?> type = EntityType.byString(r.type.toString()).orElse(null);
        return type != null ? type.getDescription() : Component.literal(r.type.toString());
    }

    // ------------------------------------------------------------------ waking and bringing back

    private record Pending(UUID owner, UUID entity, Vec3 lastSeen, Vec3 aim, String dimension, int waited) { }

    private static final List<Pending> PENDING = new ArrayList<>();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        ServerLevel limbo = server == null ? null : server.getLevel(ModWorldgen.LIMBO);
        if (limbo == null) {
            PENDING.clear();
            return;
        }
        List<Pending> retry = new ArrayList<>();
        for (Pending p : List.copyOf(PENDING)) {
            PENDING.remove(p);
            ServerPlayer owner = server.getPlayerList().getPlayer(p.owner());
            Entity e = limbo.getEntity(p.entity());
            if (e == null) {
                if (p.waited() >= WAKE_TICKS) {
                    if (owner != null) owner.displayClientMessage(Component.translatable("rangi.message.exile_lost").withStyle(ChatFormatting.GRAY), true);
                    continue;
                }
                if (p.waited() == 0) {
                    // wake its ground for a while; its creatures load a little after the chunk
                    ChunkPos chunk = new ChunkPos((int) Math.floor(p.lastSeen().x) >> 4, (int) Math.floor(p.lastSeen().z) >> 4);
                    limbo.getChunkSource().addRegionTicket(TicketType.PORTAL, chunk, 3, net.minecraft.core.BlockPos.containing(p.lastSeen()));
                }
                retry.add(new Pending(p.owner(), p.entity(), p.lastSeen(), p.aim(), p.dimension(), p.waited() + 1));
                continue;
            }
            ServerLevel to = server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    new ResourceLocation(p.dimension())));
            if (to == null) continue;
            e.getPersistentData().remove(LimboPowers.EXILE_TAG);
            Vec3 at = LimboPowers.freeSpotFor(to, e, p.aim());
            if (Limbo.carry(e, to, at, e.getYRot(), e.getXRot()) != null) {
                forget(server, p.entity());
                to.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 1, at.z, 40, 0.6, 0.8, 0.6, 0.2);
                to.playSound(null, at.x, at.y, at.z, SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), SoundSource.PLAYERS, 1.0F, 0.8F);
            }
        }
        PENDING.addAll(retry);
    }

    // ------------------------------------------------------------------ helpers

    private static void putVec(CompoundTag t, String key, Vec3 v) {
        t.putDouble(key + "X", v.x);
        t.putDouble(key + "Y", v.y);
        t.putDouble(key + "Z", v.z);
    }

    private static Vec3 vec(CompoundTag t, String key) {
        return new Vec3(t.getDouble(key + "X"), t.getDouble(key + "Y"), t.getDouble(key + "Z"));
    }

    /** The world closing: nothing of this one carries into the next opened (what waits to be brought is dropped with the world). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        PENDING.clear();
    }
}
