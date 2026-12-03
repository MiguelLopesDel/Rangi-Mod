package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.firmament.CraterCarver;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.limbo.Limbo;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionClusterPacket;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The legion: dozens of arms of shadow coming out of tears of dark in the air behind their owner,
 * a great fan of them over the back and above the shoulders, growing until they tower, and doing
 * as they are bid. They hunt and seize every creature near (crushing it, then hurling it away or
 * beating it into the ground); or only watch, striking whatever hostile comes close; or close over
 * their owner in a dome of hands that nothing passes; or tear the world apart; or simply stand.
 *
 * <p>The arms are solid: whatever they pass through breaks, and whatever they hit is struck.
 *
 * <p>Tearing the world apart, each arm does what it would rather: most of them destroy (driving
 * their fists down into pits that go all the way to the bottom of the world, raking ever deeper
 * through the ground, now and then splitting it open in a crater wider than anything else
 * that walks the world); the rest play (pulling up whole buildings and trees, tossing them from
 * hand to hand, setting them down again upside down or turned about or on top of one another, and
 * juggling the creatures they find). Nothing is ever broken where their owner is.
 *
 * <p>The server moves them and does what they do; clients are sent where they are a few times a
 * second and draw them in between.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Legion {
    /** What the legion is bid to do, in the order the bidding goes round. */
    public enum Behavior { ATTACK, GUARD, BARRIER, RAVAGE, STILL, HUNT_ALL, CLOSED, REARGUARD, BEATDOWN }

    /** Whether the legion stands closed round its owner: the open dome (BARRIER) or the shut one (CLOSED). */
    static boolean domed(Host host) {
        return host.behavior == Behavior.BARRIER || host.behavior == Behavior.CLOSED;
    }

    /** Whether the legion hunts as it is bidden: creatures (ATTACK), or anyone at all, players too (HUNT_ALL). */
    static boolean hunting(Host host) {
        return host.behavior == Behavior.ATTACK || host.behavior == Behavior.HUNT_ALL || host.behavior == Behavior.REARGUARD || focusedHunt(host);
    }

    private static boolean focusedHunt(Host host) {
        return host.behavior == Behavior.BEATDOWN && host.wielder instanceof MistressWielder mistress
                && mistress.mistress().owner() == null;
    }

    /** Keeping their owner's back: how far about them they fight, and how near before them still counts. */

    /**
     * Whether a creature is one the arms keeping their owner's back go for: something hostile (or set on them)
     * near, behind them or close to them at all; never one far off, nor anything that leaves them alone.
     */
    static boolean atTheirBack(ArmsWielder w, LivingEntity e) {
        LivingEntity kept = w.guarded();
        boolean relentless = w.relentless(e);
        // (one hard to bring down is reached from wherever the wielder is, gone after it away from the one they keep)
        double d = relentless ? Math.min(Ranges.gap(e, kept.position()), Ranges.gap(e, w.body().position())) : Ranges.gap(e, kept.position());
        double round = w.guardsAllRound(), reach = relentless ? Ranges.PURSUIT : 1;
        if (round > 0) return d <= round * reach && threat(w, e);
        if (d > Ranges.REAR * reach) return false;
        boolean hostile = e instanceof net.minecraft.world.entity.monster.Enemy || e instanceof net.minecraft.world.entity.Mob m && m.getTarget() == kept;
        if (!hostile) return false;
        Vec3 look = kept.getLookAngle().multiply(1, 0, 1), to = e.position().subtract(kept.position()).multiply(1, 0, 1);
        return d <= Ranges.REAR_NEAR || look.lengthSqr() < 1e-6 || to.normalize().dot(look.normalize()) < 0.2;
    }

    /**
     * Whether a creature threatens the one kept, or the wielder: set on either, hostile by nature (a creature that
     * is only hostile when roused, left alone until it is), or marked a foe by the wielder.
     */
    public static boolean threat(ArmsWielder w, LivingEntity e) {
        if (w.marked(e) || w.relentless(e)) return true;
        if (e instanceof net.minecraft.world.entity.Mob m && (m.getTarget() == w.guarded() || m.getTarget() == w.body())) return true;
        if (e instanceof net.minecraft.world.entity.NeutralMob n && !n.isAngry()) return false;
        return e instanceof net.minecraft.world.entity.monster.Enemy;
    }

    /** How far about the one they keep the arms keeping their back go: REAR, or all round as far as the wielder keeps. */
    static double rear(ArmsWielder w) {
        return Math.max(Ranges.REAR, w.guardsAllRound());
    }

    /** Whether its hunting takes players too. */
    static boolean huntsPlayers(Host host) {
        return host.behavior == Behavior.HUNT_ALL;
    }

    /** What an arm would rather do when the world is to be torn apart: break it, or play with it. */
    enum Temper { DESTROYER, PLAYER }

    /** What an arm is about, tearing the world apart. */
    enum Act { NONE, PUNCH, RAKE, QUAKE, GRAB, MOB, PLANT, STACK }

    /** What an arm would rather do in a fight: seize, strike, or be about the others on its own. */
    enum Trait { GRAPPLER, BRAWLER, SWEEPER }

    static Trait traitOf(int index) {
        return switch (index % 3) {
            case 0 -> Trait.GRAPPLER;
            case 1 -> Trait.BRAWLER;
            default -> Trait.SWEEPER;
        };
    }

    /** An arm's part in the fighting: none yet, on its own, holding the foe, striking it by turns, or waiting for it to be tossed over. */
    enum Duty { NONE, SOLO, HOLD, STRIKE, CATCH, SCREEN }

    /** A crew's fight with one foe. */
    static final class Fight {
        final int target;
        final long since;
        /** How fierce it has grown (0 to 4), the longer the foe lasts. */
        int level;
        Arm holder;
        int timer, grabDelay, passes, turn;
        /** A blow's throw, held back a moment (the foe stopped dead by it first), and for how many ticks yet. */
        Vec3 knock;
        int knockIn;
        long lastStrike;
        /** Where it is driven down to. */
        Vec3 pit = Vec3.ZERO;
        /** Where its holder holds it up (null: before the owner): for all but the first few fights, over where it was seized. */
        Vec3 arena;
        final List<Arm> crew = new ArrayList<>();

        Fight(int target, long since) {
            this.target = target;
            this.since = since;
        }
    }

    /** Two in five arms play; the rest destroy. */
    static Temper temperOf(int index) {
        int k = index % 5;
        return k == 1 || k == 3 ? Temper.PLAYER : Temper.DESTROYER;
    }

    /** How an arm's hand is: open, reaching, holding something, or clenched. */
    /** How a hand is held; the last two only for gestures: waving (upright, palm out) and pointing at something. */
    public enum Grip { OPEN, REACH, HOLD, FIST, SHELL, SEAL, POINT, WAVE, AIM }

    public static final int COUNT = 120;
    /** Floats per arm in a snapshot: its root, its hand, its grip, and where what it holds is drawn. */
    public static final int STRIDE = 10;
    /** Ticks to grow to full size; ticks between the clients being told where the arms are. */
    private static final int GROW = 40, SYNC = 2;
    /** Blocks broken by the arms' own bodies and hands in a tick, all told, and the time it may take. */
    private static final int BREAK_BUDGET = 1600;
    private static final long TIME_BUDGET = 4_000_000L;
    /** Queued cuts (where pits cannot be dug at once): scan limit per tick and queue length. */
    private static final int SCAN_BUDGET = 8192, CUT_QUEUE_LIMIT = 48;
    /** Nothing within this of the owner is ever broken. */
    private static final double SPARE = 5.0;
    /**
     * Pieces of the world lifted: so many blocks at most in one, so many held by the legion at once
     * (each is drawn block by block every frame); so many of a hurled one flying as falling blocks
     * (the rest crumble to dust); and so many falling at once, all told.
     */
    private static final int CLUSTER_MAX = 420, HELD_MAX = 1400, THROWN_PER_PIECE = 8, FALLING_MAX = 48;
    /** How big a giant arm is, as many times a resting one (as clients draw it). */
    private static final double GIANT = 26;
    /** Points along an arm's body, and in its hand, that break what they pass through; how big the hand's are. */
    static final int BODY = 13, PALM = 3, CAPSULES = BODY + PALM + 5 * 3;
    /** Each capsule: one end, the other end, and its radius. */
    static final int CAPSULE = 7;
    /** Pits one legion may have opening at once; ticks between its earthquakes. */
    private static final int PITS_MAX = 6, QUAKE_COOLDOWN = 240;
    /** Ticks a creature struck by an arm is left alone before another arm can strike it. */
    private static final int STRIKE_COOLDOWN = 10;

    static final class Arm {
        final int index;
        final double length;
        final Temper temper;
        final Trait trait;
        Duty duty = Duty.NONE;
        Vec3 root, tip, goal, lastTip;
        Grip grip = Grip.OPEN;
        Entity held;
        int task, timer, cooldown;
        /** What it is after, by id in its world (so a creature leaving the world lets the arm go). */
        int targetId = -1;
        ServerLevel targetLevel;
        Cluster cluster;
        Vec3 sweep = Vec3.ZERO;
        Act act = Act.NONE;
        /** Where it is going to break, lift or set down. */
        Vec3 spot = Vec3.ZERO;
        /** How many times what it plays with has gone from hand to hand. */
        int passes;
        /** Where each of its breaking points last broke through (so a still arm breaks nothing twice). */
        double[] carved = new double[CAPSULES * 6];
        /** In the dome: where its hand lies on the ground, worked out for the dome's middle there. */
        Vec3 restAt, restFor;
        /** This tick's breaking points: x, y, z, radius. */
        double[] shape = new double[CAPSULES * CAPSULE];
        /** Wound into the closed dome (see DomeHands): not to be sent anywhere else while it is. */
        boolean shell;

        Arm(int index, Vec3 root, double length, Temper temper) {
            this.index = index;
            this.root = root;
            this.tip = root;
            this.goal = root;
            this.lastTip = root;
            this.length = length;
            this.temper = temper;
            this.trait = traitOf(index);
            Arrays.fill(carved, Double.NaN);
        }
    }

    /** A piece of the world in an arm's hand: its blocks, where each sits about its middle. */
    public static final class Cluster {
        final int id;
        public final List<BlockState> states = new ArrayList<>();
        public final List<Vec3> offsets = new ArrayList<>();

        Cluster(int id) {
            this.id = id;
        }
    }

    /** Something one playful hand has tossed to another, in the air between them. */
    static final class Flight {
        final Arm from, to;
        final Cluster cluster;
        final Entity entity;
        final Vec3 start, end;
        final double height;
        final int duration, passes;
        int t;
        Vec3 at;

        Flight(Arm from, Arm to, Cluster cluster, Entity entity, Vec3 start, Vec3 end, double height, int duration, int passes) {
            this.from = from;
            this.to = to;
            this.cluster = cluster;
            this.entity = entity;
            this.start = start;
            this.end = end;
            this.height = height;
            this.duration = duration;
            this.passes = passes;
            this.at = start;
        }

        /** Where it is, a fraction of the way: on an arc up and over between the hands. */
        Vec3 position(double u) {
            return start.lerp(end, u).add(0, 4 * height * u * (1 - u), 0);
        }
    }

    static final class Host {
        final ArmsWielder wielder;
        final UUID owner;
        Arm[] arms;
        Behavior behavior = Behavior.STILL; // risen, it waits to be bidden
        Vec3 anchor;
        long born;
        int clusters;
        final List<FallingBlockEntity> thrown = new ArrayList<>();
        final ArrayDeque<RavageCut> cuts = new ArrayDeque<>();
        final List<Flight> flights = new ArrayList<>();
        final List<BooleanSupplier> pits = new ArrayList<>();
        long quakeAt = Long.MIN_VALUE / 2;
        /** Where the playful arms heap what they set on top of one another. */
        Vec3 tower;
        /** When each creature was thrown away from the one the arms keep (by id): they go after it to finish it. */
        final Map<Integer, Long> flung = new HashMap<>();
        /** Blows in a row each creature took no harm from (by id), and until when one that keeps taking none is let be. */
        final Map<Integer, Integer> refused = new HashMap<>();
        final Map<Integer, Long> untouchable = new HashMap<>();
        /** When each creature an arm struck was struck (by id). */
        final Map<Integer, Long> struck = new HashMap<>();
        /** The last heavy blow: where, how heavy, and its number (clients shake the view once for each). */
        Vec3 impactAt = Vec3.ZERO;
        float impactPower;
        int impactSerial;
        /** The crews' fights, by foe. */
        final Map<Integer, Fight> fights = new java.util.LinkedHashMap<>();

        /** A new bidding waits for the bidding to stop before it is obeyed (passing through on the way does nothing). */
        Behavior pending;
        int voiceOrder = -1;
        long pendingAt;
        /**
         * The swelling ball (see Screen): when it began gathering, about where, and when it may swell
         * again; Long.MIN_VALUE: not now.
         */
        long swellAt = Long.MIN_VALUE, swellAgain;
        /** Blows struck at the closed dome, by whoever struck them (more than a few, and the free arms go for them). */
        final Map<Integer, Integer> blows = new HashMap<>();
        Vec3 swellCentre = Vec3.ZERO;
        /** Forced closed over its owner until then (0: not); whether it rose for that alone; what it was doing before. */
        long guardUntil;
        boolean risenToGuard;
        Behavior before = Behavior.ATTACK;
        /** Beating one creature down, all of them at it: which (by id; -1 none), and whether they rose for that alone. */
        int focus = -1;
        boolean risenToBeat;
        /** What the blows on it have come to since they last told (told all together, now and then: see beatDown). */
        float beatPool;
        /**
         * How often each foe (by id) has got away from the arms fighting it (gone too far from them, or out of
         * reach), the last time it did, and those they are furious with for it.
         */
        final Map<Integer, Integer> slips = new HashMap<>();
        final Map<Integer, Long> slipAt = new HashMap<>();
        /** The things shielding a creature near, standing (by id): gone for first, while any stands. */
        List<Integer> crystals = new ArrayList<>();

        /** How many of its arms are out now (all it has, unless it musters fewer: see muster). */
        int muster;

        Host(ArmsWielder w) {
            this(w, w.arms());
        }

        Host(ArmsWielder w, int count) {
            wielder = w;
            owner = w.id();
            muster = Math.max(1, Math.min(count, w.arms()));
            arms = new Arm[muster];
            anchor = w.body().position();
            born = w.level().getGameTime();
            for (int i = 0; i < arms.length; i++) {
                arms[i] = new Arm(i, place(w, i), 14 + 10 * frac(i * 0.618), temperOf(i));
            }
        }
    }

    /** Preserve ongoing fights when a live reload increases the number of arms. */
    static Arm[] expandArms(Arm[] previous, Vec3 anchor) {
        return expandArms(previous, anchor, COUNT, COUNT);
    }

    /** The same, for a legion of {@code total} arms of which {@code count} are out. */
    static Arm[] expandArms(Arm[] previous, Vec3 anchor, int count, int total) {
        if (previous.length >= count) return previous;
        Arm[] expanded = Arrays.copyOf(previous, count);
        for (int i=previous.length;i<count;i++) {
            expanded[i] = new Arm(i, anchor.add(behind(i, total)), 14 + 10 * frac(i * .618), temperOf(i));
        }
        return expanded;
    }

    private static void ensureArms(Host host) { host.arms = expandArms(host.arms, host.anchor, host.muster, host.wielder.arms()); }

    private static final Map<UUID, Host> HOSTS = new HashMap<>();
    private static final Map<UUID, Behavior> PREPARED_ORDERS = new HashMap<>();

    private Legion() {
    }

    // ------------------------------------------------------------------ bidding

    public static boolean active(ServerPlayer player) {
        return HOSTS.containsKey(player.getUUID());
    }

    /** The order the risen legion is under (its ordinal), or -1 if it is not risen. */
    public static int order(ServerPlayer player) {
        Host host = HOSTS.get(player.getUUID());
        return host == null ? -1 : host.behavior.ordinal();
    }

    /** V: the legion rises (or, risen, sinks away). */
    public static void toggle(ServerPlayer player) {
        if (active(player)) {
            dismiss(player);
            return;
        }
        Host host = new Host(new PlayerWielder(player));
        host.behavior = takePreparedOrder(player.getUUID(), host.behavior);
        HOSTS.put(player.getUUID(), host);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 2.0F, 0.6F);
        player.displayClientMessage(Component.translatable("rangi.legion.risen", COUNT,
                Component.translatable("rangi.legion." + host.behavior.name().toLowerCase(java.util.Locale.ROOT))).withStyle(ChatFormatting.DARK_PURPLE), true);
        sync(host.wielder, host);
    }

    /** Whether the legion is forced closed over its owner now. */
    public static boolean guarding(ServerPlayer player) {
        Host host = HOSTS.get(player.getUUID());
        return host != null && host.guardUntil > 0;
    }

    /**
     * The arms come of themselves and close over their owner, at once (already grown), for so
     * long; meanwhile no bidding moves them. After, a legion that stood goes back to what it was
     * doing, and one that rose only for this sinks away.
     */
    public static void guard(ServerPlayer player, int ticks) {
        if (player.getUUID().equals(ticking)) {
            DEFERRED_GUARDS.merge(player.getUUID(), ticks, Math::max);
            return;
        }
        long now = player.level().getGameTime();
        Host host = HOSTS.get(player.getUUID());
        if (host == null) {
            host = new Host(new PlayerWielder(player));
            host.born = now - GROW;
            host.risenToGuard = true;
            host.behavior = Behavior.CLOSED;
            HOSTS.put(player.getUUID(), host);
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 2.0F, 0.8F);
            sync(host.wielder, host);
        } else if (host.guardUntil == 0) {
            host.before = host.behavior;
            host.pending = null;
            obey(host.wielder, host, Behavior.CLOSED);
            host.born = Math.min(host.born, now - GROW);
        }
        host.guardUntil = now + ticks;
    }

    /** Ticks of quiet after the last step of bidding before the legion obeys it. */
    private static final int SETTLE = 15;

    /**
     * B, while it stands: the next thing to bid it. It is obeyed only once the bidding stops for a
     * moment, so stepping through to a far one never sets off the ones in between.
     */
    public static void cycle(ServerPlayer player) {
        Host host = HOSTS.get(player.getUUID());
        if (host == null || host.guardUntil > 0) return;
        host.voiceOrder = -1;
        Behavior from = host.pending != null ? host.pending : host.behavior;
        host.pending = Behavior.values()[(from.ordinal() + 1) % Behavior.values().length];
        host.pendingAt = player.level().getGameTime();
        player.displayClientMessage(Component.translatable("rangi.legion.bidding", name(host.pending)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** A voice selection waits for V instead of using the ordinary automatic settling timer. */
    public static boolean selectVoiceOrder(ServerPlayer player, int order) {
        if (order < 0 || order >= Behavior.values().length || !RangiPowers.can(player, RangiAbility.ARMS)) return false;
        Host h = HOSTS.get(player.getUUID());
        if (h == null) { prepareVoiceOrder(player.getUUID(), order); return true; }
        if (h.guardUntil > 0) return false;
        h.pending = null;
        h.voiceOrder = order;
        return true;
    }

    static void prepareVoiceOrder(UUID owner, int order) {
        if (order >= 0 && order < Behavior.values().length) PREPARED_ORDERS.put(owner, Behavior.values()[order]);
    }

    static Behavior takePreparedOrder(UUID owner, Behavior fallback) {
        Behavior prepared = PREPARED_ORDERS.remove(owner);
        return prepared == null ? fallback : prepared;
    }

    public static boolean executeVoiceOrder(ServerPlayer player) {
        Host h = HOSTS.get(player.getUUID());
        if (h == null || h.voiceOrder < 0) return false;
        int order = h.voiceOrder; h.voiceOrder = -1;
        bid(player, order);
        return true;
    }

    /** From the wheel: that, at once. */
    public static void bid(ServerPlayer player, int order) {
        Host host = HOSTS.get(player.getUUID());
        if (host == null || host.guardUntil > 0 || order < 0 || order >= Behavior.values().length) return;
        host.pending = null;
        host.voiceOrder = -1;
        obey(host.wielder, host, Behavior.values()[order]);
    }

    private static void obey(ArmsWielder w, Host host, Behavior behavior) {
        if (behavior == host.behavior) return;
        letGo(w.level(), host);
        host.behavior = behavior;
        for (Arm arm : host.arms) {
            arm.task = 0;
            arm.cooldown = 0;
            arm.grip = Grip.OPEN;
            arm.act = Act.NONE;
            arm.targetId = -1;
        }
        w.tell(Component.translatable("rangi.legion.bidden", name(behavior)).withStyle(ChatFormatting.DARK_PURPLE));
        sync(w, host);
    }

    private static Component name(Behavior b) {
        return Component.translatable("rangi.legion." + b.name().toLowerCase(java.util.Locale.ROOT));
    }

    public static void dismiss(ServerPlayer player) {
        dismiss(new PlayerWielder(player));
    }

    // ------------------------------------------------------------------ wielders the players' tick does not reach

    /** Whether this wielder's legion is risen. */
    public static boolean risen(ArmsWielder w) {
        return HOSTS.containsKey(w.id());
    }

    /** The wielder bids its legion do that, at once: risen first (all its arms), if it was not. */
    public static void wield(ArmsWielder w, Behavior behavior) {
        wield(w, behavior, w.arms());
    }

    /** The same, rising with only so many of its arms (see muster). */
    public static void wield(ArmsWielder w, Behavior behavior, int count) {
        Host host = HOSTS.get(w.id());
        if (host == null) {
            host = new Host(w, count);
            host.behavior = behavior;
            HOSTS.put(w.id(), host);
            w.level().playSound(null, w.body().blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.HOSTILE, 2.0F, 0.6F);
            sync(w, host);
        } else if (host.guardUntil == 0) {
            host.pending = null;
            obey(w, host, behavior);
        }
    }

    /**
     * How many of its arms are out: as many as are asked for (at least one, at most all it has). More come out at
     * once; fewer go back one at a time, every half second, and only one with nothing in hand and nothing to do.
     */
    public static void muster(ArmsWielder w, int count) {
        Host host = HOSTS.get(w.id());
        if (host == null) return;
        count = Math.max(1, Math.min(count, w.arms()));
        if (count > host.arms.length) {
            Arm[] more = Arrays.copyOf(host.arms, count);
            for (int i = host.arms.length; i < count; i++) more[i] = new Arm(i, place(w, i), 14 + 10 * frac(i * 0.618), temperOf(i));
            host.arms = more;
        } else if (count < host.arms.length && w.level().getGameTime() % 10 == 0 && idle(host, host.arms[host.arms.length - 1])) {
            host.arms = Arrays.copyOf(host.arms, host.arms.length - 1);
        }
        host.muster = host.arms.length;
    }

    /** Whether an arm is about nothing at all: holding nothing, in no fight, no flight and no task. */
    private static boolean idle(Host host, Arm a) {
        if (a.held != null || a.cluster != null || a.duty != Duty.NONE || a.task != 0 || a.shell) return false;
        for (Fight f : host.fights.values()) if (f.holder == a || f.crew.contains(a)) return false;
        for (Flight f : host.flights) if (f.from == a || f.to == a) return false;
        return true;
    }

    /** All the wielder's arms on that one creature, beating it down (risen for it with so many, if they were not out). */
    public static void focus(ArmsWielder w, LivingEntity foe, int count) {
        Host host = HOSTS.get(w.id());
        if (host == null) {
            wield(w, Behavior.BEATDOWN, count);
            host = HOSTS.get(w.id());
            host.risenToBeat = true;
        } else if (host.guardUntil > 0) return;
        if (focusedHunt(host) && host.focus != foe.getId()) letGo(w.level(), host);
        obey(w, host, Behavior.BEATDOWN);
        host.focus = foe.getId();
    }

    /** What its arms are beating down now, if anything. */
    public static int focusOf(ArmsWielder w) {
        Host host = HOSTS.get(w.id());
        return host != null && host.behavior == Behavior.BEATDOWN ? host.focus : -1;
    }

    /** Its legion's tick, called from the wielder's own tick. */
    public static void tickFor(ArmsWielder w) {
        Host host = HOSTS.get(w.id());
        if (host == null) return;
        ensureArms(host);
        if (!w.body().isAlive() || w.body().isRemoved()) {
            dismiss(w);
            return;
        }
        ticking = w.id();
        try {
            tick(host);
        } finally {
            ticking = null;
        }
    }

    /** The legion sinks away, letting go of whatever it holds. */
    public static void dismiss(ArmsWielder w) {
        UUID id = w.id();
        PREPARED_ORDERS.remove(id);
        DOMES.remove(id);
        BLOCKED.remove(id);
        Host host = HOSTS.remove(id);
        if (host == null) return;
        LivingEntity body = w.body();
        letGo(w.level(), host);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> body), LegionPacket.gone(body.getId()));
        w.level().playSound(null, body.blockPosition(), SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 2.0F, 0.7F);
    }

    /** Whatever the arms hold, they let go of (pieces of the world fall where they are, in a hand or in the air). */
    private static void letGo(ServerLevel level, Host host) {
        host.cuts.clear();
        // (one held up to be beaten is let down)
        for (Arm arm : host.arms) if (arm.held != null) arm.held.fallDistance = 0;
        for (Fight f : host.fights.values()) end(f);
        host.fights.clear();
        for (Flight f : host.flights) {
            if (f.entity != null) f.entity.fallDistance = 0;
            if (f.cluster != null && f.from.cluster == f.cluster) smash(level, host, f.from, f.at);
        }
        host.flights.clear();
        for (Arm arm : host.arms) {
            arm.held = null;
            if (arm.cluster != null) smash(level, host, arm, arm.tip);
        }
    }

    // ------------------------------------------------------------------ the shape of it

    /** Compact, evenly distributed emergence points directly behind the owner's back. */
    public static Vec3 behind(int i) { return ArmGeometry.origin(i); }

    /** The same, for a legion of so many arms. */
    public static Vec3 behind(int i, int count) { return ArmGeometry.origin(i, count); }

    /** That place in the world, as its owner stands and faces now. */
    private static Vec3 place(ArmsWielder w, int i) {
        Vec3 fwd = Vec3.directionFromRotation(0, w.body().yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 l = behind(i, w.arms());
        return w.body().position().add(right.scale(l.x)).add(0, l.y, 0).add(fwd.scale(l.z));
    }

    /** A direction for an arm's hand in the dome round its owner: spread evenly over the whole sphere, beneath too. */
    static Vec3 dome(int i, int n) {
        double y = 1 - 2 * (i + 0.5) / n; // from the top all the way round to the bottom
        double r = Math.sqrt(Math.max(0, 1 - y * y)), angle = i * 2.399963229728653;
        return new Vec3(Math.cos(angle) * r, y, Math.sin(angle) * r);
    }

    /**
     * The bend of an arm on its way out (where its curve is drawn toward, a third of the way along), so that
     * many arms going out ahead of one leave the middle of their way of seeing open: every one climbs first,
     * then a quarter go round by the left, a quarter round by the right, a quarter up over in a high arch, a
     * quarter out aslant; each spread a little round its own way besides (by its number), so they flow
     * apart rather than go out in one sheaf. The same on the server (what they break) and on every client (how they are drawn).
     */
    public static Vec3 rise(Vec3 root, Vec3 tip, int index) {
        Vec3 way = tip.subtract(root);
        double reach = Math.max(2, way.length());
        Vec3 dir = way.scale(1 / reach), up = new Vec3(0, 1, 0);
        Vec3 u = up.subtract(dir.scale(up.dot(dir)));
        if (u.lengthSqr() < 1e-6) u = new Vec3(1, 0, 0).subtract(dir.scale(dir.x));
        u = u.normalize();
        Vec3 v = dir.cross(u);
        Vec3 base = root.lerp(tip, 0.35);
        double f = 0.75 + 0.5 * frac(index * 0.754877666);
        // (up first, every way: what climbs out over the head before it goes on stays out of sight; a way under
        // the view always crosses the bottom of it, so none goes that way)
        Vec3 bend = switch (index % 4) {
            case 0 -> v.scale(Math.min(reach * 0.5, 18) * f).add(u.scale(Math.min(reach * 0.5, 12)));   // up and round by one side
            case 1 -> v.scale(-Math.min(reach * 0.5, 18) * f).add(u.scale(Math.min(reach * 0.5, 12)));  // up and round by the other
            case 2 -> u.scale(Math.min(reach * 0.85, 18) * f);                                            // high up over
            default -> u.scale(Math.min(reach * 0.6, 12) * f)                                             // up and out aslant
                    .add(v.scale((index % 8 < 4 ? 1 : -1) * Math.min(reach * 0.4, 10) * f));
        };
        double a = index * 2.399963229728653, spread = Math.min(reach * 0.08, 2.5);
        return base.add(bend).add(u.scale(Math.cos(a) * spread)).add(v.scale(Math.sin(a) * spread));
    }

    /**
     * An arm's solid shape, as clients draw it, in capsules (a length with a thickness): its body
     * along the curve from its tear up and over to its hand, as thick as it is drawn there (thin
     * along the reach, thickest at the wrist); the palm; each finger in its three joints, bent as
     * the hand is (open, reaching, or closed on something); and the thumb. So it breaks, and
     * strikes, just where the shadow touches. Returns how many capsules it wrote.
     */
    static int shape(Vec3 root, Vec3 tip, double scale, double grown, int index, Grip grip, double[] out) {
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 rise = rise(root, tip, index);
        Vec3 along = tip.subtract(rise);
        Vec3 dir = along.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : along.normalize();
        Vec3 c = tip.subtract(dir.scale(Math.min(reach * 0.3, 6)));
        int n = 0;
        double px = 0, py = 0, pz = 0, pr = 0;
        for (int k = 0; k <= BODY; k++) {
            double[] weights = ArmGeometry.collision()[k];
            double w0=weights[0],w1=weights[1],w2=weights[2],w3=weights[3];
            double x = root.x * w0 + rise.x * w1 + c.x * w2 + tip.x * w3;
            double y = root.y * w0 + rise.y * w1 + c.y * w2 + tip.y * w3;
            double z = root.z * w0 + rise.z * w1 + c.z * w2 + tip.z * w3;
            double r = weights[9]*(1+(scale-1)*weights[10])*Math.max(.2,grown)*1.15;
            if (k > 0) n = capsule(out, n, px, py, pz, x, y, z, Math.max(pr, r));
            px = x;
            py = y;
            pz = z;
            pr = r;
        }
        // the hand: the one shape hands have (as clients draw it), in capsules
        Vec3 back = new Vec3(0, 1, 0).subtract(dir.scale(dir.y));
        if (back.lengthSqr() < 1.0E-3) {
            Vec3 fallback = new Vec3(Math.cos(index), 0, Math.sin(index));
            back = fallback.subtract(dir.scale(fallback.dot(dir)));
        }
        back = back.normalize();
        double len=.3*scale,g=Math.max(.2,grown);
        Vec3 x=back.cross(dir).normalize();
        double[][] local=ArmGeometry.hand(grip,index%2==0?1:-1);
        for(double[] q:local) {
            n=capsule(out,n,
                tip.x+len*(x.x*q[0]+back.x*q[1]+dir.x*q[2]),
                tip.y+len*(x.y*q[0]+back.y*q[1]+dir.y*q[2]),
                tip.z+len*(x.z*q[0]+back.z*q[1]+dir.z*q[2]),
                tip.x+len*(x.x*q[3]+back.x*q[4]+dir.x*q[5]),
                tip.y+len*(x.y*q[3]+back.y*q[4]+dir.y*q[5]),
                tip.z+len*(x.z*q[3]+back.z*q[4]+dir.z*q[5]),q[6]*len*g);
        }
        return n;
    }

    /** How thick an arm's body is drawn, a share `s` of the way from its tear to its wrist (its haze a little past that). */
    static double drawnRadius(double s, double scale, double grown) {
        double thick = .016 + .014 * Math.sin(Math.PI * Math.min(1, s * 1.1)) + .006 * s;
        return thick * (1 + (scale - 1) * Math.pow(s, 1.4) * .9) * Math.max(.2, grown) * 1.15;
    }

    private static int capsule(double[] out, int n, double ax, double ay, double az, double bx, double by, double bz, double r) {
        int o = n * CAPSULE;
        out[o] = ax;
        out[o + 1] = ay;
        out[o + 2] = az;
        out[o + 3] = bx;
        out[o + 4] = by;
        out[o + 5] = bz;
        out[o + 6] = r;
        return n + 1;
    }

    /** How far a box (its middle, its half extents) is from a capsule's line, less nothing: 0 if the line passes through it. */
    static double gap(double[] cap, int k, double cx, double cy, double cz, double hx, double hy, double hz) {
        int o = k * CAPSULE;
        double ax = cap[o], ay = cap[o + 1], az = cap[o + 2];
        double ex = cap[o + 3] - ax, ey = cap[o + 4] - ay, ez = cap[o + 5] - az;
        double l2 = ex * ex + ey * ey + ez * ez;
        double t = l2 < 1.0E-9 ? 0 : Mth.clamp(((cx - ax) * ex + (cy - ay) * ey + (cz - az) * ez) / l2, 0, 1);
        double dx = Math.max(0, Math.abs(ax + ex * t - cx) - hx);
        double dy = Math.max(0, Math.abs(ay + ey * t - cy) - hy);
        double dz = Math.max(0, Math.abs(az + ez * t - cz) - hz);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double frac(double x) {
        return x - Math.floor(x);
    }

    /** The ground under a point (its pool of shadow), or a little below its owner if that is far off. */
    private static Vec3 ground(ServerLevel level, Vec3 at, double ownerY) {
        int x = Mth.floor(at.x), z = Mth.floor(at.z);
        if (!level.isLoaded(new BlockPos(x, 0, z))) return new Vec3(at.x, ownerY - 1, at.z);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return Math.abs(y - ownerY) < 16 ? new Vec3(at.x, y - 0.3, at.z) : new Vec3(at.x, ownerY - 1, at.z);
    }

    private static double grown(Host host, long now) {
        return Mth.clamp((now - host.born) / (double) GROW, 0, 1);
    }

    // ------------------------------------------------------------------ the life of it

    /**
     * The owner whose legion is going through its tick now, and guards asked for meanwhile. A deadly blow can
     * reach its owner from inside that tick (a foe struck back with thorns): the legion closing then would empty
     * what the tick is still going through, so it closes as soon as the tick is done instead.
     */
    private static UUID ticking;
    private static final Map<UUID, Integer> DEFERRED_GUARDS = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        ticking = player.getUUID();
        try {
            tickHost(player);
        } finally {
            ticking = null;
        }
        Integer deferred = DEFERRED_GUARDS.remove(player.getUUID());
        if (deferred != null && player.isAlive()) guard(player, deferred);
    }

    private static void tickHost(ServerPlayer player) {
        boolean selected = RangiPowers.selected(player) == RangiAbility.ARMS && RangiPowers.mode(player, RangiAbility.ARMS) == ManifestArms.LEGION;
        if (!selected || !player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) PREPARED_ORDERS.remove(player.getUUID());
        Host host = HOSTS.get(player.getUUID());
        if (host == null) return;
        ensureArms(host);
        if (RangiPowers.selected(player) != RangiAbility.ARMS || RangiPowers.mode(player, RangiAbility.ARMS) != ManifestArms.LEGION) host.voiceOrder = -1;
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            dismiss(host.wielder);
            return;
        }
        tick(host);
    }

    /** A risen legion's tick, whoever wields it. */
    private static void tick(Host host) {
        ArmsWielder w = host.wielder;
        LivingEntity body = w.body();
        ServerLevel level = w.level();
        long now = level.getGameTime();
        host.anchor = host.anchor.lerp(body.position(), 0.3);
        host.thrown.removeIf(Entity::isRemoved);
        host.pits.removeIf(BooleanSupplier::getAsBoolean);
        if (now % 40 == 0) host.struck.values().removeIf(at -> now - at > 40);
        if (now % 40 == 0) host.flung.values().removeIf(at -> now - at > FINISH);
        if (now % 40 == 0) host.untouchable.values().removeIf(until -> now >= until);
        if (host.guardUntil > 0 && now >= host.guardUntil) {
            host.guardUntil = 0;
            if (host.risenToGuard) {
                dismiss(w);
                return;
            }
            obey(w, host, host.before);
        }
        if (host.pending != null && now - host.pendingAt >= SETTLE) {
            Behavior next = host.pending;
            host.pending = null;
            obey(w, host, next);
        }
        LimboProtection.push(body);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            // the budget ends when either the blocks or the time run out
            long deadline = System.nanoTime() + TIME_BUDGET;
            int[] budget = {BREAK_BUDGET};
            // closed into the dome, a third of them; the rest go on with what they were at (if it was hunting,
            // forced closed to save their owner), or keep about it, keeping off whatever comes and going for
            // whatever keeps striking at it
            boolean domed = domed(host);
            boolean huntingOn = hunting(host) || domed && host.guardUntil > 0 && (host.before == Behavior.ATTACK || host.before == Behavior.HUNT_ALL);
            for (Arm arm : host.arms) {
                boolean shell = domed && DomeHands.winds(arm.index);
                if (shell && !arm.shell) {
                    for (Fight f : host.fights.values()) f.crew.remove(arm);
                    if (arm.held != null) arm.held.fallDistance = 0;
                    reset(arm, 0);
                }
                arm.shell = shell;
            }
            if (now % 20 == 0) {
                host.crystals = new ArrayList<>();
                if (hunting(host) && (host.behavior != Behavior.REARGUARD || w.guardsAllRound() > 0) || host.behavior == Behavior.BEATDOWN)
                    for (Entity c : ArmTargets.crystalsAbout(level, body.position())) host.crystals.add(c.getId());
            }
            if (huntingOn) command(level, w, host, now);
            else if (domed) keepOff(level, w, host, now);
            if (host.behavior == Behavior.BEATDOWN && !(level.getEntity(host.focus) instanceof LivingEntity foe && foe.isAlive())) {
                // beaten down (or gone): back to waiting, or away if they rose for it alone
                w.tell(Component.translatable("rangi.legion.beaten").withStyle(ChatFormatting.DARK_PURPLE));
                host.focus = -1;
                if (host.risenToBeat) {
                    dismiss(w);
                    return;
                }
                obey(w, host, Behavior.STILL);
            }
            // the world's blocks, looked up once a tick for whoever fits itself to them
            Contact.Solid[] world = new Contact.Solid[1];
            for (Arm arm : host.arms) {
                // the tears in the air keep behind their owner, turning with the body
                arm.root = place(w, arm.index);
                arm.lastTip = arm.tip;
                switch (host.behavior) {
                    case ATTACK, HUNT_ALL, REARGUARD -> attack(level, w, host, arm, now);
                    case BEATDOWN -> {
                        if (huntingOn) attack(level, w, host, arm, now);
                        else beat(level, w, host, arm, now);
                    }
                    case GUARD -> guard(level, w, host, arm, now);
                    case BARRIER, CLOSED -> {
                        if (arm.shell) barrier(level, w, host, arm, now, world);
                        else {
                            attack(level, w, host, arm, now);
                            // (waiting free arms keep about the dome, outside it)
                            if (arm.duty == Duty.NONE && arm.task == 0 && host.swellAt == Long.MIN_VALUE) arm.goal = outside(w, arm, now);
                        }
                    }
                    case RAVAGE -> ravage(level, w, host, arm, now, budget);
                    default -> arm.goal = rest(w, arm, now, 0.8);
                }
                move(arm);
                if (arm.held != null) hold(arm);
            }
            tellBlows(w, host, now);
            if (host.behavior == Behavior.RAVAGE || hunting(host) || domed) fly(level, host);
            if (!host.cuts.isEmpty()) excavate(level, host, batch, budget, body.position(), deadline);
            double grown = grown(host, now);
            if (domed && grown >= 0.8) {
                boolean shut = host.behavior == Behavior.CLOSED;
                // (nothing comes nearer than the hands of the shut dome; within the open one's, a little)
                double keep = shut ? DomeHands.SHUT + 0.6 : DomeHands.RADIUS - 1;
                DOMES.put(w.id(), new Dome(level.dimension(), domeCentre(w.body()), w.id(), keep, shut));
                shield(level, w);
                if (shut && now % 2 == 0) dry(level, w, keep);
            } else {
                DOMES.remove(w.id());
            }
            // the dome is a shell that keeps out, not a thing that breaks; otherwise the arms are solid
            if (grown > 0.5 && !domed) solid(level, w, host, batch, budget, deadline, grown, now);
        } finally {
            LimboProtection.pop();
        }
        if ((now - host.born) % SYNC == 0) sync(w, host);
        // whatever struck at the dome from outside and was turned aside does not throw its owner about either
        Long blocked = BLOCKED.get(w.id());
        if (blocked != null && now - blocked <= 1) {
            body.hurtMarked = false;
            body.setDeltaMovement(Vec3.ZERO);
        }
    }

    /**
     * At rest: reaching up out of its tear and forward over and round its owner, its hand hanging
     * in the air there (a crown of hands), swaying.
     */
    private static Vec3 rest(ArmsWielder w, Arm arm, long now, double height) {
        Vec3 fwd = Vec3.directionFromRotation(0, w.body().yBodyRot);
        Vec3 right=fwd.cross(new Vec3(0,1,0));
        // round behind and beside their owner, never before them (where they would stand in their way of seeing)
        double angle=Math.PI+frac(arm.index*0.381966011250105)*Math.PI;
        double elevation=.12+.76*frac(arm.index*.618033988749895);
        double radial=Math.sqrt(1-elevation*elevation);
        Vec3 way=right.scale(Math.cos(angle)*radial).add(fwd.scale(Math.sin(angle)*radial)).add(0,elevation*height,0).normalize();
        double distance=5.5+7*frac(arm.index*.754877666246693);
        double sway=Math.sin(now*.03+arm.index*1.7)*.35,nod=Math.cos(now*.021+arm.index)*.3;
        return w.body().position().add(0,1,0).add(way.scale(distance)).add(right.scale(sway)).add(0,nod,0);
    }

    /** The hand goes toward its goal: quickly when reaching or striking, slower otherwise. */
    private static void move(Arm arm) {
        double speed = arm.grip == Grip.REACH ? 2.2 : arm.grip == Grip.FIST ? 3.0 : 1.1;
        Vec3 to = arm.goal.subtract(arm.tip);
        double d = to.length();
        arm.tip = d <= speed ? arm.goal : arm.tip.add(to.scale(speed / d));
    }

    /** What an arm holds is where its hand is, still. */
    private static void hold(Arm arm) {
        Entity e = arm.held;
        if (!e.isAlive() || e.isRemoved()) {
            arm.held = null;
            return;
        }
        Vec3 at = new Vec3(arm.tip.x, arm.tip.y - e.getBbHeight() * 0.5, arm.tip.z);
        Restless.put(e, at);
        e.teleportTo(at.x, at.y, at.z);
        e.setDeltaMovement(Vec3.ZERO);
        e.fallDistance = 0;
        e.hurtMarked = true;
    }

    // ------------------------------------------------------------------ solid arms

    /**
     * The arms are solid, as they are drawn. Each part of an arm that has moved since it last broke
     * through breaks whatever block it touches now (an arm in the open air, as most of one is most of
     * the time, costs only a look at whether its sections hold anything); and every other tick,
     * whatever creature an arm touches is struck aside. (Only a wielder whose arms tear in passing breaks blocks so.)
     */
    private static void solid(ServerLevel level, ArmsWielder w, Host host, TerrainBatch batch, int[] budget,
                              long deadline, double grown, long now) {
        double scale = 1 + (GIANT - 1) * grown;
        Vec3 owner = w.body().position();
        boolean strike = now % 2 == 0, tears = w.tearsInPassing();
        for (Arm arm : host.arms) {
            // (an arm made before its shape had these many parts gets room for them)
            if (arm.shape == null || arm.shape.length != CAPSULES * CAPSULE) arm.shape = new double[CAPSULES * CAPSULE];
            if (arm.carved == null || arm.carved.length != CAPSULES * 6) {
                arm.carved = new double[CAPSULES * 6];
                Arrays.fill(arm.carved, Double.NaN);
            }
            shape(arm.root, arm.tip, scale, grown, arm.index, arm.grip, arm.shape);
            double[] cap = arm.shape, c = arm.carved;
            for (int k = 0; tears && k < CAPSULES; k++) {
                if (budget[0] <= 0 || System.nanoTime() > deadline) break;
                int o = k * CAPSULE, m = k * 6;
                double r = cap[o + 6], step = Math.max(0.25, r * 0.6);
                if (!Double.isNaN(c[m])) {
                    double a = sq(cap[o] - c[m], cap[o + 1] - c[m + 1], cap[o + 2] - c[m + 2]);
                    double b = sq(cap[o + 3] - c[m + 3], cap[o + 4] - c[m + 4], cap[o + 5] - c[m + 5]);
                    if (a < step * step && b < step * step) continue;
                }
                System.arraycopy(cap, o, c, m, 6);
                breakCapsule(level, batch, cap, k, budget, owner);
            }
            if (strike) strike(level, w, host, arm, now);
        }
    }

    private static double sq(double x, double y, double z) {
        return x * x + y * y + z * z;
    }

    /** Breaks every block a capsule touches, as far as the budget goes. */
    private static void breakCapsule(ServerLevel level, TerrainBatch batch, double[] cap, int k, int[] budget, Vec3 owner) {
        int o = k * CAPSULE;
        double r = cap[o + 6];
        int x0 = Mth.floor(Math.min(cap[o], cap[o + 3]) - r), x1 = Mth.floor(Math.max(cap[o], cap[o + 3]) + r);
        int z0 = Mth.floor(Math.min(cap[o + 2], cap[o + 5]) - r), z1 = Mth.floor(Math.max(cap[o + 2], cap[o + 5]) + r);
        int y0 = Math.max(level.getMinBuildHeight(), Mth.floor(Math.min(cap[o + 1], cap[o + 4]) - r));
        int y1 = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(Math.max(cap[o + 1], cap[o + 4]) + r));
        if (y0 > y1 || !anySolid(level, x0, y0, z0, x1, y1, z1)) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int bx = x0; bx <= x1; bx++)
            for (int bz = z0; bz <= z1; bz++)
                for (int by = y0; by <= y1; by++) {
                    if (gap(cap, k, bx + 0.5, by + 0.5, bz + 0.5, 0.5, 0.5, 0.5) > r) continue;
                    pos.set(bx, by, bz);
                    BlockState state = batch.state(pos);
                    if (state.isAir() || !tearable(state, pos, level, owner)) continue;
                    if (batch.remove(pos, state)) {
                        if (batch.particle()) level.sendParticles(ParticleTypes.LARGE_SMOKE, bx + .5, by + .5, bz + .5, 1, .3, .3, .3, .01);
                        if (--budget[0] <= 0) return;
                    }
                }
    }

    /** Whether any section a box touches holds anything but air. */
    private static boolean anySolid(ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++)
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index >= 0 && index < chunk.getSectionsCount() && !chunk.getSection(index).hasOnlyAir()) return true;
                }
            }
        return false;
    }

    /**
     * A creature an arm touches is struck aside, the way the arm was going: hard by a destroying
     * arm, lightly (batted, really) by a playing one. Not what the arm itself is reaching for, nor
     * anything already in a hand or tossed between hands.
     */
    private static void strike(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        double[] cap = arm.shape;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int k = 0; k < CAPSULES; k++) {
            int o = k * CAPSULE;
            double r = cap[o + 6];
            for (int e = 0; e < 2; e++) {
                minX = Math.min(minX, cap[o + e * 3] - r);
                maxX = Math.max(maxX, cap[o + e * 3] + r);
                minY = Math.min(minY, cap[o + e * 3 + 1] - r);
                maxY = Math.max(maxY, cap[o + e * 3 + 1] + r);
                minZ = Math.min(minZ, cap[o + e * 3 + 2] - r);
                maxZ = Math.max(maxZ, cap[o + e * 3 + 2] + r);
            }
        }
        AABB box = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        Vec3 motion = arm.tip.subtract(arm.lastTip);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> isPrey(w, e, huntsPlayers(host)) && !untouchable(host, e, now))) {
            if (e.getId() == arm.targetId || taken(host, e)) continue;
            Long last = host.struck.get(e.getId());
            if (last != null && now - last < STRIKE_COOLDOWN) continue;
            AABB body = e.getBoundingBox();
            Vec3 centre = body.getCenter();
            int hit = -1;
            for (int k = 0; k < CAPSULES && hit < 0; k++) {
                if (gap(cap, k, centre.x, centre.y, centre.z, body.getXsize() * 0.5, body.getYsize() * 0.5, body.getZsize() * 0.5) <= cap[k * CAPSULE + 6]) hit = k;
            }
            if (hit < 0) continue;
            host.struck.put(e.getId(), now);
            int o = hit * CAPSULE;
            Vec3 mid = new Vec3((cap[o] + cap[o + 3]) * 0.5, (cap[o + 1] + cap[o + 4]) * 0.5, (cap[o + 2] + cap[o + 5]) * 0.5);
            Vec3 out = centre.subtract(mid);
            out = out.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : out.normalize();
            boolean hard = arm.temper == Temper.DESTROYER;
            e.invulnerableTime = 0;
            hit(host, w, e, hard ? Math.max(10.0F, e.getMaxHealth() * 0.06F) : 2.0F);
            Vec3 push = out.scale(hard ? 1.6 : 1.0).add(motion.scale(0.5)).add(0, hard ? 0.5 : 0.8, 0);
            e.setDeltaMovement(push);
            e.hurtMarked = true;
            level.playSound(null, e.blockPosition(), hard ? SoundEvents.PLAYER_ATTACK_KNOCKBACK : SoundEvents.SLIME_JUMP,
                    SoundSource.PLAYERS, 1.2F, hard ? 0.6F : 1.2F);
        }
    }

    /** Whether a creature is already in one of this legion's hands, or in the air between two. */
    private static boolean taken(Host host, Entity e) {
        for (Arm a : host.arms) if (a.held == e) return true;
        for (Flight f : host.flights) if (f.entity == e) return true;
        return false;
    }

    // ------------------------------------------------------------------ hunting, together

    /**
     * Hunting, the arms fight together, each as it is. A crew falls on the foe that matters most:
     * one seizes it and holds it up, the others beat it by turns; and the holder, now and then,
     * tosses it to another hand across the way, or beats it into the ground, or drives it down
     * into the depths (and another goes down after it and brings it up again), or flings it off
     * (and the rest go after it, their blows knocking it from one to another). The longer it
     * lasts, the fiercer they grow: more of them join in, they strike harder, faster and together,
     * and what the holder does grows worse. Against a swarm of small things they scatter and take
     * on many at once. Some arms would rather seize, some rather strike, some rather be about the
     * others on their own.
     */
    private static void command(ServerLevel level, ArmsWielder w, Host host, long now) {
        if (!focusedHunt(host)) Screen.command(level, w, host, now);
        // what keeps getting away is held on to, the more so the more it does (and forgiven, slowly)
        if (now % 300 == 0) {
            host.slips.replaceAll((id, n) -> n - 1);
            host.slips.values().removeIf(n -> n <= 0);
        }
        for (Fight f : host.fights.values()) if (level.getEntity(f.target) instanceof LivingEntity foe && foe.isAlive()) slipped(level, host, f, foe, now);
        for (Iterator<Fight> it = host.fights.values().iterator(); it.hasNext(); ) {
            Fight f = it.next();
            Entity foe = level.getEntity(f.target);
            if (foe == null) { // (gone from the world: dead, unloaded, or away elsewhere)
                end(f);
                it.remove();
                continue;
            }
            boolean ours = taken(host, foe);
            // (what is fought is chased however it flees, as far as CHASE; keeping their owner's back, nothing is chased
            // off out of reach of it, but what they threw away themselves, which they go after to finish)
            double far = host.behavior == Behavior.REARGUARD && !flung(host, foe, now) ? rear(w) + Ranges.REAR_SLACK : Ranges.CHASE;
            // (one hard to bring down is kept after further)
            if (foe instanceof LivingEntity hard && w.relentless(hard)) far *= Ranges.PURSUIT;
            // (one the wielder now spares, a fight that is someone else's say, or one no blow harms just now, is let
            // go of at once)
            if (foe instanceof LivingEntity l && (w.spares(l) || untouchable(host, l, now))) {
                for (Arm a : host.arms) if (a.held == foe) a.held = null;
                end(f);
                it.remove();
                continue;
            }
            if (foe instanceof LivingEntity l && l.isAlive() && !ours && Ranges.gap(foe, w.body().position()) > far) slip(level, host, foe, now);
            // (nor is anything held carried off further than that: it is let go there)
            if (ours && Ranges.gap(foe, w.body().position()) > far) for (Arm a : host.arms) if (a.held == foe) a.held = null;
            if (!(foe instanceof LivingEntity l) || !l.isAlive() || Ranges.gap(foe, w.body().position()) > far
                    || ArmTargets.shielded(foe) && !host.crystals.isEmpty()) {
                end(f);
                it.remove();
            }
        }
        for (Arm a : host.arms) {
            if (a.duty != Duty.SOLO && a.duty != Duty.SCREEN) continue;
            LivingEntity t = target(a);
            if (t != null && w.spares(t)) {
                if (a.held == t) a.held = null;
                reset(a, 5);
            } else if (a.duty == Duty.SOLO && a.task == 0 && (t == null || !t.isAlive())) reset(a, 5);
        }
        for (Fight f : host.fights.values()) if (level.getEntity(f.target) instanceof LivingEntity foe) openField(w, host, foe);
        if (now % 10 == 0) assign(level, w, host, now);
        int index = 0;
        for (Fight f : host.fights.values()) {
            f.level = (int) Math.min(4, (now - f.since) / 80);
            Entity foe = level.getEntity(f.target);
            if (foe != null && furious(host, w, foe)) {
                // (furious: as fierce as they get, from the first)
                f.level = 4;
                f.grabDelay = 0;
                if (now % 15 == 0)
                    level.sendParticles(ParticleTypes.ANGRY_VILLAGER, foe.getX(), foe.getY() + foe.getBbHeight() + 0.4, foe.getZ(), 2, 0.4, 0.2, 0.4, 0);
            }
            script(level, w, host, f, index++, now);
        }
    }

    /** Blows in a row a creature may take no harm from before the arms let it be, and for how long (ticks). */
    static final int REFUSALS = 6, LEAVE = 60;

    /**
     * A blow of the arms: struck as ArmLoot strikes, and seen whether it did any harm (the blow taken, and life or
     * its shield of extra life gone down). Whatever takes none blow after blow (a creature that cannot be harmed
     * just now, say) is let be a while, so the arms go about something else instead of beating on it in vain.
     */
    static boolean hit(Host host, ArmsWielder w, LivingEntity foe, float damage) {
        float before = foe.getHealth() + foe.getAbsorptionAmount();
        boolean harmed = ArmLoot.hurt(w, foe, damage) && (!foe.isAlive() || foe.getHealth() + foe.getAbsorptionAmount() < before);
        if (harmed) host.refused.remove(foe.getId());
        // (one they are relentless with is never let be: some take no harm a while between blows that do)
        else if (!(focusedHunt(host) && host.focus == foe.getId()) && !w.relentless(foe) && host.refused.merge(foe.getId(), 1, Integer::sum) >= REFUSALS) {
            host.refused.remove(foe.getId());
            host.untouchable.put(foe.getId(), foe.level().getGameTime() + LEAVE);
        }
        return harmed;
    }

    /** Whether the arms let this creature be just now (see hit). */
    static boolean untouchable(Host host, Entity e, long now) {
        Long until = host.untouchable.get(e.getId());
        return until != null && now < until;
    }

    /** How long after throwing a creature away from the one they keep the arms still go after it to finish it (ticks). */
    static final int FINISH = 200;

    /** Whether the arms threw this away from the one they keep lately (and so go after it, wherever it landed). */
    static boolean flung(Host host, Entity foe, long now) {
        Long at = host.flung.get(foe.getId());
        return at != null && now - at <= FINISH;
    }

    /** How many times something may get away before they are furious with it. */
    static final int FURY = 3;

    static boolean furious(Host host, ArmsWielder w, Entity foe) {
        return host.slips.getOrDefault(foe.getId(), 0) >= FURY || foe instanceof LivingEntity l && w.relentless(l);
    }

    /** Whether a foe has got away from the arms fighting it just now (far from them all, nothing holding it). */
    private static void slipped(ServerLevel level, Host host, Fight f, LivingEntity foe, long now) {
        if (taken(host, foe) || f.crew.isEmpty()) return;
        double nearest = Double.MAX_VALUE;
        for (Arm a : f.crew) nearest = Math.min(nearest, a.tip.distanceTo(foe.getBoundingBox().getCenter()));
        if (nearest > Ranges.SLIP + foe.getBbWidth()) slip(level, host, foe, now);
    }

    /** It got away once more (once in a while at most: a long flight is one getting away, not many). */
    private static void slip(ServerLevel level, Host host, Entity foe, long now) {
        Long last = host.slipAt.get(foe.getId());
        if (last != null && now - last < 60) return;
        host.slipAt.put(foe.getId(), now);
        int n = host.slips.merge(foe.getId(), 1, Integer::sum);
        if (n == FURY) {
            // furious with it: they roar, and hold on to it from now on
            level.playSound(null, foe.blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 2.0F, 0.8F);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, foe.getX(), foe.getY() + foe.getBbHeight() + 0.4, foe.getZ(), 8, 0.6, 0.3, 0.6, 0);
        }
    }

    /**
     * Who fights what. Every foe near is a fight of its own, with a crew as big as it deserves (a
     * small thing one or two arms, a strong one many, and more the longer it lasts); and no arm
     * stands by while there is fighting: whatever arms are left over go to the fights as well, the
     * toughest first (those that would rather be about on their own to the fights with fewest).
     */
    private static void assign(ServerLevel level, ArmsWielder w, Host host, long now) {
        if (focusedHunt(host)) {
            if (level.getEntity(host.focus) instanceof LivingEntity foe && foe.isAlive() && !foe.isSpectator()
                    && !w.spares(foe) && !untouchable(host, foe, now)
                    && Ranges.gap(foe, w.body().position()) <= Ranges.CHASE)
                assignTo(level, w, host, now, List.of(foe));
            return;
        }
        boolean rear = host.behavior == Behavior.REARGUARD;
        assignTo(level, w, host, now, level.getEntitiesOfClass(LivingEntity.class, w.body().getBoundingBox().inflate(rear && host.flung.isEmpty() ? rear(w) : Ranges.HUNT),
                e -> isPrey(w, e, huntsPlayers(host)) && !untouchable(host, e, now) && (!rear || atTheirBack(w, e) || flung(host, e, now))
                        // (hers, ownerless in her vale: only foes, never the beasts about)
                        && (!(w instanceof MistressWielder m) || m.mistress().owner() != null
                        || io.github.miguellopesdel.rangi.mistress.mind.Foes.hostile(e) || w.marked(e))
                        // (what stands shielded is left alone while what shields it stands: they go for that)
                        && !(ArmTargets.shielded(e) && !host.crystals.isEmpty())));
    }

    /** The same, for these foes only. */
    private static void assignTo(ServerLevel level, ArmsWielder w, Host host, long now, List<LivingEntity> foes) {
        for (LivingEntity e : foes) {
            if (!host.fights.containsKey(e.getId())) host.fights.put(e.getId(), new Fight(e.getId(), now));
        }
        if (host.fights.isEmpty()) return;
        List<Fight> fights = new ArrayList<>(host.fights.values());
        java.util.Map<Fight, LivingEntity> foeOf = new java.util.HashMap<>();
        for (Fight f : fights) if (level.getEntity(f.target) instanceof LivingEntity l) foeOf.put(f, l);
        fights.removeIf(f -> !foeOf.containsKey(f));
        if (fights.isEmpty()) return;
        // the toughest fights first: the strongest foes, and those that have lasted
        fights.sort(java.util.Comparator.comparingDouble((Fight f) -> -(foeOf.get(f).getMaxHealth() * (1 + f.level))));
        // the arms there are to fight with: those free, and those already in crews (an arm on its own goes on)
        int free = 0;
        for (Arm a : host.arms) if (a.duty == Duty.NONE && a.cooldown <= 0 && !a.shell) free++;
        int fighting = free;
        for (Fight f : fights) fighting += f.crew.size();
        // (what they are furious with gets twice as many)
        int[] target = share(fights.stream().mapToInt(f -> Math.min(COUNT, deserves(foeOf.get(f), f.level) * (furious(host, w, foeOf.get(f)) ? 2 : 1))).toArray(), fighting);
        // crews over their share let go of whoever of them is idle just now (never the one holding it, nor one mid-blow)
        List<Arm> pool = new ArrayList<>();
        for (int k = 0; k < fights.size(); k++) {
            Fight f = fights.get(k);
            for (int n = f.crew.size() - 1; n >= 0 && f.crew.size() > target[k]; n--) {
                Arm a = f.crew.get(n);
                if (a.duty != Duty.STRIKE || a.task != 0) continue;
                f.crew.remove(n);
                a.duty = Duty.NONE;
                a.targetId = -1;
                pool.add(a);
            }
        }
        for (Arm a : host.arms) if (a.duty == Duty.NONE && a.cooldown <= 0 && !a.shell && !pool.contains(a)) pool.add(a);
        // and those under their share take them, the toughest first, each the nearest to its foe
        for (int k = 0; k < fights.size() && !pool.isEmpty(); k++) {
            Fight f = fights.get(k);
            Vec3 at = foeOf.get(f).position();
            pool.sort(java.util.Comparator.comparingDouble(a -> a.tip.distanceToSqr(at)));
            int take = 0;
            while (f.crew.size() + take < target[k] && take < pool.size()) take++;
            for (int n = 0; n < take; n++) join(f, pool.get(n), level);
            pool.subList(0, take).clear();
        }
    }

    /**
     * How many arms each fight gets of so many: first what each deserves, the toughest first (the
     * last go short if there are not enough); then whatever is left shared out by the same measure
     * (so a strong foe that came later is not left with nothing while an earlier one has them all).
     */
    static int[] share(int[] deserved, int arms) {
        // (shared, never all to one)
        int n = deserved.length;
        int[] out = new int[n];
        long sum = 0;
        for (int d : deserved) sum += d;
        if (n == 0 || arms <= 0 || sum == 0) return out;
        if (sum > arms) {
            // not enough for all: each its part by the same measure (one at least, while there are), the rest to the toughest
            int given = 0;
            for (int k = 0; k < n; k++) {
                out[k] = (int) (arms * (long) deserved[k] / sum);
                if (out[k] == 0 && given < arms) out[k] = 1;
                given += out[k];
            }
            for (int k = 0; given > arms; k = (k + 1) % n) if (out[n - 1 - k] > 1) { out[n - 1 - k]--; given--; }
            for (int k = 0; given < arms; k = (k + 1) % n, given++) out[k]++;
            return out;
        }
        int left = arms;
        for (int k = 0; k < n; k++) {
            out[k] = deserved[k];
            left -= out[k];
        }
        if (left <= 0) return out;
        int given = 0;
        for (int k = 0; k < n; k++) {
            int more = (int) ((long) left * deserved[k] / sum);
            out[k] += more;
            given += more;
        }
        for (int k = 0; given < left; k = (k + 1) % n, given++) out[k]++;
        return out;
    }

    /** How many arms a foe deserves: a few for a small thing, many for a strong one, and more the longer it lasts. */
    static int deserves(LivingEntity foe, int level) {
        return deserves(foe.getMaxHealth(), level);
    }

    static int deserves(double health, int level) {
        int base = health <= 20 ? 1 : health <= 60 ? 3 : (int) Math.ceil(health / 25) + 4;
        return Math.min(COUNT, base + level * (health <= 20 ? 1 : health <= 60 ? 2 : 6));
    }

    private static void join(Fight f, Arm a, ServerLevel level) {
        a.duty = Duty.STRIKE;
        a.task = 0;
        // each strikes in its own time: a little after the others, not all at once
        a.cooldown = a.index % 7;
        a.held = null;
        a.targetId = f.target;
        a.targetLevel = level;
        f.crew.add(a);
    }

    /** The fight is over: the crew lets go and is free again. */
    private static void end(Fight f) {
        for (Arm a : f.crew) {
            if (a.held != null) a.held.fallDistance = 0;
            reset(a, 10);
        }
        f.crew.clear();
        f.holder = null;
    }

    /** One fight, this tick: the holder's doing, and the crew's blows by turns. */
    private static void script(ServerLevel level, ArmsWielder w, Host host, Fight f, int index, long now) {
        if (!(level.getEntity(f.target) instanceof LivingEntity foe)) return;
        // stopped dead by a blow for a moment, and only then thrown by it
        if (f.knockIn > 0) {
            foe.setDeltaMovement(Vec3.ZERO);
            foe.hurtMarked = true;
            if (--f.knockIn == 0 && f.knock != null) {
                foe.setDeltaMovement(f.knock);
                f.knock = null;
            }
        }
        f.crew.removeIf(a -> a.duty != Duty.HOLD && a.duty != Duty.STRIKE && a.duty != Duty.CATCH);
        Vec3 c = foe.getBoundingBox().getCenter();
        boolean flying = false;
        for (Flight g : host.flights) if (g.entity == foe) flying = true;
        // a toss come down in another hand: that one holds it now
        for (Arm a : f.crew) {
            if (a.duty == Duty.CATCH && a.held == foe) {
                a.duty = Duty.HOLD;
                f.holder = a;
                f.timer = 15 + level.random.nextInt(20);
            } else if (a.duty == Duty.CATCH && !flying) {
                a.duty = Duty.STRIKE;
                a.task = 0;
            }
        }
        Arm h = f.holder;
        if (h != null && h.duty != Duty.HOLD && h.duty != Duty.CATCH) h = f.holder = null;
        if (h != null && h.duty == Duty.HOLD && h.task != 1 && h.held != foe && !flying) {
            h.duty = Duty.STRIKE;
            h.task = 0;
            h = f.holder = null;
        }
        boolean held = h != null && h.held == foe;
        if (f.grabDelay > 0) f.grabDelay--;
        // no one has it: one goes and seizes it (one that would rather seize, if there is one), wherever it is, however deep
        // (one too big for a hand is never seized: every arm strikes it where it stands)
        if (h == null && !flying && f.grabDelay <= 0 && Ranges.holdable(foe)) {
            Arm best = null;
            double bestD = Double.MAX_VALUE;
            for (Arm a : f.crew) {
                if (a.duty != Duty.STRIKE || a.task == 2) continue;
                double d = a.tip.distanceTo(c) - (a.trait == Trait.GRAPPLER ? 20 : 0);
                if (d < bestD) {
                    bestD = d;
                    best = a;
                }
            }
            if (best != null) {
                h = f.holder = best;
                // the first few fights are held up before their owner; the rest over where each foe was seized
                f.arena = index < 4 ? null : c.add(0, 6, 0);
                best.duty = Duty.HOLD;
                best.task = 1;
                best.timer = 60;
                best.grip = Grip.REACH;
            }
        }
        // where the holder holds it up, before its owner (each fight in its own place)
        Vec3 look = Vec3.directionFromRotation(0, w.body().getYRot());
        double turn = (index % 2 == 0 ? 1 : -1) * ((index + 1) / 2) * 0.9;
        Vec3 way = new Vec3(look.x * Math.cos(turn) - look.z * Math.sin(turn), 0, look.x * Math.sin(turn) + look.z * Math.cos(turn));
        Vec3 arena = w.body().position().add(way.scale(11)).add(0, 6, 0);
        if (h != null && h.duty == Duty.HOLD) holder(level, w, host, f, h, foe, c, arena, now);
        held = f.holder != null && f.holder.held == foe;
        // blows: every one of the crew strikes as soon as it is ready again, each in its own time (no
        // waiting for turns), readier the longer the fight lasts
        if (!flying) {
            for (Arm a : f.crew) {
                if (a.duty != Duty.STRIKE || a.task != 0) continue;
                if (a.cooldown > 0) {
                    a.cooldown--;
                    continue;
                }
                a.task = 1;
                a.timer = 4;
                a.grip = Grip.FIST;
            }
        }
        for (Arm a : f.crew) if (a.duty == Duty.STRIKE) striker(level, w, host, f, a, foe, c, held, now);
    }

    /** What the holder does: seizes it, holds it up for the others' blows, and then does something worse with it. */
    private static void holder(ServerLevel level, ArmsWielder w, Host host, Fight f, Arm h, LivingEntity foe, Vec3 c, Vec3 arena, long now) {
        switch (h.task) {
            case 1 -> { // reaching for it
                h.goal = c;
                h.grip = Grip.REACH;
                if (h.tip.distanceTo(c) < Ranges.GRAB_TOUCH + foe.getBbWidth() && Ranges.holdable(foe)) {
                    h.held = foe;
                    h.grip = Grip.HOLD;
                    h.task = 2;
                    f.timer = 30 + level.random.nextInt(30);
                    level.playSound(null, foe.blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.6F, 0.6F);
                } else if (--h.timer <= 0) {
                    h.duty = Duty.STRIKE;
                    h.task = 0;
                    f.holder = null;
                    f.grabDelay = 10;
                }
            }
            case 2 -> { // holding it up for the others
                h.goal = f.arena != null ? f.arena : arena;
                h.grip = Grip.HOLD;
                // (what keeps getting away is not let go of again: held for the others' blows to the end)
                if (--f.timer <= 0) {
                    if (furious(host, w, foe)) f.timer = 40;
                    else next(level, w, host, f, h, foe);
                }
            }
            case 5 -> { // beaten into the ground
                Vec3 below = ground(level, h.tip, h.tip.y);
                h.goal = new Vec3(h.tip.x, below.y + 1, h.tip.z);
                h.grip = Grip.FIST;
                if (--h.timer <= 0 || h.tip.y <= below.y + 1.6) {
                    h.held = null;
                    host.struck.put(foe.getId(), now);
                    slam(level, host, w, foe, h.tip);
                    impact(host, h.tip, 0.8F + f.level * 0.1F);
                    if (f.level >= 2) level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, h.tip.x, h.tip.y, h.tip.z, 1, 0, 0, 0, 0);
                    let(f, h, Math.max(6, 25 - f.level * 5));
                }
            }
            case 6 -> { // driven down into the depths (its hand breaks the way down)
                h.goal = f.pit;
                h.grip = Grip.FIST;
                if (--h.timer <= 0 || h.tip.distanceTo(f.pit) < 1.5) {
                    h.held = null;
                    host.struck.put(foe.getId(), now);
                    foe.invulnerableTime = 0;
                    hit(host, w, foe, Math.max(30.0F, foe.getMaxHealth() * 0.15F));
                    level.playSound(null, BlockPos.containing(h.tip), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 2.5F, 0.4F);
                    // and someone goes down after it
                    let(f, h, 12);
                }
            }
            case 7 -> { // drawn back, then flung off
                h.goal = h.root.add(0, h.length, 0);
                h.grip = Grip.FIST;
                if (--h.timer <= 0) {
                    h.held = null;
                    host.struck.put(foe.getId(), now);
                    Vec3 away = foe.position().subtract(w.body().position()).multiply(1, 0, 1);
                    away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
                    foe.invulnerableTime = 0;
                    hit(host, w, foe, Math.max(15.0F, foe.getMaxHealth() * 0.08F));
                    foe.setDeltaMovement(away.scale(2.4 + f.level * 0.4).add(0, 1.0, 0));
                    foe.hurtMarked = true;
                    level.playSound(null, foe.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 2.5F, 0.5F);
                    // the rest go after it
                    let(f, h, 25);
                }
            }
            default -> { }
        }
    }

    /** The holder has done with it for now: it is one of the crew again, and the foe free a moment before another seizes it. */
    private static void let(Fight f, Arm h, int delay) {
        h.duty = Duty.STRIKE;
        h.task = 0;
        h.grip = Grip.OPEN;
        f.holder = null;
        f.grabDelay = delay;
    }

    /**
     * What the holder does next: hold it up longer for the blows, toss it across to another hand,
     * beat it into the ground, drive it into the depths, or fling it off; the worse ones more
     * often the longer the fight has gone on, and each holder as it would rather.
     */
    private static void next(ServerLevel level, ArmsWielder w, Host host, Fight f, Arm h, LivingEntity foe) {
        int lv = f.level;
        double hold = 40 - lv * 3 + (h.trait == Trait.BRAWLER ? 15 : 0);
        double toss = (lv >= 1 ? 20 : 8) + (h.trait == Trait.GRAPPLER ? 15 : 0);
        double slam = 20 + lv * 2;
        double deep = (lv >= 1 ? 10 + lv * 5 : 0) + (h.trait == Trait.GRAPPLER ? 8 : 0);
        double fling = Math.max(4, 22 - lv * 4) + (h.trait == Trait.SWEEPER ? 12 : 0);
        double roll = level.random.nextDouble() * (hold + toss + slam + deep + fling);
        if ((roll -= hold) < 0) {
            f.timer = 25 + level.random.nextInt(25);
            return;
        }
        if ((roll -= toss) < 0) {
            // to a hand across the way from this one
            Arm catcher = null;
            double far = -1;
            for (Arm a : f.crew) {
                if (a == h || a.duty != Duty.STRIKE || a.task != 0) continue;
                double d = a.tip.distanceTo(h.tip);
                if (d > far) {
                    far = d;
                    catcher = a;
                }
            }
            if (catcher != null) {
                toss(level, host, h, catcher);
                h.duty = Duty.STRIKE;
                h.task = 0;
                catcher.duty = Duty.CATCH;
                f.holder = catcher;
                f.passes++;
                return;
            }
            f.timer = 15;
            return;
        }
        if ((roll -= slam) < 0) {
            h.task = 5;
            h.timer = 16;
            return;
        }
        if ((roll -= deep) < 0) {
            double depth = 10 + 4 * lv;
            Vec3 below = ground(level, h.tip, h.tip.y);
            f.pit = new Vec3(h.tip.x, Math.max(level.getMinBuildHeight() + 3, below.y - depth), h.tip.z);
            h.task = 6;
            h.timer = 40;
            return;
        }
        h.task = 7;
        h.timer = 7;
    }

    /** One of the crew: about the foe, waiting its turn; then drawn back, and striking, and back again. */
    private static void striker(ServerLevel level, ArmsWielder w, Host host, Fight f, Arm a, LivingEntity foe, Vec3 c, boolean held, long now) {
        switch (a.task) {
            case 0 -> { // about it, each in its own place, waiting its turn
                double angle = a.index * 2.399963229728653 + now * 0.03;
                double r = 6 + (a.index % 3);
                a.goal = c.add(Math.cos(angle) * r, 2.5 + (a.index % 2) * 2, Math.sin(angle) * r);
                a.grip = Grip.OPEN;
            }
            case 1 -> { // drawn back
                Vec3 away = a.tip.subtract(c);
                away = away.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : away.normalize();
                a.goal = c.add(away.scale(10)).add(0, 1, 0);
                a.grip = Grip.FIST;
                if (--a.timer <= 0) {
                    a.task = 2;
                    a.timer = 10;
                }
            }
            case 2 -> { // the blow
                a.goal = c;
                a.grip = Grip.FIST;
                if (a.tip.distanceTo(c) < Ranges.PUNCH_TOUCH + foe.getBbWidth()) {
                    punch(level, w, host, f, a, foe, c, held);
                    a.task = 3;
                    a.timer = 7;
                } else if (--a.timer <= 0) {
                    a.task = 0;
                }
            }
            case 3 -> { // the fist stays where it struck a moment, then backs off
                if (a.timer > 5) {
                    a.goal = a.tip;
                    a.timer--;
                    return;
                }
                Vec3 away = a.tip.subtract(c);
                away = away.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : away.normalize();
                a.goal = c.add(away.scale(7));
                if (--a.timer <= 0) {
                    a.task = 0;
                    // ready again soon, sooner as the fight grows fiercer (a little at random, so they do not fall into step)
                    int rest = Math.max(1, 10 - f.level * 2);
                    a.cooldown = rest + level.random.nextInt(rest + 1);
                }
            }
            default -> a.task = 0;
        }
    }

    /**
     * A blow lands: harder the longer the fight has gone on. Held, the holder's hand is jolted by
     * it; loose, the foe is knocked across to another of the crew, for the next blow.
     */
    private static void punch(ServerLevel level, ArmsWielder w, Host host, Fight f, Arm a, LivingEntity foe, Vec3 c, boolean held) {
        foe.invulnerableTime = 0;
        float damage = (float) (Math.max(12.0F, foe.getMaxHealth() * 0.07F) * (1 + f.level * 0.3));
        hit(host, w, foe, damage);
        Vec3 dir = c.subtract(a.lastTip);
        dir = dir.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : dir.normalize();
        if (held && f.holder != null) {
            // the holding hand is thrown back by it
            f.holder.tip = f.holder.tip.add(dir.scale(1.8));
        } else {
            Arm next = null;
            double far = -1;
            for (Arm b : f.crew) {
                if (b == a || b.duty != Duty.STRIKE) continue;
                double d = b.tip.distanceTo(c);
                if (d > far) {
                    far = d;
                    next = b;
                }
            }
            Vec3 to = next == null ? dir : next.tip.subtract(c);
            to = to.lengthSqr() < 1.0E-4 ? dir : to.normalize();
            // stopped dead a moment first, then sent flying
            f.knock = to.scale(2.2 + f.level * 0.45).add(0, 0.5, 0);
            f.knockIn = 2;
            foe.setDeltaMovement(Vec3.ZERO);
            foe.hurtMarked = true;
        }
        blow(level, w, host, c, dir, 0.55F + 0.15F * f.level, foe);
    }

    /**
     * What a heavy blow looks, sounds and feels like where it lands: a burst, a ring of air thrown
     * out from it, sparks, a deep thud; whatever stands near thrown off its feet; the ground under a
     * foe near it broken; and the view of everyone near shaken (told to them with the arms' places).
     */
    private static void blow(ServerLevel level, ArmsWielder w, Host host, Vec3 c, Vec3 dir, float power, LivingEntity foe) {
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 2, 0.2, 0.2, 0.2, 0);
        if (power > 0.8F) level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CRIT, c.x, c.y, c.z, 30, 0.6, 0.6, 0.6, 0.8);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        // a ring of air thrown out across the blow
        Vec3 u = dir.cross(Math.abs(dir.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize(), v = dir.cross(u).normalize();
        for (int k = 0; k < 18; k++) {
            double a = k * Math.PI * 2 / 18;
            Vec3 out = u.scale(Math.cos(a)).add(v.scale(Math.sin(a)));
            level.sendParticles(ParticleTypes.CLOUD, c.x + out.x * 0.6, c.y + out.y * 0.6, c.z + out.z * 0.6, 0, out.x, out.y, out.z, 0.6 + power * 0.4);
        }
        BlockPos at = BlockPos.containing(c);
        level.playSound(null, at, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 2.0F, 0.5F + level.random.nextFloat() * 0.1F);
        level.playSound(null, at, SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.4F, 0.8F);
        level.playSound(null, at, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.6F + power * 0.5F, 1.4F - power * 0.4F);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(Ranges.SHOCK), e -> e != foe && isPrey(w, e, huntsPlayers(host)))) {
            Vec3 away = e.position().subtract(c).multiply(1, 0, 1);
            away = away.lengthSqr() < 1.0E-4 ? dir : away.normalize();
            e.setDeltaMovement(away.scale(0.8 + power * 0.5).add(0, 0.35, 0));
            e.hurtMarked = true;
        }
        if (foe != null) {
            Vec3 below = ground(level, c, c.y);
            if (foe.getY() - below.y < 2.5) {
                try (TerrainBatch batch = new TerrainBatch(level)) {
                    carve(level, batch, BlockPos.containing(below.subtract(0, 0.6, 0)), 1.4 + power, new int[]{90}, w.body().position());
                }
            }
        }
        impact(host, c, power);
    }

    /** A heavy blow, for the clients to shake the view for. */
    private static void impact(Host host, Vec3 at, float power) {
        host.impactAt = at;
        host.impactPower = power;
        host.impactSerial++;
    }

    // ------------------------------------------------------------------ all of them on one

    /** How long one of them takes over a blow (drawn back, struck, drawn off again), in ticks. */
    private static final int BLOW = 26;

    /** What the arms do to the one they beat, each its own way by turns. */
    enum Blow { PUNCH, HAMMER, SLAP, UPPERCUT, CHOP }

    /**
     * Every arm on one creature (the one their owner's hand holds, else the one they look at): one of them
     * holding it up before their owner (unless their hand already does), the rest all round it, each drawing
     * back and striking by turns, its own kind of blow (a punch, a hammer-fist down on it, a slap across it,
     * an uppercut, a chop): each blow a share of all the life it has, so the strongest and the quickest
     * to heal go down too, in a few seconds. V again (or once it is down) and they are done.
     */
    public static void beatDown(ServerPlayer player) {
        Host host = HOSTS.get(player.getUUID());
        Entity held = Grasp.held(player);
        if (host != null && host.behavior == Behavior.BEATDOWN && (held == null || host.focus == held.getId())) {
            dismiss(player);
            return;
        }
        LivingEntity foe = held instanceof LivingEntity l && l.isAlive() ? l : Grasp.sought(player);
        if (foe == null) {
            player.displayClientMessage(Component.translatable("rangi.grasp.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (host == null) {
            toggle(player);
            host = HOSTS.get(player.getUUID());
            if (host == null) return;
            host.risenToBeat = true;
        }
        host.focus = foe.getId();
        // (held by their hand: the hand takes it out into the open for them)
        ArmsWielder w = host.wielder;
        if (held == foe) Grasp.holdAt(player, foe, () -> arena(w, foe));
        obey(w, host, Behavior.BEATDOWN);
        player.serverLevel().playSound(null, foe.blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 1.2F, 1.2F);
    }

    /** Whether all the arms are beating this creature down now. */
    public static boolean beating(ServerPlayer player, Entity e) {
        Host host = HOSTS.get(player.getUUID());
        return e != null && host != null && host.behavior == Behavior.BEATDOWN && host.focus == e.getId();
    }

    /** The arms rise to keep their owner's back (or, risen to it, sink away; risen otherwise, they turn to it). */
    public static void keepBack(ServerPlayer player) {
        Host host = HOSTS.get(player.getUUID());
        if (host != null && host.behavior == Behavior.REARGUARD) {
            dismiss(player);
            return;
        }
        if (host == null) {
            toggle(player);
            host = HOSTS.get(player.getUUID());
            if (host == null) return;
        }
        obey(host.wielder, host, Behavior.REARGUARD);
    }

    private static void beat(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        if (!(level.getEntity(host.focus) instanceof LivingEntity foe) || !foe.isAlive() || untouchable(host, foe, now)) {
            arm.held = null;
            arm.grip = Grip.OPEN;
            arm.goal = rest(w, arm, now, 0.8);
            return;
        }
        // shielded while what shields it stands: that first, all of them
        if (ArmTargets.shielded(foe) && !host.crystals.isEmpty()) {
            arm.held = null;
            if (!crystalArm(level, w, host, arm, now)) arm.goal = rest(w, arm, now, 0.8);
            return;
        }
        boolean ownHand = w.grasps(foe);
        // one of them holds it up before their owner (as the hand would), for the rest to beat
        if (arm.index == 0 && !ownHand) {
            arm.grip = Grip.HOLD;
            arm.goal = arena(w, foe);
            if (arm.held != foe && Ranges.holdable(foe) && arm.tip.distanceTo(foe.getBoundingBox().getCenter()) < Ranges.GRAB_TOUCH + foe.getBbWidth()) arm.held = foe;
            if (arm.held != foe) {
                arm.grip = Grip.REACH;
                arm.goal = foe.getBoundingBox().getCenter();
            }
            return;
        }
        if (arm.held != null) arm.held = null;
        Vec3 c = foe.getBoundingBox().getCenter();
        double size = Math.max(foe.getBbWidth(), foe.getBbHeight());
        double r = size * 0.5 + 4.5 + (arm.index % 5) * 0.7;
        Blow blow = Blow.values()[arm.index % Blow.values().length];
        // where it strikes from: all round it (a slow turning ball of them), each blow from its own side
        double y = switch (blow) {
            case HAMMER -> 0.75 + 0.2 * frac(arm.index * 0.37);
            case UPPERCUT -> -0.6 + 0.2 * frac(arm.index * 0.37);
            case SLAP -> 0.05;
            case CHOP -> 0.5;
            default -> 0.9 - 1.3 * frac(arm.index * 0.618);
        };
        double theta = arm.index * 2.39996 + now * 0.012, ring = Math.sqrt(Math.max(0, 1 - y * y));
        Vec3 dir = new Vec3(ring * Math.cos(theta), y, ring * Math.sin(theta));
        // never from between their owner and it (out of their way of seeing it): from its sides and far side
        Vec3 toOwner = w.body().getEyePosition().subtract(c);
        if (toOwner.lengthSqr() > 1e-6) {
            toOwner = toOwner.normalize();
            double facing = dir.dot(toOwner);
            if (facing > -0.15) dir = dir.subtract(toOwner.scale(facing + 0.35)).normalize();
        }
        int cycle = (int) ((now + arm.index * 7L) / BLOW), in = (int) ((now + arm.index * 7L) % BLOW);
        if (in < 10) {
            // drawn back, the slap from off to one side
            Vec3 from = blow == Blow.SLAP ? turnY(dir, 0.9) : dir;
            arm.goal = c.add(from.scale(r + 2.5));
            arm.grip = blow == Blow.SLAP || blow == Blow.CHOP ? Grip.OPEN : Grip.FIST;
        } else if (in < 17) {
            // struck: on it, hard (a slap swept across it)
            Vec3 at = blow == Blow.SLAP ? turnY(dir, -0.6) : dir;
            arm.goal = c.add(at.scale(size * 0.45 + 0.2));
            arm.grip = blow == Blow.SLAP || blow == Blow.CHOP ? Grip.REACH : Grip.FIST;
            if (arm.timer != cycle && arm.tip.distanceTo(c) < size * 0.5 + 3.0) {
                arm.timer = cycle;
                landBlow(level, w, host, foe, blow, arm.tip, now);
            }
        } else {
            arm.goal = c.add(dir.scale(r));
            arm.grip = Grip.OPEN;
        }
    }

    /** One blow landing on what they beat: a share of all its life, the blow seen and (now and then) heard. */
    private static void landBlow(ServerLevel level, ArmsWielder w, Host host, LivingEntity foe, Blow blow, Vec3 at, long now) {
        // (told all together every few ticks: a creature that turns aside blows coming too fast on one another
        // still feels them all, and nothing is told a hundred times a tick)
        host.beatPool += Math.max(6.0F, foe.getMaxHealth() * 0.008F);
        // (held where it is: blows from all round do not knock it away)
        foe.setDeltaMovement(Vec3.ZERO);
        foe.hurtMarked = true;
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 3, 0.2, 0.2, 0.2, 0.3);
        if (level.random.nextInt(3) == 0) {
            var sound = switch (blow) {
                case SLAP -> SoundEvents.PLAYER_ATTACK_SWEEP;
                case HAMMER -> SoundEvents.PLAYER_ATTACK_CRIT;
                case CHOP -> SoundEvents.PLAYER_ATTACK_STRONG;
                default -> SoundEvents.PLAYER_ATTACK_KNOCKBACK;
            };
            level.playSound(null, BlockPos.containing(at), sound, SoundSource.PLAYERS, 1.0F, 0.6F + level.random.nextFloat() * 0.5F);
        }
        if (now % 8 == 0 && host.impactAt.distanceToSqr(at) >= 0) {
            host.impactAt = foe.position();
            host.impactPower = 0.35F;
            host.impactSerial++;
        }
    }

    /** The blows on what they beat, told all at once, every few ticks. */
    private static void tellBlows(ArmsWielder w, Host host, long now) {
        if (host.behavior != Behavior.BEATDOWN || host.beatPool <= 0) return;
        Entity focus = w.level().getEntity(host.focus);
        // (every tick; what turns aside blows coming too fast on one another, every few)
        if (focus != null && ArmTargets.shielded(focus) && now % 5 != 0) return;
        if (focus instanceof LivingEntity foe && foe.isAlive()) {
            foe.invulnerableTime = 0;
            hit(host, w, foe, host.beatPool);
        }
        host.beatPool = 0;
    }

    /**
     * An arm going for one of the things that shield a creature near (each arm its own, by turns): drawn back,
     * struck, drawn off, from its own side of it; each blow strikes it as it is (see ArmTargets). False if there
     * is none for it.
     */
    private static boolean crystalArm(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        if (host.crystals.isEmpty()) return false;
        Entity crystal = level.getEntity(host.crystals.get(arm.index % host.crystals.size()));
        if (crystal == null || !crystal.isAlive() || crystal.isRemoved()) return false;
        Vec3 c = crystal.getBoundingBox().getCenter();
        double size = Math.max(crystal.getBbWidth(), crystal.getBbHeight());
        double y = 0.9 - 1.6 * frac(arm.index * 0.618), ring = Math.sqrt(Math.max(0, 1 - y * y)), theta = arm.index * 2.39996;
        Vec3 dir = new Vec3(ring * Math.cos(theta), y, ring * Math.sin(theta));
        int cycle = (int) ((now + arm.index * 5L) / 20), in = (int) ((now + arm.index * 5L) % 20);
        if (in < 8) {
            arm.goal = c.add(dir.scale(size * 0.5 + 5));
            arm.grip = Grip.FIST;
        } else if (in < 12) {
            arm.goal = c.add(dir.scale(size * 0.5 + 0.2));
            arm.grip = Grip.FIST;
            if (arm.timer != cycle && arm.tip.distanceTo(c) < size * 0.5 + 2.2) {
                arm.timer = cycle;
                ArmTargets.strikeCrystal(w, crystal, 300.0F);
                level.sendParticles(ParticleTypes.CRIT, arm.tip.x, arm.tip.y, arm.tip.z, 6, 0.3, 0.3, 0.3, 0.4);
                if (level.random.nextInt(3) == 0)
                    level.playSound(null, crystal.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.4F, 0.6F);
            }
        } else {
            arm.goal = c.add(dir.scale(size * 0.5 + 4));
            arm.grip = Grip.OPEN;
        }
        return true;
    }

    /**
     * Where what they beat is held up to be beaten: well out before its owner and off to one side, high (an
     * open place for the fight, not right before their eyes).
     */
    static Vec3 arena(ArmsWielder w, Entity foe) {
        Vec3 look = w.body().getLookAngle().multiply(1, 0, 1);
        look = look.lengthSqr() < 1e-6 ? Vec3.directionFromRotation(0, w.body().getYRot()) : look.normalize();
        Vec3 off = turnY(look, Math.toRadians(-38));
        return w.body().getEyePosition().add(off.scale(15 + foe.getBbWidth() * 1.5)).add(0, 3 + foe.getBbHeight() * 0.5, 0);
    }

    /**
     * A foe the arms fight that is close to their owner is shoved off away from them, into the open (the
     * fight is had out there, not right before their eyes).
     */
    private static void openField(ArmsWielder w, Host host, LivingEntity foe) {
        if (taken(host, foe)) return;
        Vec3 away = foe.position().subtract(w.body().position()).multiply(1, 0, 1);
        double d = away.length();
        if (d > 9 || d < 1e-3) return;
        Vec3 push = away.scale(1 / d).scale(0.35 * (1 - d / 9) + 0.1);
        foe.setDeltaMovement(foe.getDeltaMovement().add(push.x, 0.06, push.z));
        foe.hurtMarked = true;
    }

    private static Vec3 turnY(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    /** An arm on its own against one foe: seizes it, crushes it high up, then hurls it away or beats it into the ground. */
    private static void attack(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        // keeping foes off their owner comes before hunting: the swelling ball, or going for one coming at them
        if (!focusedHunt(host) && Screen.arm(level, w, host, arm, now)) return;
        // whatever shields a creature near: the arms with nothing else to do go for that first
        if (!focusedHunt(host) && arm.duty == Duty.NONE && arm.task == 0 && crystalArm(level, w, host, arm, now)) return;
        if (arm.duty == Duty.HOLD || arm.duty == Duty.STRIKE || arm.duty == Duty.CATCH) {
            // a crew's arm: its fight moves it
            if (arm.duty == Duty.CATCH) {
                Flight f = null;
                for (Flight g : host.flights) if (g.to == arm) f = g;
                if (f != null) {
                    arm.goal = f.end;
                    arm.grip = Grip.REACH;
                }
            }
            return;
        }
        if (arm.cooldown > 0) arm.cooldown--;
        switch (arm.task) {
            case 0 -> { // waiting to be given something
                arm.goal = rest(w, arm, now, 0.75);
                arm.grip = Grip.OPEN;
            }
            case 1 -> { // reaching for it
                LivingEntity prey = target(arm);
                if (prey == null || !prey.isAlive() || taken(host, prey) || --arm.timer <= 0) {
                    reset(arm, 10);
                    return;
                }
                arm.goal = prey.position().add(0, prey.getBbHeight() * 0.5, 0);
                if (arm.tip.distanceTo(arm.goal) < Ranges.GRAB_TOUCH + prey.getBbWidth() && !Ranges.holdable(prey)) {
                    // (too big to seize: crushed where it stands, then the arm goes about the next)
                    squeeze(host, w, prey);
                    reset(arm, 10);
                    return;
                }
                if (arm.tip.distanceTo(arm.goal) < Ranges.GRAB_TOUCH + prey.getBbWidth()) {
                    arm.held = prey;
                    arm.grip = Grip.HOLD;
                    arm.task = 2;
                    arm.timer = 40 + level.random.nextInt(30);
                    level.playSound(null, prey.blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.6F, 0.6F);
                }
            }
            case 2 -> { // crushing it, high up
                if (arm.held == null) {
                    reset(arm, 10);
                    return;
                }
                arm.goal = arm.root.add(0, arm.length * 0.95, 0);
                if (arm.timer % 10 == 0 && arm.held instanceof LivingEntity prey) squeeze(host, w, prey);
                if (--arm.timer <= 0) {
                    arm.task = level.random.nextFloat() < 0.6F ? 3 : 4;
                    arm.timer = arm.task == 3 ? 7 : 16;
                    arm.grip = Grip.FIST;
                    // a throw goes away from the owner, a slam down where the prey was seized from
                    Vec3 away = arm.tip.subtract(w.body().position()).multiply(1, 0, 1);
                    arm.sweep = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
                }
            }
            case 3 -> { // swinging back and hurling it
                arm.goal = arm.tip.add(arm.sweep.scale(-2)).add(0, 1.5, 0);
                if (--arm.timer <= 0) {
                    Entity e = arm.held;
                    arm.held = null;
                    if (e != null) {
                        host.struck.put(e.getId(), level.getGameTime());
                        e.setDeltaMovement(arm.sweep.scale(3.2).add(0, 1.2, 0));
                        e.hurtMarked = true;
                        level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 2.0F, 0.5F);
                    }
                    reset(arm, 20);
                }
            }
            case 4 -> { // beating it into the ground
                Vec3 below = ground(level, arm.tip, arm.tip.y);
                arm.goal = new Vec3(arm.tip.x, below.y + 1, arm.tip.z);
                if (--arm.timer <= 0 || arm.tip.y <= below.y + 1.6) {
                    Entity e = arm.held;
                    arm.held = null;
                    if (e != null) host.struck.put(e.getId(), level.getGameTime());
                    if (e instanceof LivingEntity prey) slam(level, host, w, prey, arm.tip);
                    impact(host, arm.tip, 0.8F);
                    reset(arm, 25);
                }
            }
            default -> reset(arm, 0);
        }
    }

    static void reset(Arm arm, int cooldown) {
        arm.held = null;
        arm.task = 0;
        arm.cooldown = cooldown;
        arm.grip = Grip.OPEN;
        arm.targetId = -1;
        arm.act = Act.NONE;
        arm.duty = Duty.NONE;
    }

    static LivingEntity target(Arm arm) {
        return arm.targetLevel != null && arm.targetLevel.getEntity(arm.targetId) instanceof LivingEntity l ? l : null;
    }

    static void setTarget(Arm arm, LivingEntity prey) {
        arm.targetId = prey.getId();
        arm.targetLevel = (ServerLevel) prey.level();
    }

    /**
     * The nearest creature to seize: alive, not a player, not the owner's own, not already in a
     * hand nor sought by two arms already; in guarding, only a hostile one.
     */
    private static LivingEntity prey(ServerLevel level, ArmsWielder w, Host host, double range, boolean hostileOnly) {
        LivingEntity best = null;
        double bestD = range * range;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, w.body().getBoundingBox().inflate(range), e -> isPrey(w, e, huntsPlayers(host)))) {
            if (hostileOnly && !(e instanceof Enemy) && !w.marked(e)) continue;
            if (taken(host, e) || untouchable(host, e, level.getGameTime())) continue;
            // one just let go of (flung, batted, set down) is left alone a while: no hand snatches it straight back
            Long let = host.struck.get(e.getId());
            if (let != null && level.getGameTime() - let < 40) continue;
            int seeking = 0;
            for (Arm a : host.arms) if (a.targetId == e.getId() && a.task > 0) seeking++;
            if (seeking >= 2) continue;
            double d = Math.pow(Ranges.gap(e, w.body().position()), 2);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    static boolean isPrey(ServerPlayer player, LivingEntity e) {
        return isPrey(new PlayerWielder(player), e, false);
    }

    static boolean isPrey(ServerPlayer player, LivingEntity e, boolean players) {
        return isPrey(new PlayerWielder(player), e, players);
    }

    /** The same, other players too if `players` (never one the wielder spares, nor a player who is only watching or cannot be hurt). */
    static boolean isPrey(ArmsWielder w, LivingEntity e, boolean players) {
        if (!e.isAlive() || e instanceof ArmorStand || e.isInvulnerable() || w.spares(e)) return false;
        if (e instanceof Player other) return (players || w.marked(e)) && !other.isSpectator() && !other.isCreative();
        return true;
    }

    /** Crushed in the hand: hurt by a share of its own strength, so the strong are not spared. */
    private static void squeeze(Host host, ArmsWielder w, LivingEntity prey) {
        prey.invulnerableTime = 0;
        hit(host, w, prey, Math.max(6.0F, prey.getMaxHealth() * 0.04F));
    }

    /** Beaten into the ground: a heavy blow, and the ground broken where it lands. */
    private static void slam(ServerLevel level, Host host, ArmsWielder w, LivingEntity prey, Vec3 at) {
        prey.invulnerableTime = 0;
        hit(host, w, prey, Math.max(40.0F, prey.getMaxHealth() * 0.25F));
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 3, 1.2, 0.4, 1.2, 0);
        level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.6F, 0.6F);
        if (at.distanceTo(w.body().position()) > SPARE) {
            try (TerrainBatch batch = new TerrainBatch(level)) {
                carve(level, batch, BlockPos.containing(at.subtract(0, 1, 0)), 2.5, new int[]{200}, w.body().position());
            }
        }
    }

    // ------------------------------------------------------------------ guarding

    private static void guard(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        if (arm.cooldown > 0) arm.cooldown--;
        if (arm.task == 1) { // striking a hostile that came too close
            LivingEntity e = target(arm);
            if (e == null || !e.isAlive() || --arm.timer <= 0) {
                reset(arm, 15);
                return;
            }
            arm.goal = e.position().add(0, e.getBbHeight() * 0.5, 0);
            if (arm.tip.distanceTo(arm.goal) < Ranges.GRAB_TOUCH + e.getBbWidth()) {
                e.invulnerableTime = 0;
                hit(host, w, e, Math.max(20.0F, e.getMaxHealth() * 0.2F));
                Vec3 away = e.position().subtract(w.body().position()).multiply(1, 0, 1);
                e.setDeltaMovement((away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize()).scale(2.5).add(0, 0.8, 0));
                e.hurtMarked = true;
                level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.6F, 0.6F);
                reset(arm, 30);
            }
            return;
        }
        // watching: the hands turn toward whatever moves near
        arm.grip = Grip.OPEN;
        Vec3 stand = rest(w, arm, now, 0.7);
        LivingEntity seen = (now + arm.index) % 10 == 0 ? prey(level, w, host, 32, false) : null;
        if (seen != null) arm.sweep = seen.position().add(0, seen.getBbHeight() * 0.5, 0);
        arm.goal = arm.sweep.lengthSqr() > 0 && arm.sweep.distanceTo(stand) < 40 ? stand.lerp(arm.sweep, 0.25) : stand;
        if (arm.cooldown == 0 && (now + arm.index) % 4 == 0) {
            LivingEntity threat = prey(level, w, host, Ranges.GUARD, true);
            if (threat != null && arm.tip.distanceTo(threat.position()) < arm.length * 1.6) {
                setTarget(arm, threat);
                arm.task = 1;
                arm.timer = 40;
                arm.grip = Grip.FIST;
            }
        }
    }

    // ------------------------------------------------------------------ the dome

    /**
     * A hand of the dome: on the shell round its owner; or, where the ground (or a wall) comes
     * nearer than the shell, lying on it, fitted to it as it is shaped (just touching it, nothing of
     * it in it), worked out again only when its owner has moved.
     */
    private static void barrier(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now, Contact.Solid[] world) {
        // wound round the dome (clients draw its arm along the same way): its hand where its winding ends
        Vec3 centre = host.anchor.add(0, w.body().getBbHeight() * 0.5, 0);
        if (host.behavior == Behavior.CLOSED) {
            arm.grip = Grip.SEAL;
            arm.goal = centre.add(DomeHands.ring(arm.index, 1, now).scale(DomeHands.SHUT));
        } else {
            arm.grip = Grip.SHELL;
            arm.goal = centre.add(DomeHands.along(arm.index, 1, now).scale(DomeHands.radius(arm.index)));
        }
    }

    /** Where a free arm waits while the dome is closed: about it, outside it. */
    private static Vec3 outside(ArmsWielder w, Arm arm, long now) {
        Vec3 centre = w.body().position().add(0, w.body().getBbHeight() * 0.5, 0);
        Vec3 near = rest(w, arm, now, 0.8).subtract(centre);
        Vec3 way = near.lengthSqr() < 1e-4 ? new Vec3(1, 0.3, 0) : near.normalize();
        return centre.add(way.scale(DomeHands.RADIUS + 3 + 5 * frac(arm.index * 0.618)));
    }

    /**
     * The free arms while the dome is closed and nothing is being hunted: whatever comes at it is kept
     * off (see Screen); and whatever has struck at it more than a few times is gone for, as in hunting.
     */
    private static void keepOff(ServerLevel level, ArmsWielder w, Host host, long now) {
        Screen.command(level, w, host, now);
        List<LivingEntity> foes = new ArrayList<>();
        for (var it = host.blows.entrySet().iterator(); it.hasNext(); ) {
            var blow = it.next();
            if (!(level.getEntity(blow.getKey()) instanceof LivingEntity foe) || !foe.isAlive() || Ranges.gap(foe, w.body().position()) > Ranges.HUNT) {
                it.remove();
                continue;
            }
            if (blow.getValue() > 3) foes.add(foe);
        }
        for (Iterator<Fight> it = host.fights.values().iterator(); it.hasNext(); ) {
            Fight f = it.next();
            if (!(level.getEntity(f.target) instanceof LivingEntity l) || !l.isAlive() || !host.blows.containsKey(f.target)) {
                end(f);
                it.remove();
            }
        }
        if (now % 10 == 0 && !foes.isEmpty()) assignTo(level, w, host, now, foes);
        int index = 0;
        for (Fight f : host.fights.values()) {
            f.level = (int) Math.min(4, (now - f.since) / 80);
            script(level, w, host, f, index++, now);
        }
    }

    // ------------------------------------------------------------------ the closed dome

    /** A closed dome: in which world, about what point, whose. */
    record Dome(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> level, Vec3 centre, UUID owner, double keep, boolean shut) { }

    /** Whether this w stands inside their own shut dome (nothing reaches them there, and nothing moves them). */
    public static boolean shut(Entity player) {
        Dome d = DOMES.get(player.getUUID());
        return d != null && d.shut();
    }

    /**
     * Inside a shut dome no water, lava or any other fluid comes to its owner: whatever of it is within is
     * taken away (a waterlogged block let dry, a plant that only grows in water gone with it); none comes in from
     * outside afterward, as no block within changes but by its owner (see sealed).
     */
    private static void dry(ServerLevel level, ArmsWielder w, double keep) {
        Vec3 c = domeCentre(w.body());
        int r = (int) Math.ceil(keep);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        UUID before = acting;
        long beforeAt = actingAt;
        acting = w.id();
        actingAt = level.getGameTime();
        try {
            for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) {
                at.set(Mth.floor(c.x) + dx, Mth.floor(c.y) + dy, Mth.floor(c.z) + dz);
                double ox = at.getX() + 0.5 - c.x, oy = at.getY() + 0.5 - c.y, oz = at.getZ() + 0.5 - c.z;
                if (ox * ox + oy * oy + oz * oz > keep * keep || !level.isLoaded(at)) continue;
                var state = level.getBlockState(at);
                if (state.getFluidState().isEmpty()) continue;
                if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED))
                    level.setBlock(at, state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false), 3);
                else
                    level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
        } finally {
            acting = before;
            actingAt = beforeAt;
        }
    }

    /**
     * After everything in a world has moved this tick: whatever set the owner of a shut dome moving (a pull, a
     * shove, a gust, anything that would tell their client to go) is undone before it is told.
     */
    static void stayPut(ServerLevel level) {
        if (DOMES.isEmpty()) return;
        for (Dome d : DOMES.values()) {
            if (!d.shut() || d.level() != level.dimension()) continue;
            if (level.getPlayerByUUID(d.owner()) instanceof ServerPlayer owner && owner.hurtMarked) {
                owner.hurtMarked = false;
                owner.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    /** No blast reaches into a shut dome: its owner is not among what it hurts or throws. */
    static void blast(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
        if (DOMES.isEmpty()) return;
        event.getAffectedEntities().removeIf(e -> e instanceof ServerPlayer p && shut(p));
    }

    /** Closed domes, by owner; and when each owner last had something turned aside by theirs. */
    private static final Map<UUID, Dome> DOMES = new HashMap<>();
    private static final Map<UUID, Long> BLOCKED = new HashMap<>();
    /** Nothing comes nearer its owner than this; no block this near changes but by the owner's own doing. */
    /** How near its owner nothing comes, and how near no block changes, for a dome (by the one standing, else the open dome's). */
    static double keep(UUID owner) {
        Dome d = DOMES.get(owner);
        return d == null ? DomeHands.RADIUS - 1 : d.keep();
    }

    private static Vec3 domeCentre(Entity body) {
        return body.position().add(0, body.getBbHeight() * 0.5, 0);
    }

    /**
     * Whether a block lies sealed inside someone's closed dome, where no one but its owner changes
     * anything (fed by every write to a loaded chunk, so it costs nothing while no dome is closed).
     */
    public static boolean sealed(net.minecraft.world.level.Level level, BlockPos pos, Entity actor) {
        if (DOMES.isEmpty() || level.isClientSide) return false;
        for (Dome d : DOMES.values()) {
            if (d.level() != level.dimension()) continue;
            if (actor != null && actor.getUUID().equals(d.owner())) continue;
            // the owner breaking or placing a block themselves (the write comes straight after, this tick)
            if (actor == null && d.owner().equals(acting) && level.getGameTime() == actingAt) continue;
            double dx = pos.getX() + 0.5 - d.centre().x, dy = pos.getY() + 0.5 - d.centre().y, dz = pos.getZ() + 0.5 - d.centre().z;
            double seal = d.keep() + 1.5;
            if (dx * dx + dy * dy + dz * dz <= seal * seal) return true;
        }
        return false;
    }

    /** Whether a hit is the owner's own trouble (falling, drowning, starving, what they stand in), which no dome keeps out. */
    static boolean fromWithin(net.minecraft.world.damagesource.DamageSource source, ServerPlayer owner) {
        if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
        for (var type : List.of(net.minecraft.world.damagesource.DamageTypes.FALL, net.minecraft.world.damagesource.DamageTypes.DROWN,
                net.minecraft.world.damagesource.DamageTypes.STARVE, net.minecraft.world.damagesource.DamageTypes.IN_WALL,
                net.minecraft.world.damagesource.DamageTypes.FREEZE, net.minecraft.world.damagesource.DamageTypes.CRAMMING,
                net.minecraft.world.damagesource.DamageTypes.DRY_OUT, net.minecraft.world.damagesource.DamageTypes.ON_FIRE,
                net.minecraft.world.damagesource.DamageTypes.IN_FIRE, net.minecraft.world.damagesource.DamageTypes.LAVA,
                net.minecraft.world.damagesource.DamageTypes.HOT_FLOOR, net.minecraft.world.damagesource.DamageTypes.FLY_INTO_WALL)) {
            if (source.is(type)) return true;
        }
        Entity cause = source.getEntity(), direct = source.getDirectEntity();
        return cause == owner && (direct == null || direct == owner);
    }

    /** Who last broke or placed a block by hand, and when: their own dome lets them. */
    private static UUID acting;
    private static long actingAt = Long.MIN_VALUE;

    /** (Heard through {@link Ward}, which is on the event bus for it.) */
    static void breaking(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (!event.isCanceled() && event.getPlayer() instanceof ServerPlayer p && DOMES.containsKey(p.getUUID())) {
            acting = p.getUUID();
            actingAt = p.level().getGameTime();
        }
    }

    static void placing(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer p && DOMES.containsKey(p.getUUID())) {
            acting = p.getUUID();
            actingAt = p.level().getGameTime();
        }
    }

    /** Nothing from outside the dome hurts its owner: not a blow, not a shot, not a blast, not a beam. */
    static void attacked(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer owner) || !DOMES.containsKey(owner.getUUID())) return;
        if (fromWithin(event.getSource(), owner)) return;
        event.setCanceled(true);
        Warded.blocked(owner);
        long now = owner.level().getGameTime();
        // who struck at it, and how often (the free arms go for whoever keeps at it)
        Host struckHost = HOSTS.get(owner.getUUID());
        Entity striker = event.getSource().getEntity();
        if (struckHost != null && striker instanceof LivingEntity && striker != owner) struckHost.blows.merge(striker.getId(), 1, Integer::sum);
        Long last = BLOCKED.put(owner.getUUID(), now);
        if (last == null || now - last > 4) {
            ServerLevel level = owner.serverLevel();
            Vec3 c = domeCentre(owner);
            Vec3 from = event.getSource().getSourcePosition();
            double keep = keep(owner.getUUID());
            Vec3 at = from == null ? c.add(0, 4, 0) : c.add(from.subtract(c).normalize().scale(Math.max(1.5, keep - 1)));
            level.sendParticles(ParticleTypes.SQUID_INK, at.x, at.y, at.z, 24, 0.8, 0.8, 0.8, 0.08);
            level.playSound(null, BlockPos.containing(at), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 2.0F, 0.5F);
        }
    }

    /** Nor does anything from outside it push its owner about. */
    static void knocked(net.minecraftforge.event.entity.living.LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner && DOMES.containsKey(owner.getUUID())) event.setCanceled(true);
    }

    /**
     * Nothing gets through the dome. Whatever is shot or thrown is stopped at it (even one fast
     * enough to pass it between two ticks: where it will be next counts too); whatever lives is put
     * back outside it and stopped from coming in; anything else flying at it is turned back.
     */
    private static void shield(ServerLevel level, ArmsWielder w) {
        final double KEEP = keep(w.id());
        Vec3 centre = domeCentre(w.body());
        AABB box = new AABB(centre, centre).inflate(KEEP + 8);
        for (Entity e : level.getEntities(w.body(), box, e -> e.isAlive() && !e.isPassengerOfSameVehicle(w.body()))) {
            if (e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.ExperienceOrb) continue;
            Vec3 at = e.getBoundingBox().getCenter(), next = at.add(e.getDeltaMovement());
            Vec3 off = at.subtract(centre);
            double d = off.length();
            Vec3 out = d < 1.0E-4 ? new Vec3(1, 0, 0) : off.scale(1 / d);
            boolean entering = next.distanceTo(centre) < KEEP;
            if (e instanceof Projectile p) {
                if (p.getOwner() == w.body() || !(d < KEEP || entering)) continue;
                Vec3 hit = centre.add(out.scale(KEEP - 1));
                level.sendParticles(ParticleTypes.LARGE_SMOKE, hit.x, hit.y, hit.z, 6, 0.2, 0.2, 0.2, 0.02);
                level.playSound(null, BlockPos.containing(hit), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.2F, 0.6F);
                p.discard();
            } else if (e instanceof LivingEntity living) {
                // who the arms keep stays inside with them
                if (w.spares(living)) continue;
                if (d < KEEP) {
                    // back outside, at the edge, and on its way off
                    Vec3 edge = centre.add(out.scale(KEEP + 0.2)).subtract(0, e.getBbHeight() * 0.5, 0);
                    e.teleportTo(edge.x, edge.y, edge.z);
                    e.setDeltaMovement(out.scale(0.8).add(0, 0.2, 0));
                    e.hurtMarked = true;
                } else if (d < KEEP + 3) {
                    // coming no closer: whatever of its motion goes in is taken away
                    Vec3 v = e.getDeltaMovement();
                    double in = v.dot(out);
                    if (in < 0) {
                        e.setDeltaMovement(v.subtract(out.scale(in)).add(out.scale(0.1)));
                        e.hurtMarked = true;
                    }
                }
            } else if (shut(w.body()) && d < KEEP) {
                // a shut dome: nothing at all within but its owner (a lingering cloud is blown apart; the rest put out)
                if (e instanceof net.minecraft.world.entity.AreaEffectCloud) { e.discard(); continue; }
                e.setPos(centre.add(out.scale(KEEP + 0.2)).subtract(0, e.getBbHeight() * 0.5, 0));
                e.setDeltaMovement(out.scale(Math.max(0.5, e.getDeltaMovement().length())));
                e.hurtMarked = true;
            } else if (e.getDeltaMovement().lengthSqr() > 0.0025 && (d < KEEP || entering)) {
                Vec3 v = e.getDeltaMovement();
                e.setDeltaMovement(out.scale(Math.max(0.5, v.length())));
                if (d < KEEP) e.setPos(centre.add(out.scale(KEEP + 0.2)).subtract(0, e.getBbHeight() * 0.5, 0));
                e.hurtMarked = true;
            }
        }
    }

    // ------------------------------------------------------------------ tearing the world apart

    private static void ravage(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now, int[] budget) {
        if (arm.temper == Temper.PLAYER) play(level, w, host, arm, now, budget);
        else destroy(level, w, host, arm, now);
    }

    /** A spot on the ground at a random way round its owner, so far off. */
    private static Vec3 somewhere(ServerLevel level, ArmsWielder w, double near, double far) {
        Vec3 from = w.body().position();
        double angle = level.random.nextDouble() * Mth.TWO_PI;
        double d = near + level.random.nextDouble() * (far - near);
        return ground(level, from.add(Math.cos(angle) * d, 0, Math.sin(angle) * d), from.y);
    }

    /**
     * A destroying arm: drives its fist down into the ground and opens a pit all the way to the
     * bottom of the world; or rakes through the ground, its solid hand tearing a tunnel that goes
     * ever deeper; or, now and then, rises high and splits the ground open in a vast crater.
     */
    private static void destroy(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now) {
        switch (arm.task) {
            case 0 -> { // choosing what to break
                arm.grip = Grip.OPEN;
                arm.goal = rest(w, arm, now, 0.8);
                if (arm.cooldown > 0) {
                    arm.cooldown--;
                    return;
                }
                if ((now + arm.index) % 6 != 0) return;
                double roll = level.random.nextDouble();
                boolean pits = host.pits.size() < PITS_MAX && CraterCarver.running() < 24;
                if (pits && roll < 0.12 && now - host.quakeAt >= QUAKE_COOLDOWN) {
                    arm.act = Act.QUAKE;
                    host.quakeAt = now;
                    arm.spot = somewhere(level, w, 56, 100);
                } else if (pits && roll < 0.55) {
                    arm.act = Act.PUNCH;
                    arm.spot = somewhere(level, w, 20, 80);
                } else {
                    arm.act = Act.RAKE;
                    // into the ground at the start of the rake, some way down already
                    arm.spot = somewhere(level, w, 12, 56).subtract(0, 2 + level.random.nextInt(10), 0);
                }
                arm.task = 1;
                arm.timer = 60;
                arm.grip = Grip.REACH;
            }
            case 1 -> { // going there: high over it to strike down, or for a rake into the ground
                Vec3 to = arm.act == Act.RAKE ? arm.spot : arm.spot.add(0, arm.act == Act.QUAKE ? 30 : 10, 0);
                arm.goal = to;
                if (--arm.timer > 0 && arm.tip.distanceTo(to) > 2) return;
                arm.grip = Grip.FIST;
                if (arm.act == Act.RAKE) {
                    arm.task = 2;
                    arm.timer = 60 + level.random.nextInt(40);
                    // outward from the owner, give or take
                    Vec3 out = arm.spot.subtract(w.body().position()).multiply(1, 0, 1);
                    double a = Math.atan2(out.z, out.x) + (level.random.nextDouble() - 0.5) * Math.PI * 0.6;
                    arm.sweep = new Vec3(Math.cos(a), 0, Math.sin(a));
                } else {
                    arm.task = 3;
                    arm.timer = arm.act == Act.QUAKE ? 16 : 10;
                }
            }
            case 2 -> { // raking through the ground, deeper as it goes (no floor but the world's)
                double floor = level.getMinBuildHeight() + 2;
                arm.spot = arm.spot.add(arm.sweep.scale(2.0));
                arm.spot = new Vec3(arm.spot.x, Math.max(floor, arm.spot.y - 0.18), arm.spot.z);
                arm.goal = arm.spot;
                if (--arm.timer <= 0) {
                    arm.task = 0;
                    arm.cooldown = 10;
                }
            }
            case 3 -> { // driving down into it
                arm.goal = arm.spot.subtract(0, 6, 0);
                if (--arm.timer <= 0 || arm.tip.y <= arm.spot.y) {
                    pit(level, host, arm);
                    arm.task = 4;
                    arm.timer = 14;
                }
            }
            case 4 -> { // pulling out again
                arm.goal = arm.spot.add(0, 10, 0);
                arm.grip = Grip.OPEN;
                if (--arm.timer <= 0) {
                    arm.task = 0;
                    arm.cooldown = arm.act == Act.QUAKE ? 60 : 20;
                }
            }
            default -> arm.task = 0;
        }
    }

    /**
     * Where a fist came down: a pit opening all the way to the bottom of the world, a funnel whose
     * walls rise to the surface at its rim (vast, for an earthquake). Never where the owner is,
     * wherever they go while it opens.
     */
    private static void pit(ServerLevel level, Host host, Arm arm) {
        BlockPos centre = BlockPos.containing(arm.spot);
        boolean quake = arm.act == Act.QUAKE;
        level.playSound(null, centre, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, quake ? 8.0F : 3.0F, quake ? 0.3F : 0.5F);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, arm.spot.x, arm.spot.y, arm.spot.z, quake ? 4 : 1, quake ? 6 : 1.5, 1, quake ? 6 : 1.5, 0);
        if (Limbo.isLimbo(level)) { // regions there are kept block by block
            queueCut(host, centre, 7);
            return;
        }
        int radius = quake ? 36 + level.random.nextInt(24) : 9 + level.random.nextInt(8);
        int depth = Math.max(8, centre.getY() - level.getMinBuildHeight());
        UUID owner = host.owner;
        host.pits.add(CraterCarver.startPit(level, centre, radius, depth, quake ? 40 : 14, () -> {
            Entity o = level.getEntity(owner);
            return o != null ? o.position().add(0, 1, 0) : null;
        }, SPARE + 1, Legion::kept));
    }

    /**
     * What no arm breaks in passing: what holds things (chests and the like) and the hearts of living
     * trees. (What cannot be broken is spared in passing too; only what is aimed at on purpose is taken.)
     */
    static boolean kept(BlockState state) {
        return state.hasBlockEntity() || state.is(ModFlora.ANCESTRAL_HEART.get());
    }

    /**
     * A playing arm: pulls up a building or a tree whole (or a lump of the ground, where there is
     * none), or picks up a creature; turns it about and looks at it; tosses it to another playing
     * hand, and that one to another; and at last sets it down again somewhere else, upside down or
     * turned about, or on the heap of what the others set down, or flings it far away. A creature
     * is set down gently, or batted off.
     */
    private static void play(ServerLevel level, ArmsWielder w, Host host, Arm arm, long now, int[] budget) {
        switch (arm.task) {
            case 0 -> { // looking for something to play with
                arm.grip = Grip.OPEN;
                arm.passes = 0;
                arm.goal = rest(w, arm, now, 0.85);
                if (arm.cooldown > 0) {
                    arm.cooldown--;
                    return;
                }
                if ((now + arm.index) % 10 != 0) return;
                LivingEntity toy = level.random.nextFloat() < 0.45F ? toy(level, w, host, 48) : null;
                if (toy != null) {
                    arm.act = Act.MOB;
                    setTarget(arm, toy);
                } else {
                    if (HELD_MAX - held(host) < 40) return; // the hands are full enough
                    arm.act = Act.GRAB;
                    arm.spot = somewhere(level, w, 12, 52);
                }
                arm.task = 1;
                arm.timer = 60;
                arm.grip = Grip.REACH;
            }
            case 1 -> { // reaching for it
                if (arm.act == Act.MOB) {
                    LivingEntity toy = target(arm);
                    if (toy == null || !toy.isAlive() || taken(host, toy) || --arm.timer <= 0) {
                        reset(arm, 10);
                        return;
                    }
                    arm.goal = toy.position().add(0, toy.getBbHeight() * 0.5, 0);
                    if (arm.tip.distanceTo(arm.goal) < Ranges.GRAB_TOUCH + toy.getBbWidth() && Ranges.holdable(toy)) {
                        arm.held = toy;
                        arm.targetId = -1;
                        arm.grip = Grip.HOLD;
                        arm.task = 2;
                        arm.timer = 25 + level.random.nextInt(25);
                        level.playSound(null, toy.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.5F, 0.5F);
                    }
                    return;
                }
                arm.goal = arm.spot.add(0, 1, 0);
                if (--arm.timer <= 0) {
                    reset(arm, 10);
                    return;
                }
                if (arm.tip.distanceTo(arm.goal) > 2.5) return;
                arm.cluster = lift(level, host, w, BlockPos.containing(arm.spot.add(0, 0.5, 0)), budget);
                if (arm.cluster == null) {
                    reset(arm, 10);
                    return;
                }
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> w.body()),
                        LegionClusterPacket.of(w.body().getId(), arm.index, arm.cluster));
                level.playSound(null, BlockPos.containing(arm.tip), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.PLAYERS, 1.6F, 0.5F);
                arm.grip = Grip.HOLD;
                arm.task = 2;
                arm.timer = 30 + level.random.nextInt(30);
            }
            case 2 -> { // turning it about high up, shaking it, looking at it
                if (arm.cluster == null && (arm.held == null || !arm.held.isAlive())) {
                    reset(arm, 10);
                    return;
                }
                arm.grip = Grip.HOLD;
                double a = now * 0.07 + arm.index;
                arm.goal = arm.root.add(Math.cos(a) * 5, arm.length * 0.9 + Math.sin(now * 0.3 + arm.index) * 1.5, Math.sin(a) * 5);
                if (--arm.timer > 0) return;
                Arm catcher = arm.passes < 2 + arm.index % 3 ? catcher(level, host, arm) : null;
                if (catcher != null) toss(level, host, arm, catcher);
                else finale(level, w, host, arm);
            }
            case 3 -> { // waiting for what it tossed to come down in the other hand
                arm.goal = rest(w, arm, now, 0.9);
                arm.grip = Grip.OPEN;
                if (--arm.timer <= 0) reset(arm, 10);
            }
            case 4 -> { // where the toss will come down, hand open for it
                Flight f = null;
                for (Flight g : host.flights) if (g.to == arm) f = g;
                if (f == null || --arm.timer <= 0) {
                    reset(arm, 5);
                    return;
                }
                arm.goal = f.end;
                arm.grip = Grip.REACH;
            }
            case 5 -> { // carrying a piece to where it will be set down
                if (arm.cluster == null) {
                    reset(arm, 10);
                    return;
                }
                arm.grip = Grip.HOLD;
                Vec3 over = arm.spot.add(0, height(arm.cluster) * 0.5 + 2, 0);
                arm.goal = over;
                if (--arm.timer <= 0 || arm.tip.distanceTo(over) < 2) {
                    plant(level, host, arm, arm.act == Act.STACK);
                    reset(arm, 15);
                }
            }
            case 6 -> { // putting the creature down, gently
                if (arm.held == null || !arm.held.isAlive()) {
                    reset(arm, 10);
                    return;
                }
                arm.goal = arm.spot.add(0, arm.held.getBbHeight() * 0.5 + 0.4, 0);
                if (--arm.timer <= 0 || arm.tip.distanceTo(arm.goal) < 1.2) {
                    Entity e = arm.held;
                    arm.held = null;
                    host.struck.put(e.getId(), level.getGameTime());
                    e.setDeltaMovement(Vec3.ZERO);
                    e.fallDistance = 0;
                    e.hurtMarked = true;
                    reset(arm, 20);
                }
            }
            default -> reset(arm, 0);
        }
    }

    /** The end of a game: what the hand holds is set down, heaped, flung or batted away. */
    private static void finale(ServerLevel level, ArmsWielder w, Host host, Arm arm) {
        double roll = level.random.nextDouble();
        Vec3 away = arm.tip.subtract(w.body().position()).multiply(1, 0, 1);
        away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
        if (arm.cluster != null) {
            if (roll < 0.25) {
                release(level, host, arm, away.scale(2.8).add(0, 0.9, 0));
                level.playSound(null, BlockPos.containing(arm.tip), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 2.0F, 0.5F);
                reset(arm, 20);
                return;
            }
            if (roll < 0.6) {
                arm.act = Act.PLANT;
                arm.spot = somewhere(level, w, 16, 56);
            } else {
                arm.act = Act.STACK;
                if (host.tower == null || host.tower.distanceTo(w.body().position()) > 90) {
                    host.tower = somewhere(level, w, 22, 40);
                }
                arm.spot = top(level, host.tower);
            }
            arm.task = 5;
            arm.timer = 60;
        } else if (arm.held != null) {
            if (roll < 0.3) {
                Entity e = arm.held;
                arm.held = null;
                host.struck.put(e.getId(), level.getGameTime());
                e.setDeltaMovement(away.scale(1.8).add(0, 1.2, 0));
                e.hurtMarked = true;
                level.playSound(null, e.blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.PLAYERS, 1.5F, 0.8F);
                reset(arm, 20);
                return;
            }
            arm.spot = somewhere(level, w, 6, 24);
            arm.task = 6;
            arm.timer = 50;
        } else {
            reset(arm, 10);
        }
    }

    /** The top of the heap (or the ground where it will be). */
    private static Vec3 top(ServerLevel level, Vec3 at) {
        int x = Mth.floor(at.x), z = Mth.floor(at.z);
        if (!level.isLoaded(new BlockPos(x, 0, z))) return at;
        return new Vec3(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 0.3, z + 0.5);
    }

    /** A creature to play with: as one to hunt, and not in a hand or in the air already. */
    private static LivingEntity toy(ServerLevel level, ArmsWielder w, Host host, double range) {
        return prey(level, w, host, range, false);
    }

    /** Another playing hand with nothing to do just now, to toss to (or none). */
    private static Arm catcher(ServerLevel level, Host host, Arm from) {
        int n = host.arms.length, start = level.random.nextInt(n);
        for (int k = 0; k < n; k++) {
            Arm a = host.arms[(start + k) % n];
            if (a != from && a.temper == Temper.PLAYER && a.task == 0 && a.cluster == null && a.held == null) return a;
        }
        return null;
    }

    /** Up and over to the other hand, which opens where it will come down. */
    private static void toss(ServerLevel level, Host host, Arm from, Arm to) {
        Vec3 end = to.root.add(0, to.length * 0.8, 0);
        double d = from.tip.distanceTo(end);
        int duration = Mth.clamp((int) (d / 1.4), 12, 30);
        Entity entity = from.held;
        from.held = null; // the creature flies now; a piece stays the hand's (drawn where it flies) until caught
        host.flights.add(new Flight(from, to, from.cluster, entity, from.tip, end, 4 + d * 0.3, duration, from.passes + 1));
        from.task = 3;
        from.timer = duration + 5;
        from.grip = Grip.OPEN;
        to.task = 4;
        to.timer = duration + 20;
        to.grip = Grip.REACH;
        to.act = entity != null ? Act.MOB : Act.GRAB;
        level.playSound(null, BlockPos.containing(from.tip), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.6F, 1.3F);
    }

    /** What is in the air between hands goes on its way; what reaches the other hand is caught. */
    private static void fly(ServerLevel level, Host host) {
        for (Iterator<Flight> it = host.flights.iterator(); it.hasNext(); ) {
            Flight f = it.next();
            f.t++;
            double u = Math.min(1, f.t / (double) f.duration);
            f.at = f.position(u);
            if (f.entity != null) {
                if (!f.entity.isAlive()) {
                    it.remove();
                    continue;
                }
                f.entity.teleportTo(f.at.x, f.at.y - f.entity.getBbHeight() * 0.5, f.at.z);
                f.entity.setDeltaMovement(Vec3.ZERO);
                f.entity.fallDistance = 0;
                f.entity.hurtMarked = true;
            }
            if (u < 1) continue;
            it.remove();
            Arm to = f.to;
            if (to.task != 4) { // nobody there to catch it any more
                if (f.cluster != null && f.from.cluster == f.cluster) smash(level, host, f.from, f.at);
                continue;
            }
            if (f.cluster != null) {
                if (f.from.cluster != f.cluster) continue;
                Cluster c = empty(level, host, f.from);
                to.cluster = c;
                LivingEntity owner = host.wielder.body();
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner),
                        LegionClusterPacket.of(owner.getId(), to.index, c));
            } else if (f.entity != null) {
                to.held = f.entity;
            }
            to.tip = f.at;
            to.passes = f.passes;
            to.task = 2;
            to.timer = 15 + level.random.nextInt(20);
            to.grip = Grip.HOLD;
            level.playSound(null, BlockPos.containing(f.at), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.5F, 0.6F);
        }
    }

    /** Blocks the legion holds now, in hands and in the air. */
    private static int held(Host host) {
        int n = 0;
        for (Arm a : host.arms) if (a.cluster != null) n += a.cluster.states.size();
        return n;
    }

    private static double height(Cluster cluster) {
        double low = 0, high = 0;
        for (Vec3 o : cluster.offsets) {
            low = Math.min(low, o.y);
            high = Math.max(high, o.y);
        }
        return high - low + 1;
    }

    /** Whether a block may be torn out: real, breakable, holding nothing, not kept, and not too near the owner. */
    private static boolean tearable(BlockState state, BlockPos pos, ServerLevel level, Vec3 owner) {
        if (state.isAir() || kept(state) || state.getDestroySpeed(level, pos) < 0) return false;
        if (!state.getFluidState().isEmpty() && state.getBlock() instanceof LiquidBlock) return false;
        if (pos.getCenter().distanceTo(owner) <= SPARE) return false;
        return LimboProtection.allowed(level, pos, LimboProtection.actor());
    }

    /** Whether a block is something built or grown, not the ground itself: what a playing hand pulls up whole. */
    static boolean built(BlockState s) {
        if (s.isAir() || s.canBeReplaced() || s.getBlock() instanceof LiquidBlock) return false;
        return !(s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER)
                || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE)
                || s.is(BlockTags.NYLIUM) || s.is(Tags.Blocks.ORES) || s.is(Tags.Blocks.GRAVEL) || s.is(Tags.Blocks.END_STONES)
                || s.is(Tags.Blocks.SANDSTONE) || s.is(Blocks.CLAY) || s.is(Blocks.BEDROCK) || s.is(Blocks.CALCITE)
                || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.OBSIDIAN));
    }

    /** A building or a tree near a spot, whole (or as much of it as one hand takes), or a lump of the ground. */
    private static Cluster lift(ServerLevel level, Host host, ArmsWielder w, BlockPos at, int[] budget) {
        int room = Math.min(CLUSTER_MAX, HELD_MAX - held(host));
        if (room < 20) return null;
        try (TerrainBatch batch = new TerrainBatch(level)) {
            BlockPos seed = builtNear(batch, at);
            Cluster c = seed == null ? null : structure(level, host, w, batch, seed, room, budget);
            return c != null ? c : wrench(level, host, w, batch, at.below(2), 3.6, room, budget);
        }
    }

    /** The nearest built block about a spot, or null. */
    private static BlockPos builtNear(TerrainBatch batch, BlockPos at) {
        BlockPos best = null;
        int bestD = Integer.MAX_VALUE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -8; dx <= 8; dx++)
            for (int dz = -8; dz <= 8; dz++)
                for (int dy = -4; dy <= 12; dy++) {
                    int d = dx * dx + dy * dy + dz * dz;
                    if (d >= bestD) continue;
                    pos.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (built(batch.state(pos))) {
                        bestD = d;
                        best = pos.immutable();
                    }
                }
        return best;
    }

    /** Everything built that touches the seed, gone over outward from it, taken up together. */
    private static Cluster structure(ServerLevel level, Host host, ArmsWielder w, TerrainBatch batch, BlockPos seed, int room, int[] budget) {
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        List<BlockPos> found = new ArrayList<>();
        queue.add(seed);
        seen.add(seed.asLong());
        Vec3 owner = w.body().position();
        while (!queue.isEmpty() && found.size() < room && seen.size() < 20000) {
            BlockPos p = queue.poll();
            BlockState s = batch.state(p);
            if (!built(s) || !tearable(s, p, level, owner)) continue;
            found.add(p);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos n = p.offset(dx, dy, dz);
                        if (Math.abs(n.getX() - seed.getX()) > 24 || Math.abs(n.getZ() - seed.getZ()) > 24
                                || Math.abs(n.getY() - seed.getY()) > 32) continue;
                        if (seen.add(n.asLong())) queue.add(n);
                    }
        }
        if (found.size() < 6) return null;
        long sx = 0, sy = 0, sz = 0;
        for (BlockPos p : found) {
            sx += p.getX();
            sy += p.getY();
            sz += p.getZ();
        }
        int cx = (int) Math.round(sx / (double) found.size()), cy = (int) Math.round(sy / (double) found.size()), cz = (int) Math.round(sz / (double) found.size());
        Cluster cluster = new Cluster(++host.clusters);
        for (BlockPos p : found) {
            BlockState s = batch.state(p);
            if (batch.remove(p, s)) {
                budget[0]--;
                cluster.states.add(s);
                cluster.offsets.add(new Vec3(p.getX() - cx, p.getY() - cy, p.getZ() - cz));
            }
        }
        return cluster.states.isEmpty() ? null : cluster;
    }

    /** Small impact craters are completed immediately under their own removal limit. */
    private static void carve(ServerLevel level, TerrainBatch batch, BlockPos centre, double radius, int[] budget, Vec3 owner) {
        RavageCut cut = new RavageCut(centre, Mth.ceil(radius));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (budget[0] > 0 && cut.next(pos)) {
            if (pos.distSqr(centre) > radius * radius) continue;
            BlockState state = batch.state(pos);
            if (!tearable(state, pos, level, owner)) continue;
            if (batch.remove(pos, state)) {
                budget[0]--;
                if (batch.particle()) level.sendParticles(ParticleTypes.LARGE_SMOKE,
                        pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, 1, .2, .2, .2, .01);
            }
        }
    }

    private static void queueCut(Host host, BlockPos centre, int radius) {
        if (host.cuts.size() < CUT_QUEUE_LIMIT) host.cuts.addLast(new RavageCut(centre, radius));
    }

    /** Finish queued cuts without loading chunks or restarting a partially excavated sphere. */
    private static void excavate(ServerLevel level, Host host, TerrainBatch batch, int[] budget, Vec3 owner, long deadline) {
        int scanned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (budget[0] > 0 && scanned < SCAN_BUDGET && !host.cuts.isEmpty()) {
            if ((scanned & 31) == 0 && System.nanoTime() >= deadline) return;
            RavageCut cut = host.cuts.peekFirst();
            if (!cut.next(pos)) {
                host.cuts.removeFirst();
                continue;
            }
            scanned++;
            if (!cut.contains(pos)) continue;
            BlockState state = batch.state(pos);
            if (!tearable(state, pos, level, owner)) continue;
            if (batch.remove(pos, state)) {
                budget[0]--;
                if (batch.particle()) level.sendParticles(ParticleTypes.LARGE_SMOKE,
                        pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, 1, .2, .2, .2, .01);
            }
        }
    }

    /** A ball of the world wrenched out of the ground into a hand, or null if there is nothing there to take. */
    private static Cluster wrench(ServerLevel level, Host host, ArmsWielder w, TerrainBatch batch, BlockPos centre, double r, int room, int[] budget) {
        Cluster cluster = new Cluster(++host.clusters);
        int ri = Mth.ceil(r);
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dy = -ri; dy <= ri; dy++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r * r || cluster.states.size() >= room) continue;
                    BlockPos pos = centre.offset(dx, dy, dz);
                    BlockState state = batch.state(pos);
                    if (!tearable(state, pos, level, w.body().position())) continue;
                    if (batch.remove(pos, state)) {
                        budget[0]--;
                        cluster.states.add(state);
                        cluster.offsets.add(new Vec3(dx, dy, dz));
                    }
                }
            }
        }
        return cluster.states.isEmpty() ? null : cluster;
    }

    /** The hand is empty again: clients stop drawing the piece in it. */
    private static Cluster empty(ServerLevel level, Host host, Arm arm) {
        Cluster cluster = arm.cluster;
        arm.cluster = null;
        arm.grip = Grip.OPEN;
        LivingEntity owner = host.wielder.body();
        if (cluster != null) {
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), LegionClusterPacket.gone(owner.getId(), arm.index));
        }
        return cluster;
    }

    /**
     * A piece flung away: a few of its blocks fly on as falling blocks and come to rest where they
     * land; the rest crumbles to dust (a hundred falling blocks at once is a hundred things to
     * move, collide and draw, every tick).
     */
    private static void release(ServerLevel level, Host host, Arm arm, Vec3 velocity) {
        Cluster cluster = empty(level, host, arm);
        if (cluster == null) return;
        int n = cluster.states.size(), step = Math.max(1, n / THROWN_PER_PIECE);
        for (int i = 0; i < n && host.thrown.size() < FALLING_MAX; i += step) {
            BlockPos at = BlockPos.containing(arm.tip.add(cluster.offsets.get(i)));
            if (!level.isLoaded(at) || !level.getBlockState(at).isAir()) continue;
            FallingBlockEntity falling = FallingBlockEntity.fall(level, at, cluster.states.get(i));
            ArmLoot.markProjectile(falling, host.owner);
            falling.dropItem = false;
            falling.setHurtsEntities(2.0F, 40);
            falling.setDeltaMovement(velocity.add((level.random.nextDouble() - 0.5) * 0.4, 0, (level.random.nextDouble() - 0.5) * 0.4));
            host.thrown.add(falling);
        }
        level.sendParticles(ParticleTypes.LARGE_SMOKE, arm.tip.x, arm.tip.y, arm.tip.z, 12, 1.0, 1.0, 1.0, 0.05);
    }

    /** A piece beaten down: its blocks heaped where it lands, in one go (no falling blocks at all). */
    private static void smash(ServerLevel level, Host host, Arm arm, Vec3 where) {
        Cluster cluster = empty(level, host, arm);
        if (cluster == null) return;
        Vec3 spare = host.wielder.body().position();
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int i = 0; i < cluster.states.size(); i++) {
                Vec3 o = cluster.offsets.get(i);
                // flattened into a mound where it hits
                BlockPos at = BlockPos.containing(where.add(o.x * 1.3, o.y * 0.5 + 0.5, o.z * 1.3));
                if (at.getCenter().distanceTo(spare) > SPARE && level.isLoaded(at) && batch.state(at).isAir()) batch.set(at, cluster.states.get(i));
            }
        }
        level.sendParticles(ParticleTypes.EXPLOSION, where.x, where.y, where.z, 2, 1.0, 0.3, 1.0, 0);
    }

    /**
     * A piece set down whole somewhere else: turned about, and (unless heaped) maybe upside down,
     * its lowest blocks on the ground. Only into air or what anything may replace, never where the
     * owner is.
     */
    private static void plant(ServerLevel level, Host host, Arm arm, boolean upright) {
        Cluster cluster = empty(level, host, arm);
        if (cluster == null) return;
        Vec3 spare = host.wielder.body().position();
        Rotation turn = Rotation.values()[level.random.nextInt(4)];
        boolean flip = !upright && level.random.nextBoolean();
        double low = Double.MAX_VALUE;
        for (Vec3 o : cluster.offsets) low = Math.min(low, flip ? -o.y : o.y);
        BlockPos base = BlockPos.containing(arm.spot.x, arm.spot.y + 0.5, arm.spot.z);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int i = 0; i < cluster.states.size(); i++) {
                Vec3 o = cluster.offsets.get(i);
                int x = (int) Math.round(o.x), z = (int) Math.round(o.z);
                int y = (int) Math.round((flip ? -o.y : o.y) - low);
                int rx = switch (turn) {
                    case CLOCKWISE_90 -> -z;
                    case CLOCKWISE_180 -> -x;
                    case COUNTERCLOCKWISE_90 -> z;
                    default -> x;
                };
                int rz = switch (turn) {
                    case CLOCKWISE_90 -> x;
                    case CLOCKWISE_180 -> -z;
                    case COUNTERCLOCKWISE_90 -> -x;
                    default -> z;
                };
                BlockPos at = base.offset(rx, y, rz);
                if (level.isOutsideBuildHeight(at) || !level.isLoaded(at) || at.getCenter().distanceTo(spare) <= SPARE) continue;
                if (!batch.state(at).canBeReplaced()) continue;
                batch.set(at, cluster.states.get(i).rotate(turn));
            }
        }
        level.playSound(null, base, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.4F, 0.4F);
        level.sendParticles(ParticleTypes.CLOUD, arm.spot.x, arm.spot.y + 1, arm.spot.z, 16, 2.0, 0.5, 2.0, 0.02);
    }

    // ------------------------------------------------------------------ telling the clients

    private static void sync(ArmsWielder w, Host host) {
        long now = w.level().getGameTime();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> w.body()), LegionPacket.of(w.body().getId(), host, (float) grown(host, now)));
    }

    /** What a snapshot needs of an arm (for the packet): root, hand, grip, and where what it holds is. */
    public static float[] snapshot(Object hostObject, Vec3 anchor) {
        Host host = (Host) hostObject;
        ensureArms(host);
        int n = host.arms.length;
        // (and, last, how many arms the legion has in all, out or not: where each comes out of depends on it)
        float[] out = new float[n * STRIDE + 6];
        out[n * STRIDE + 5] = host.wielder.arms();
        // after the arms: the last heavy blow (where, how heavy, its number), for the view to shake
        Vec3 blow = host.impactAt == null ? anchor : host.impactAt;
        out[n * STRIDE] = (float) (blow.x - anchor.x);
        out[n * STRIDE + 1] = (float) (blow.y - anchor.y);
        out[n * STRIDE + 2] = (float) (blow.z - anchor.z);
        out[n * STRIDE + 3] = host.impactPower;
        out[n * STRIDE + 4] = host.impactSerial;
        for (int i = 0; i < n; i++) {
            Arm a = host.arms[i];
            Vec3 piece = a.tip;
            if (a.cluster != null) for (Flight f : host.flights) if (f.from == a && f.cluster == a.cluster) piece = f.at;
            int o = i * STRIDE;
            out[o] = (float) (a.root.x - anchor.x);
            out[o + 1] = (float) (a.root.y - anchor.y);
            out[o + 2] = (float) (a.root.z - anchor.z);
            out[o + 3] = (float) (a.tip.x - anchor.x);
            out[o + 4] = (float) (a.tip.y - anchor.y);
            out[o + 5] = (float) (a.tip.z - anchor.z);
            out[o + 6] = a.grip.ordinal();
            out[o + 7] = (float) (piece.x - anchor.x);
            out[o + 8] = (float) (piece.y - anchor.y);
            out[o + 9] = (float) (piece.z - anchor.z);
        }
        return out;
    }

    /** Entity ids keep each captive attached to the same interpolated hand on clients. */
    public static int[] captives(Object hostObject) {
        Host host = (Host) hostObject;
        ensureArms(host);
        int[] ids = new int[host.arms.length];
        for (int i = 0; i < ids.length; i++) {
            Entity captive = host.arms[i].held;
            ids[i] = captive != null && captive.isAlive() ? captive.getId() : -1;
        }
        return ids;
    }

    public static Vec3 anchorOf(Object hostObject) {
        return ((Host) hostObject).anchor;
    }

    public static int behaviorOf(Object hostObject) {
        return ((Host) hostObject).behavior.ordinal();
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        // (whoever wields it: a player, or anything else with a legion)
        if (event.getEntity() instanceof ServerPlayer viewer) {
            Entity owner = event.getTarget();
            Host host = HOSTS.get(owner.getUUID());
            if (host != null) {
                long now = owner.level().getGameTime();
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer),
                        LegionPacket.of(owner.getId(), host, (float) grown(host, now)));
            }
        }
    }

    /** A viewer who stops seeing a legion's owner is told it is gone, or their copy would hang in the air for good. */
    @SubscribeEvent
    public static void untracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && HOSTS.containsKey(event.getTarget().getUUID())) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), LegionPacket.gone(event.getTarget().getId()));
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        PREPARED_ORDERS.clear();
        HOSTS.clear();
        DOMES.clear();
        BLOCKED.clear();
    }

}
