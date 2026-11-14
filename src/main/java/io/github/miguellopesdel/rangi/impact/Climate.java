package io.github.miguellopesdel.rangi.impact;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.ClimatePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * The dust a great impact throws into the sky, spreading over the land about it and darkening it for days,
 * clearing slowly. Where and when each struck is kept with the world, and told to the clients there (each works
 * out for itself how dark it is where it is).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Climate extends SavedData {
    private static final String NAME = "rangi_impact_climate";

    /** One strike's dust: where, with how much energy, and the tick it struck. */
    public record Spot(ResourceKey<Level> level, double x, double z, double energy, long start) {
        long until() {
            return start + (long) (ImpactPhysics.climateDays(energy) * 24000);
        }
    }

    private final List<Spot> spots = new ArrayList<>();

    public static Climate get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Climate::load, Climate::new, NAME);
    }

    /** A great strike's dust thrown up there. */
    public static void add(ServerLevel level, Vec3 at, double energy) {
        Climate c = get(level.getServer());
        c.spots.add(new Spot(level.dimension(), at.x, at.z, energy, level.getGameTime()));
        c.setDirty();
        tell(level);
    }

    /** Every client in a world told of the dust over it. */
    static void tell(ServerLevel level) {
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), packet(level));
    }

    private static ClimatePacket packet(ServerLevel level) {
        List<Spot> here = new ArrayList<>();
        for (Spot s : get(level.getServer()).spots) if (s.level() == level.dimension()) here.add(s);
        return ClimatePacket.of(here);
    }

    private static void tell(ServerPlayer player) {
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet(player.serverLevel()));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) tell(p);
    }

    /** Back from death (in another world, often): the sky there told again, as on arriving any other way. */
    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) tell(p);
    }

    @SubscribeEvent
    public static void travelled(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) tell(p);
    }

    /** Now and then, the dust long cleared forgotten. */
    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || level.getGameTime() % 1200 != 0) return;
        Climate c = get(level.getServer());
        if (c.spots.removeIf(s -> s.level() == level.dimension() && level.getGameTime() > s.until())) {
            c.setDirty();
            tell(level);
        }
    }

    private static Climate load(CompoundTag tag) {
        Climate c = new Climate();
        for (Tag t : tag.getList("spots", Tag.TAG_COMPOUND)) {
            CompoundTag s = (CompoundTag) t;
            ResourceLocation dim = ResourceLocation.tryParse(s.getString("level"));
            if (dim == null) continue;
            c.spots.add(new Spot(ResourceKey.create(Registries.DIMENSION, dim), s.getDouble("x"), s.getDouble("z"), s.getDouble("energy"), s.getLong("start")));
        }
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Spot s : spots) {
            CompoundTag t = new CompoundTag();
            t.putString("level", s.level().location().toString());
            t.putDouble("x", s.x());
            t.putDouble("z", s.z());
            t.putDouble("energy", s.energy());
            t.putLong("start", s.start());
            list.add(t);
        }
        tag.put("spots", list);
        return tag;
    }
}
