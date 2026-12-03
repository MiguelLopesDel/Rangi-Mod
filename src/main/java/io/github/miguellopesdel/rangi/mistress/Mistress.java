package io.github.miguellopesdel.rangi.mistress;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Holders;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * The one who truly owns the arms: there is exactly one of her in a world, kept here. Only the arms' own bearer calls
 * her; the Rangi, only while nobody bears the arms on their own and the world's rule allows it. No command and no
 * egg brings her: whatever puts her in the world without passing through here is turned away, and if her body is
 * ever gone while she is called, she is simply there again beside her owner.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Mistress extends SavedData {
    private static final String NAME = "rangi_mistress";
    public static final GameRules.Key<GameRules.BooleanValue> SERVES_RANGI =
            GameRules.register("rangiMistressServesRangi", GameRules.Category.MISC, GameRules.BooleanValue.create(true));
    /** How far from her owner she may be before she simply steps back beside them. */

    private UUID body;
    private UUID owner;
    private boolean called;
    private MistressMode mode = MistressMode.DEFENSIVE;
    /** What she holds against whom (kept with her, not her body: she remembers across worlds' reloads and her returns). */
    final java.util.Map<UUID, Grudge> grudges = new java.util.HashMap<>();
    /** Out in her lands, uncalled (see mistress.wild): her one body is then there, before the player she came to. */
    private boolean wild;
    private UUID wildFor;
    /** The one she chose in her vale: from then on she never appears there, and only their call brings her. */
    private UUID bondedTo;
    /** What she makes of each player she has met in her lands (kept with her, like the grudges). */
    public final java.util.Map<UUID, io.github.miguellopesdel.rangi.mistress.wild.Regard> regards = new java.util.HashMap<>();
    /** What happened in her vale lately, whoever it was with (newest last), for her to know at every meeting. */
    public final java.util.Deque<News> news = new java.util.ArrayDeque<>();
    public static final int NEWS = 12;

    public record News(long at, String what) {
    }

    /** Something happened in her vale she will remember for others too. */
    public void hear(String what, long at) {
        news.addLast(new News(at, what));
        while (news.size() > NEWS) news.removeFirst();
        setDirty();
    }

    /** True only while this class itself takes her body out of the world. */
    private static boolean departing;

    public static Mistress get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Mistress::load, Mistress::new, NAME);
    }

    private static Mistress load(CompoundTag tag) {
        Mistress m = new Mistress();
        if (tag.hasUUID("Body")) m.body = tag.getUUID("Body");
        if (tag.hasUUID("Owner")) m.owner = tag.getUUID("Owner");
        m.called = tag.getBoolean("Called");
        m.mode = MistressMode.byId(tag.getInt("Mode"));
        m.wild = tag.getBoolean("Wild");
        if (tag.hasUUID("WildFor")) m.wildFor = tag.getUUID("WildFor");
        if (tag.hasUUID("BondedTo")) m.bondedTo = tag.getUUID("BondedTo");
        CompoundTag known = tag.getCompound("Regards");
        for (String id : known.getAllKeys()) {
            try {
                m.regards.put(UUID.fromString(id), io.github.miguellopesdel.rangi.mistress.wild.Regard.load(known.getCompound(id)));
            } catch (IllegalArgumentException ignored) {
                // (not a player's id)
            }
        }
        for (net.minecraft.nbt.Tag t : tag.getList("News", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) t;
            m.news.addLast(new News(n.getLong("At"), n.getString("What")));
        }
        CompoundTag held = tag.getCompound("Grudges");
        for (String id : held.getAllKeys()) {
            try {
                m.grudges.put(UUID.fromString(id), Grudge.load(held.getCompound(id)));
            } catch (IllegalArgumentException ignored) {
                // (not one of hers)
            }
        }
        return m;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        if (body != null) tag.putUUID("Body", body);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putBoolean("Called", called);
        tag.putInt("Mode", mode.ordinal());
        net.minecraft.nbt.ListTag told = new net.minecraft.nbt.ListTag();
        for (News n : news) {
            CompoundTag t = new CompoundTag();
            t.putLong("At", n.at());
            t.putString("What", n.what());
            told.add(t);
        }
        tag.put("News", told);
        CompoundTag held = new CompoundTag();
        grudges.forEach((id, g) -> held.put(id.toString(), g.save()));
        tag.put("Grudges", held);
        tag.putBoolean("Wild", wild);
        if (wildFor != null) tag.putUUID("WildFor", wildFor);
        if (bondedTo != null) tag.putUUID("BondedTo", bondedTo);
        CompoundTag known = new CompoundTag();
        regards.forEach((id, r) -> known.put(id.toString(), r.save()));
        tag.put("Regards", known);
        return tag;
    }

    public UUID owner() {
        return called ? owner : null;
    }

    public MistressMode mode() {
        return mode;
    }

    /** Whether she is called by this player and about them now (then her hands take every blow aimed at them). */
    public static boolean guards(ServerPlayer player) {
        Mistress m = get(player.server);
        if (!m.called || !player.getUUID().equals(m.owner)) return false;
        ArmsMistress her = find(player.server, m.body);
        return her != null && her.level() == player.level() && her.distanceToSqr(player) < io.github.miguellopesdel.rangi.arms.Ranges.LEASH * io.github.miguellopesdel.rangi.arms.Ranges.LEASH;
    }

    /** Whether this player may call her now. */
    public static boolean mayCall(ServerPlayer player) {
        if (!RangiPowers.can(player, RangiAbility.ARMS)) return false;
        UUID bearer = Holders.get(player.server).arms();
        if (bearer != null) return bearer.equals(player.getUUID());
        return RangiPowers.full(player) && player.server.getGameRules().getBoolean(SERVES_RANGI);
    }

    /** V on her technique: call her, or send her away. */
    public static void toggle(ServerPlayer player) {
        Mistress m = get(player.server);
        if (!mayCall(player)) {
            player.displayClientMessage(Component.translatable("rangi.mistress.refused"), true);
            return;
        }
        if (m.called && player.getUUID().equals(m.owner)) {
            m.called = false;
            m.setDirty();
            depart(player.server, m);
            player.displayClientMessage(Component.translatable("rangi.mistress.dismissed"), true);
            return;
        }
        m.owner = player.getUUID();
        m.called = true;
        m.wild = false;
        m.wildFor = null;
        m.setDirty();
        depart(player.server, m);
        appear(player, m);
        player.displayClientMessage(Component.translatable("rangi.mistress.called", Component.translatable(m.mode.key())), true);
    }

    /** R on her technique: the next way of behaving. */
    public static void cycleMode(ServerPlayer player) {
        Mistress m = get(player.server);
        if (!m.called || !player.getUUID().equals(m.owner)) {
            player.displayClientMessage(Component.translatable("rangi.mistress.not_yours"), true);
            return;
        }
        m.mode = m.mode.next();
        m.setDirty();
        ArmsMistress her = find(player.server, m.body);
        if (her != null) her.bind(m.owner, m.mode);
        player.displayClientMessage(Component.translatable("rangi.mistress.mode", Component.translatable(m.mode.key())), true);
    }

    /**
     * Whether her body may leave the world for this reason. A client's copy always may: it only mirrors the server, and
     * kept back it would linger there after she is gone.
     */
    public static boolean mayLeave(Entity body, Entity.RemovalReason reason) {
        return body.level().isClientSide || mayLeave(reason);
    }

    /** Whether her body may leave the server's world for this reason: only when unloaded, changing dimension, or sent away from here. */
    public static boolean mayLeave(Entity.RemovalReason reason) {
        return departing || reason == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || reason == Entity.RemovalReason.UNLOADED_WITH_PLAYER || reason == Entity.RemovalReason.CHANGED_DIMENSION;
    }

    /** Her body in the world while she is called, or null. */
    public static ArmsMistress body(MinecraftServer server) {
        Mistress m = get(server);
        return m.called ? find(server, m.body) : null;
    }

    /** Whether someone has called her (and so she is theirs, and never out in her lands). */
    public boolean owns() {
        return called;
    }

    /** Whom she chose in her vale, or null. */
    public UUID bondedTo() {
        return bondedTo;
    }

    /** She chooses this player: she leaves her vale for good (the arms are granted by the caller). */
    public static void bond(MinecraftServer server, UUID player) {
        Mistress m = get(server);
        m.bondedTo = player;
        m.setDirty();
        vanish(server);
    }

    /** Whether she is out in her lands, and before whom. */
    public boolean wild() {
        return wild;
    }

    public UUID wildFor() {
        return wild ? wildFor : null;
    }

    /**
     * A real person at a keyboard, not a body some mod puts in a player's shape (fake players, with no connection to
     * anyone): only people meet her, court her or are blamed for a blow.
     */
    public static boolean person(net.minecraft.world.entity.player.Player p) {
        return p instanceof net.minecraft.server.level.ServerPlayer sp && !(sp instanceof net.minecraftforge.common.util.FakePlayer)
                && sp.connection != null && sp.connection.connection != null && sp.connection.connection.channel() != null;
    }

    /** Everything she holds about this player (her regard and her grudge) is gone, as if they had never met. */
    public void forget(UUID player) {
        regards.remove(player);
        grudges.remove(player);
        setDirty();
    }

    /** Her body out in her lands, or null (also when it lies in a chunk nobody keeps loaded). */
    public static ArmsMistress wildBody(MinecraftServer server) {
        Mistress m = get(server);
        return m.wild ? find(server, m.body) : null;
    }

    /**
     * She comes out in her lands before this player: her one body, ownerless. Never while someone has called her
     * (after the bond she is only theirs). Returns her body, or null.
     */
    public static ArmsMistress manifest(ServerLevel level, double x, double y, double z, float yaw, UUID before) {
        MinecraftServer server = level.getServer();
        Mistress m = get(server);
        if (m.called) return null;
        depart(server, m);
        ArmsMistress her = ModEntities.ARMS_MISTRESS.get().create(level);
        if (her == null) return null;
        her.moveTo(x, y, z, yaw, 0);
        m.body = her.getUUID();
        m.wild = true;
        m.wildFor = before;
        m.setDirty();
        her.bind(null, m.mode);
        level.addFreshEntity(her);
        level.sendParticles(ParticleTypes.SQUID_INK, x, y + 1.2, z, 60, .4, 1, .4, .05);
        level.playSound(null, x, y, z, SoundEvents.WARDEN_EMERGE, SoundSource.NEUTRAL, .7F, 1.6F);
        return her;
    }

    /** She leaves her lands' encounter (if she is out): her body goes, wherever it is. */
    public static void vanish(MinecraftServer server) {
        Mistress m = get(server);
        if (!m.wild) return;
        depart(server, m);
        m.wild = false;
        m.wildFor = null;
        m.body = null;
        m.setDirty();
    }

    private static ArmsMistress find(MinecraftServer server, UUID id) {
        if (id == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof ArmsMistress her && !her.isRemoved()) return her;
        }
        return null;
    }

    private static void depart(MinecraftServer server, Mistress m) {
        ArmsMistress her = find(server, m.body);
        if (her == null) return;
        ((ServerLevel) her.level()).sendParticles(ParticleTypes.SQUID_INK, her.getX(), her.getY() + 1.2, her.getZ(), 40, .4, .8, .4, .04);
        departing = true;
        try {
            her.discard();
        } finally {
            departing = false;
        }
    }

    private static void appear(ServerPlayer owner, Mistress m) {
        ServerLevel level = owner.serverLevel();
        ArmsMistress her = ModEntities.ARMS_MISTRESS.get().create(level);
        if (her == null) return;
        Vec3 behind = owner.position().subtract(Vec3.directionFromRotation(0, owner.getYRot()).scale(2));
        her.moveTo(behind.x, owner.getY(), behind.z, owner.getYRot(), 0);
        if (!level.noCollision(her)) her.moveTo(owner.getX(), owner.getY(), owner.getZ(), owner.getYRot(), 0);
        m.body = her.getUUID();
        m.setDirty();
        her.bind(m.owner, m.mode);
        level.addFreshEntity(her);
        level.sendParticles(ParticleTypes.SQUID_INK, her.getX(), her.getY() + 1.2, her.getZ(), 60, .4, 1, .4, .05);
        level.playSound(null, her.getX(), her.getY(), her.getZ(), SoundEvents.WARDEN_EMERGE, SoundSource.NEUTRAL, .7F, 1.6F);
    }

    @SubscribeEvent
    public static void keep(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 10 != 0) return;
        MinecraftServer server = event.getServer();
        Mistress m = get(server);
        if (!m.called) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(m.owner);
        if (owner == null || !owner.isAlive()) return;
        if (!mayCall(owner)) {
            m.called = false;
            m.setDirty();
            depart(server, m);
            owner.displayClientMessage(Component.translatable("rangi.mistress.left"), true);
            return;
        }
        ArmsMistress her = find(server, m.body);
        if (her != null && her.level() == owner.level() && her.distanceToSqr(owner) < her.leash() * her.leash()) return;
        // gone (however it was done), or left behind: she is beside her owner again
        depart(server, m);
        appear(owner, m);
    }

    /** Whatever brings her into the world must be her own one body, called: a command, an egg or a copy is turned away. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void admit(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof ArmsMistress her)) return;
        if (event.getLevel().isClientSide) {
            // a client's copy only mirrors the server's body
            her.joining();
            return;
        }
        MinecraftServer server = event.getLevel().getServer();
        if (server == null) return;
        Mistress m = get(server);
        ArmsMistress other = find(server, her.getUUID());
        if (!(m.called || m.wild) || !her.getUUID().equals(m.body) || (other != null && other != her)) {
            event.setCanceled(true);
            return;
        }
        her.bind(m.called ? m.owner : null, m.mode);
        her.joining();
    }

    /**
     * Whoever strikes at her owner is remembered by her, and whoever her owner strikes at too (see
     * ArmsMistress.wronged). Heard before any hand parries it: a blow parried was still meant.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void struck(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide || event.getAmount() <= 0) return;
        MinecraftServer server = event.getEntity().getServer();
        if (server == null) return;
        Mistress m = get(server);
        if (!m.called || m.owner == null) return;
        Entity cause = event.getSource().getEntity();
        if (cause == null || cause == event.getEntity()) return;
        boolean atOwner = event.getEntity().getUUID().equals(m.owner), byOwner = cause.getUUID().equals(m.owner);
        if (!atOwner && !byOwner) return;
        ArmsMistress her = find(server, m.body);
        if (her == null) return;
        if (atOwner && cause instanceof net.minecraft.world.entity.LivingEntity attacker) her.wronged(attacker, event.getAmount());
        else if (byOwner) her.ownerStruck(event.getEntity());
    }

    /** She covers her eyes when her owner dies, and bows when they bring a great foe down. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void died(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) return;
        MinecraftServer server = event.getEntity().getServer();
        if (server == null) return;
        Mistress m = get(server);
        if (!m.called || m.owner == null) return;
        Entity cause = event.getSource().getEntity();
        boolean ownerDied = event.getEntity().getUUID().equals(m.owner);
        net.minecraft.world.entity.LivingEntity fallen = event.getEntity();
        boolean greatFoe = cause != null && cause.getUUID().equals(m.owner)
                && (fallen.getType().is(net.minecraftforge.common.Tags.EntityTypes.BOSSES) || fallen.getMaxHealth() >= 150);
        if (!ownerDied && !greatFoe) return;
        ArmsMistress her = find(server, m.body);
        if (her != null) her.react(ownerDied ? ArmsMistress.REACT_COVER : ArmsMistress.REACT_BOW);
    }

    /** Who gave a creature its name, kept on it (the game keeps only the name): what her owner named she spares. */
    public static final String NAMED_BY = "rangi:namedBy";

    /** A player putting a name tag on a creature: who named it is kept on it. */
    @SubscribeEvent
    public static void naming(net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getTarget() instanceof net.minecraft.world.entity.LivingEntity named)
                || named instanceof net.minecraft.world.entity.player.Player) return;
        var stack = event.getItemStack();
        if (stack.is(net.minecraft.world.item.Items.NAME_TAG) && stack.hasCustomHoverName())
            named.getPersistentData().putUUID(NAMED_BY, event.getEntity().getUUID());
    }

    /** She bows when her owner gains a level. */
    @SubscribeEvent
    public static void levelled(net.minecraftforge.event.entity.player.PlayerXpEvent.LevelChange event) {
        if (event.getLevels() <= 0 || !(event.getEntity() instanceof ServerPlayer p)) return;
        Mistress m = get(p.server);
        if (!m.called || !p.getUUID().equals(m.owner)) return;
        ArmsMistress her = find(p.server, m.body);
        if (her != null) her.react(ArmsMistress.REACT_BOW);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void neverDies(LivingDeathEvent event) {
        if (event.getEntity() instanceof ArmsMistress) event.setCanceled(true);
    }

    /** She leaves with her owner, and comes back with them. */
    @SubscribeEvent
    public static void ownerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Mistress m = get(player.server);
        if (m.called && player.getUUID().equals(m.owner)) depart(player.server, m);
    }
}
