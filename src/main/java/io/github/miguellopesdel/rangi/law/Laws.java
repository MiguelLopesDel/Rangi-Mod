package io.github.miguellopesdel.rangi.law;

import io.github.miguellopesdel.rangi.ability.LawRule;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.LawSyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Domains of Laws: spheres where one fundamental rule of the world is rewritten. Each owner
 * has at most one; a domain holds exactly one rule. Every client in the dimension is told
 * about them, so the bubble shows for everyone and rules that act on movement (solid water)
 * are predicted the same on both sides.
 */
public final class Laws {
    public static final double RADIUS = 100.0;

    /** One domain: a fixed sphere and the single rule it rewrites. */
    public record Domain(UUID owner, int ownerEntity, ResourceKey<Level> dimension, Vec3 centre, double radius, LawRule rule) {
        public boolean contains(Vec3 p) {
            return p.distanceToSqr(centre) <= radius * radius;
        }
    }

    /** Server domains by owner. */
    private static final Map<UUID, Domain> DOMAINS = new ConcurrentHashMap<>();
    /** Client side view of the domains in the client's dimension, installed by the client setup. */
    public static volatile java.util.function.Supplier<List<Domain>> clientDomains = List::of;

    private Laws() {
    }

    /** The world's domains (data/rangi_laws.dat): they stay until their owner dissolves them. */
    private static final class Data extends net.minecraft.world.level.saveddata.SavedData {
        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(Data::load, Data::new, "rangi_laws");
        }

        /** The saved copy: what the world comes back with after a restart. */
        final Map<UUID, Domain> saved = new java.util.HashMap<>();

        static Data load(net.minecraft.nbt.CompoundTag tag) {
            Data data = new Data();
            for (var v : tag.getList("domains", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var t = (net.minecraft.nbt.CompoundTag) v;
                ResourceKey<Level> dim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        net.minecraft.resources.ResourceLocation.parse(t.getString("dim")));
                data.saved.put(t.getUUID("owner"), new Domain(t.getUUID("owner"), -1, dim,
                        new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), t.getDouble("r"), LawRule.byId(t.getInt("rule"))));
            }
            return data;
        }

        @Override
        public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag) {
            var list = new net.minecraft.nbt.ListTag();
            for (Domain d : saved.values()) {
                var t = new net.minecraft.nbt.CompoundTag();
                t.putUUID("owner", d.owner());
                t.putString("dim", d.dimension().location().toString());
                t.putDouble("x", d.centre().x);
                t.putDouble("y", d.centre().y);
                t.putDouble("z", d.centre().z);
                t.putDouble("r", d.radius());
                t.putInt("rule", d.rule().ordinal());
                list.add(t);
            }
            tag.put("domains", list);
            return tag;
        }
    }

    /** Server start: the saved domains come back. */
    public static void load(MinecraftServer server) {
        DOMAINS.clear();
        DOMAINS.putAll(Data.get(server).saved);
    }

    private static void changed(MinecraftServer server) {
        Data data = Data.get(server);
        data.saved.clear();
        data.saved.putAll(DOMAINS);
        data.setDirty();
        broadcast(server);
    }

    public static List<Domain> domains(Level level) {
        if (level.isClientSide()) {
            return clientDomains.get();
        }
        List<Domain> out = new ArrayList<>();
        for (Domain d : DOMAINS.values()) {
            if (d.dimension().equals(level.dimension())) {
                out.add(d);
            }
        }
        return out;
    }

    /** The domain whose rule is in force at this point (null if none). */
    public static Domain at(Level level, Vec3 p, LawRule rule) {
        for (Domain d : domains(level)) {
            if (d.rule() == rule && d.contains(p)) {
                return d;
            }
        }
        return null;
    }

    /** Whether a rule binds this entity: it is inside such a domain and is not its owner. */
    public static boolean binds(Entity e, LawRule rule) {
        for (Domain d : domains(e.level())) {
            if (d.rule() == rule && d.contains(e.position()) && !d.owner().equals(e.getUUID())) {
                return true;
            }
        }
        return false;
    }

    /** Whether the entity is the owner of a domain of this rule and stands inside it. */
    public static boolean ownerInside(Entity e, LawRule rule) {
        Domain d = e.level().isClientSide() ? null : DOMAINS.get(e.getUUID());
        if (e.level().isClientSide()) {
            for (Domain c : clientDomains.get()) {
                if (c.owner().equals(e.getUUID())) {
                    d = c;
                }
            }
        }
        return d != null && d.rule() == rule && d.dimension().equals(e.level().dimension()) && d.contains(e.position());
    }

    // ------------------------------------------------------------------ casting

    /** V: open the domain where you stand, or dissolve yours. */
    public static void toggle(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LAW)) {
            player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (DOMAINS.remove(player.getUUID()) != null) {
            player.displayClientMessage(Component.translatable("rangi.message.law_off").withStyle(ChatFormatting.GRAY), true);
            player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_DEACTIVATE,
                    SoundSource.PLAYERS, 1.0F, 0.6F);
            changed(player.server);
            return;
        }
        LawRule rule = RangiPowers.lawRule(player);
        DOMAINS.put(player.getUUID(), new Domain(player.getUUID(), player.getId(), player.level().dimension(),
                player.position(), RADIUS, rule));
        player.displayClientMessage(Component.translatable("rangi.message.law_on", rule.displayName()).withStyle(ChatFormatting.GOLD), true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE,
                SoundSource.PLAYERS, 2.0F, 0.5F);
        changed(player.server);
    }

    /** B: pick the rule (a live domain switches to it: still one rule per domain). */
    public static void cycleRule(ServerPlayer player) {
        LawRule rule = RangiPowers.lawRule(player).next();
        RangiPowers.setLawRule(player, rule);
        Domain d = DOMAINS.get(player.getUUID());
        if (d != null) {
            DOMAINS.put(player.getUUID(), new Domain(d.owner(), player.getId(), d.dimension(), d.centre(), d.radius(), rule));
            changed(player.server);
        }
        player.displayClientMessage(Component.translatable("rangi.message.law_rule", rule.displayName()).withStyle(ChatFormatting.GOLD), true);
    }

    /** Dissolves an owner's domain (tests and admin use; logging out does not). */
    public static void forget(ServerPlayer player) {
        if (DOMAINS.remove(player.getUUID()) != null) {
            changed(player.server);
        }
    }

    public static void clear() {
        DOMAINS.clear();
    }

    // ------------------------------------------------------------------ sync

    public static void broadcast(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            send(p);
        }
    }

    /** Tells one player about the domains in their dimension. */
    public static void send(ServerPlayer player) {
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new LawSyncPacket(domains(player.level())));
    }
}
