package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The hand: one giant arm of shadow out of a tear in the air behind its owner's shoulder, that
 * reaches for the creature its owner looks at, closes round its middle and holds it up before
 * them. Then its owner chooses what it does with it, and it does it brutally:
 *
 * <ul>
 *   <li>hurls it, so hard that it bores through the ground in its way until it has spent itself,
 *       and bursts a crater where it stops;</li>
 *   <li>drives it into the ground, and on down through it, a shaft deep under the surface, with the
 *       ground thrown up out of the hole;</li>
 *   <li>beats it against the ground, again and again, here and there all round, each blow opening
 *       a crater and throwing blocks into the air (and then holds it up again, to choose once more).</li>
 * </ul>
 *
 * <p>Nothing near its owner is broken. Clients draw it as they draw one arm of the legion (sent
 * under a number of its own, so a legion and a hand can stand together).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Grasp {
    /** What the hand does with what it holds, in the order the choosing goes round. */
    public enum Fate { HURL, SLAM, BEAT, CRUSH, BEATDOWN, PLACE, COLLIDE, PILE, DISARM }

    /** How far it reaches for what its owner looks at; ticks to grow and to fade; how long it waits holding. */
    private static final double REACH = 48;
    private static final int GROW = 8, HOLD_MAX = 20 * 60;
    /** Nothing within this of the owner is broken. */
    private static final double SPARE = 5.0;
    /** Blows in a beating; how far down a creature is driven at least, and at most. */
    private static final int BLOWS = 8, DRIVE_MIN = 18, DRIVE_MAX = 30;
    /** Squeezes in a crushing, and ticks each takes (tightening, the blow, easing off a little). */
    private static final int SQUEEZES = 4, SQUEEZE_TICKS = 12;
    /** Blocks thrown into the air at once, all told (each is a thing to move and draw). */
    private static final int DEBRIS_MAX = 96;
    /** The most hands out at once; ticks between one hand and the next doing what was chosen (a wave, not a block). */
    public static final int MOST = 16;
    private static final int WAVE = 3;
    /** Ticks V is held before what the gaze crosses is taken as it goes (a tap takes only what it is on). */
    private static final int SWEEP_AFTER = 3, SWEEP_MAX = 20 * 30;
    /**
     * Two taps of V this near (ticks) start a sweep that goes on without V held, until V again (for those who
     * cannot turn while holding a key: a touchpad stops while one is down); and so a tap with hands out waits
     * this long to be sure it is not the first of two; and how long such a sweep goes on at most.
     */
    private static final int DOUBLE = 7, LATCH_MAX = 20 * 60;
    /** How wide the fan of held things before its owner opens at most (radians). */
    private static final double FAN = Math.toRadians(140);

    /** Things a hand does with what it has held a long while, for fun. */
    enum Play { NONE, CHIN, PAT, RUB, CATCH, TWIRL, SHAKE, DISARM }

    private enum Task { REACH, HOLD, WIND, HURL, RAISE, SLAM, DRIVE, BEAT, CRUSH, CARRY, LOWER, CLASH, GONE }

    private static final class Hand {
        Vec3 root, tip, goal;
        Task task = Task.REACH;
        int timer, blows, phase;
        Entity held;
        int targetId = -1;
        Fate fate = Fate.PLACE; // what is taken is set down unless something else is chosen
        Legion.Grip grip = Legion.Grip.REACH;
        final long born;
        long fading = -1;
        Vec3 spot = Vec3.ZERO;
        double floor;
        /** How tight the fist is on what it crushes (0 holding, 1 crushed flat), as the clients draw it. */
        double squeeze;
        /** Held a long while, waiting: since when; what is being done with it for fun (and until when); when the next may be. */
        long heldSince = -1;
        Play play = Play.NONE;
        long playFrom, playUntil, nextPlay;
        /** Another hand come to play (to pet it, or to toss it back and forth): where it comes from and is, how big; 0 if none. */
        Vec3 helperRoot = Vec3.ZERO, helperTip = Vec3.ZERO, helperGoal = Vec3.ZERO;
        double helperLen;
        Legion.Grip helperGrip = Legion.Grip.OPEN;
        /** Which hand has it, tossed back and forth (0 this one, 1 the other, -1 in the air); where it is, if not in this hand. */
        int holder;
        Vec3 heldAt;
        /** Where it was let go of, thrown in a game of catch. */
        Vec3 tossFrom;
        /** Where what it holds is kept this tick (put back there once everything has moved: see pin). */
        Vec3 pinned;
        /** Where it is held instead of before its owner (out in the open, for the arms to beat it there), if anywhere. */
        java.util.function.Supplier<Vec3> holdAt;
        /** How far out before its owner it holds what it took (the mouse wheel sends it out or brings it in). */
        double ahead = 7;
        /** Which of its owner's hands this is (where it comes out of the air, and the number clients know it by). */
        final int slot;
        /** What it is to do once its turn in the wave comes, and when that is. */
        Fate pending;
        long startAt;
        /** Its place across the row of them as they were let go of (0 the middle; one apart per place). */
        double spread;
        /** Swung into the way of a blow (a living shield): which way, and until when. */
        Vec3 shieldWay;
        long shieldUntil;
        /** Set on a pile: how high above where it is set down (blocks, on top of those set down before it). */
        double above;

        Hand(ServerPlayer player, int slot) {
            this.slot = slot;
            root = shoulder(player, slot);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    /** All of one owner's hands, and whether V is held to take whatever the gaze crosses. */
    private static final class Group {
        final List<Hand> hands = new ArrayList<>();
        Fate fate = Fate.PLACE;
        double ahead = 7;
        boolean sweeping;
        long pressedAt;
        /** V pressed with hands out, not yet known to be a tap (do what was chosen) or a hold (take more). */
        boolean tapPending;
        /** A sweep started by two taps, going on with V let go of. */
        boolean latched;
        /** A tap's doing, waiting to be sure no second tap follows (-1 none). */
        long performAt = -1;
        /**
         * Which way the fan of held things faces (level): it stays put while its owner looks about within it (to
         * look at one of them), and is only drawn round once they look past its edge.
         */
        Vec3 fanWay;
    }

    /** When each owner last let go of a quick tap of V (for a second to follow). */
    private static final Map<UUID, Long> TAPPED = new HashMap<>();

    /**
     * What a hand holds is put back where the hand keeps it once everything in the world has moved this
     * tick: a creature that steers itself (flying of its own will, every tick) would otherwise go on its own
     * way after the hand set it, and be seen jerking between the two.
     */
    @SubscribeEvent
    public static void pin(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || HANDS.isEmpty()) return;
        for (Group g : HANDS.values())
            for (Hand hand : g.hands) {
                Entity e = hand.held;
                if (e == null || hand.pinned == null || !e.isAlive() || hand.fading >= 0) continue;
                Restless.put(e, hand.pinned);
                if (e.position().distanceToSqr(hand.pinned) > 1.0E-4) e.teleportTo(hand.pinned.x, hand.pinned.y, hand.pinned.z);
                e.setDeltaMovement(Vec3.ZERO);
                e.fallDistance = 0;
            }
    }

    /** Held, it steers nowhere of itself: whatever way it would go is stopped before it goes. */
    @SubscribeEvent
    public static void heldStill(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent event) {
        if (HANDS.isEmpty() || event.getEntity().level().isClientSide) return;
        for (Group g : HANDS.values())
            for (Hand hand : g.hands)
                if (hand.held == event.getEntity() && hand.fading < 0) {
                    event.getEntity().setDeltaMovement(Vec3.ZERO);
                    return;
                }
    }

    /** A creature hurled, as a body in flight (see {@link Ballistics}): boring on through whatever it has the force for. */
    private static final class Flung {
        final Entity entity;
        final Ballistics.Body body;

        Flung(Entity entity, Ballistics.Body body) {
            this.entity = entity;
            this.body = body;
        }
    }

    private static final Map<UUID, Group> HANDS = new HashMap<>();
    private static final Map<UUID, List<Flung>> FLUNG = new HashMap<>();
    private static final List<FallingBlockEntity> DEBRIS = new ArrayList<>();

    private Grasp() {
    }

    /** The number clients know the (first) hand by: its owner's, made negative (a legion goes by the owner's own). */
    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.HAND);
    }

    /**
     * The number clients know one of an owner's hands by: the first as {@link #key(int)}, every other
     * below all the other kinds of hand, a million numbers apart each.
     */
    public static int key(int owner, int slot) {
        return HandKeys.grasp(owner, slot);
    }

    private static boolean live(Hand hand) {
        return hand.fading < 0;
    }

    private static List<Hand> live(Group g) {
        List<Hand> out = new ArrayList<>();
        for (Hand h : g.hands) if (live(h)) out.add(h);
        return out;
    }

    /** Whether the hands are out at all (reaching for something, holding it, doing with it what was chosen, or V held to take more). */
    public static boolean busy(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        if (g == null) return false;
        if (g.sweeping) return true;
        for (Hand h : g.hands) if (live(h)) return true;
        return false;
    }

    public static boolean holding(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        if (g == null) return false;
        for (Hand h : g.hands) if (live(h) && h.held != null) return true;
        return false;
    }

    private static boolean listening;

    /**
     * A class added while the game runs is not on the event bus by itself; registering it twice
     * (after a restart, when the annotation has already done so) is ignored.
     */
    private static void listen() {
        if (listening) return;
        listening = true;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(Grasp.class);
    }

    /**
     * V: a hand reaches for what its owner looks at (and, V held, another for everything the gaze crosses).
     * With hands out, a tap does with every held one what was chosen, one after another (aimed wherever, at a
     * creature too); held, V takes more instead, whatever the gaze crosses.
     */
    public static void use(ServerPlayer player) {
        listen();
        long now = player.level().getGameTime();
        UUID id = player.getUUID();
        Group g = HANDS.get(id);
        if (g != null && g.latched) { // a tap ends a sweep that went on by itself
            g.latched = false;
            g.sweeping = false;
            g.tapPending = false;
            player.displayClientMessage(Component.translatable("rangi.grasp.sweep_off").withStyle(ChatFormatting.DARK_PURPLE), true);
            if (g.hands.isEmpty()) HANDS.remove(id);
            return;
        }
        Long tapped = TAPPED.remove(id);
        if (tapped != null && now - tapped <= DOUBLE) { // the second of two taps: a sweep, V needing no holding
            if (g == null) {
                g = new Group();
                HANDS.put(id, g);
            }
            g.performAt = -1;
            g.tapPending = false;
            g.latched = true;
            g.sweeping = true;
            g.pressedAt = now - SWEEP_AFTER;
            player.displayClientMessage(Component.translatable("rangi.grasp.sweep_on").withStyle(ChatFormatting.DARK_PURPLE), true);
            return;
        }
        if (g != null && !live(g).isEmpty()) {
            // (which it is, is known when V is let go of, or once it has been held long enough)
            g.sweeping = true;
            g.pressedAt = now;
            g.tapPending = true;
            return;
        }
        LivingEntity target = sought(player);
        if (g == null) {
            g = new Group();
            HANDS.put(player.getUUID(), g);
        }
        g.sweeping = true;
        g.pressedAt = now;
        g.tapPending = false;
        if (target != null) take(player, g, target);
    }

    /** V let go: nothing more is taken as the gaze goes. */
    public static void release(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        if (g == null || g.latched || !g.sweeping) return;
        long now = player.level().getGameTime();
        g.sweeping = false;
        if (now - g.pressedAt < SWEEP_AFTER) TAPPED.put(player.getUUID(), now);
        if (g.tapPending) { // a tap: what was chosen, done (once sure no second tap follows)
            g.tapPending = false;
            g.performAt = now + DOUBLE;
            return;
        }
        if (g.hands.isEmpty()) {
            HANDS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("rangi.grasp.nothing").withStyle(ChatFormatting.GRAY), true);
        }
    }

    /**
     * What a hand may take when looked right at: anything it would fight, and friends too (another player, one's own
     * pet), to be carried or set down somewhere (never the owner, nor one who only watches or cannot be hurt).
     */
    static boolean seizable(ServerPlayer player, LivingEntity e) {
        if (riding(player, e)) return false;
        if (Legion.isPrey(player, e, true)) return true;
        return e.isAlive() && e instanceof net.minecraft.world.entity.OwnableEntity own && player.getUUID().equals(own.getOwnerUUID());
    }

    /** Set while a living shield is taking a blow (see interpose). */
    private static boolean shielding;

    /**
     * Whether a creature rides with its owner (their mount, or another on the same mount): never taken, or the hand
     * would carry its owner off with it, on and on.
     */
    static boolean riding(ServerPlayer player, Entity e) {
        return player.isPassenger() && e.getRootVehicle() == player.getRootVehicle();
    }

    /** The one of them held that its owner looks right at, if any. */
    private static Hand aimedHeld(ServerPlayer player, Group g) {
        Vec3 eye = player.getEyePosition(), end = eye.add(player.getLookAngle().scale(REACH));
        Hand best = null;
        double nearest = Double.MAX_VALUE;
        for (Hand h : g.hands) {
            if (!live(h) || h.held == null) continue;
            var hit = h.held.getBoundingBox().inflate(0.3).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < nearest) {
                nearest = d;
                best = h;
            }
        }
        return best;
    }

    /**
     * Dashed together: every hand holding something draws it out to the side and back, then all swing in at
     * once and smash what they hold into each other, in the middle before their owner; then hold them up again.
     */
    private static void collide(ServerPlayer player, Group g) {
        List<Hand> ready = new ArrayList<>();
        for (Hand h : g.hands) if (live(h) && h.task == Task.HOLD && h.held != null && h.pending == null) ready.add(h);
        if (ready.size() == 1) {
            perform(player, ready.get(0), Fate.SLAM);
            return;
        }
        if (ready.isEmpty()) return;
        double out = 7;
        for (Hand h : ready) out = Math.max(out, h.ahead);
        Vec3 middle = player.getEyePosition().add(flatLook(player).scale(out)).add(0, 1.5, 0);
        for (Hand h : ready) {
            stopPlaying(h);
            h.heldSince = -1;
            h.fate = Fate.COLLIDE;
            h.task = Task.CLASH;
            h.spot = middle;
            h.phase = 0;
            h.timer = 8;
            h.grip = Legion.Grip.FIST;
            sync(player, h);
        }
    }

    private static void clash(ServerLevel level, ServerPlayer player, Hand hand, long now) {
        Entity e = hand.held;
        if (e == null) {
            fade(hand, now);
            return;
        }
        Vec3 from = hand.spot.subtract(hand.tip);
        Vec3 away = from.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : from.normalize().scale(-1);
        if (hand.phase == 0) { // drawn out and back, away from the middle
            hand.goal = hand.spot.add(away.scale(9 + e.getBbWidth())).add(0, 2.5, 0);
            if (--hand.timer <= 0) {
                hand.phase = 1;
                hand.timer = 10;
            }
        } else if (hand.phase == 1) { // swung in, hard
            double reach = e.getBbWidth() * 0.5 + 0.6;
            hand.goal = hand.spot.add(away.scale(reach));
            if (--hand.timer <= 0 || hand.tip.distanceTo(hand.goal) < 1.2) {
                if (e instanceof LivingEntity victim) hurt(player, victim, Math.max(30.0F, victim.getMaxHealth() * 0.15F));
                Vec3 at = hand.spot;
                level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 2.0F, 0.6F);
                level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.8F, 1.3F);
                level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 24, 1.2, 1.2, 1.2, 0.6);
                hand.phase = 2;
                hand.timer = 6;
            }
        } else if (--hand.timer <= 0) { // and held up again, to choose once more
            hand.task = Task.HOLD;
            hand.timer = HOLD_MAX;
            hand.grip = Legion.Grip.HOLD;
        }
    }

    /**
     * A living shield: of what the hands hold, the one nearest the way a blow comes is swung into its way, and
     * takes it instead of their owner (not what is itself striking). True if one did.
     */
    public static boolean interpose(ServerPlayer player, Vec3 way, net.minecraft.world.damagesource.DamageSource source, float amount) {
        // (a shield taking a blow is not shielded in turn by what it holds: two who hold each other up as shields would
        // pass the one blow back and forth for ever)
        if (shielding) return false;
        Group g = HANDS.get(player.getUUID());
        if (g == null) return false;
        Hand best = null;
        double bestDot = -2;
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        for (Hand h : g.hands) {
            if (!live(h) || h.held == null || h.task != Task.HOLD || h.held == source.getEntity() || h.held == source.getDirectEntity()) continue;
            Vec3 to = h.tip.subtract(centre);
            double dot = to.lengthSqr() < 1.0E-4 ? 0 : to.normalize().dot(way);
            if (dot > bestDot) {
                bestDot = dot;
                best = h;
            }
        }
        if (best == null) return false;
        long now = player.level().getGameTime();
        best.shieldWay = way;
        best.shieldUntil = now + 14;
        stopPlaying(best);
        if (best.held instanceof LivingEntity shield && amount > 0) {
            shield.invulnerableTime = 0;
            shielding = true;
            try {
                shield.hurt(source, amount);
            } finally {
                shielding = false;
            }
        }
        player.level().playSound(null, best.held.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.0F, 0.6F);
        return true;
    }

    /** A new hand, out of the air, for this creature. */
    private static void take(ServerPlayer player, Group g, LivingEntity target) {
        int slot = 0;
        for (boolean used = true; used; ) {
            used = false;
            for (Hand h : g.hands)
                if (h.slot == slot) {
                    used = true;
                    slot++;
                    break;
                }
        }
        Hand hand = new Hand(player, slot);
        hand.targetId = target.getId();
        hand.timer = 50;
        hand.fate = g.fate;
        hand.ahead = g.ahead;
        g.hands.add(hand);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.2F,
                1.1F + Math.min(0.6F, live(g).size() * 0.04F));
        sync(player, hand);
    }

    /** Whether one of these hands already has (or is going for) this creature. */
    private static boolean taken(Group g, Entity e) {
        for (Hand h : g.hands) if (live(h) && (h.held == e || h.targetId == e.getId())) return true;
        return false;
    }

    /** The creature right under its owner's gaze (a little leeway round it), not one the hands already have. */
    private static LivingEntity lookedAt(ServerPlayer player, Group g) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle(), end = eye.add(look.scale(REACH));
        AABB box = player.getBoundingBox().expandTowards(look.scale(REACH)).inflate(2);
        LivingEntity best = null;
        double nearest = Double.MAX_VALUE;
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, box, e -> seizable(player, e) && !taken(g, e))) {
            var hit = e.getBoundingBox().inflate(0.6).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < nearest) {
                nearest = d;
                best = e;
            }
        }
        return best;
    }

    private static void sweep(ServerPlayer player, Group g, long now) {
        if (g.performAt >= 0 && now >= g.performAt) {
            g.performAt = -1;
            boolean any = false;
            for (Hand h : g.hands) any |= live(h) && h.task == Task.HOLD && h.held != null;
            if (any) performAll(player, g, g.fate);
        }
        if (!g.sweeping) return;
        if (now - g.pressedAt > (g.latched ? LATCH_MAX : SWEEP_MAX)) { // (the letting go never came, or it went on long enough)
            g.sweeping = false;
            g.tapPending = false;
            g.latched = false;
            return;
        }
        if (now - g.pressedAt < SWEEP_AFTER) return;
        g.tapPending = false; // (held: a sweep, not a tap)
        if (live(g).size() >= MOST) return;
        LivingEntity e = lookedAt(player, g);
        if (e != null) take(player, g, e);
    }

    /** B: the next fate (shown, not yet done). */
    public static void cycle(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        if (g == null) return;
        setFate(player, g, Fate.values()[(g.fate.ordinal() + 1) % Fate.values().length]);
        player.displayClientMessage(Component.translatable("rangi.grasp.chosen", name(g.fate)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    private static void setFate(ServerPlayer player, Group g, Fate fate) {
        g.fate = fate;
        for (Hand h : g.hands)
            if (live(h)) {
                h.fate = fate;
                sync(player, h);
            }
    }

    /** The held entity is part of the recording's context, not a fresh target at execution time. */
    public static Object voiceContext(ServerPlayer player) {
        // (the first hand's: steady while the gaze wanders over a row of them)
        Group g = HANDS.get(player.getUUID());
        if (g == null) return null;
        Hand first = null;
        for (Hand h : g.hands) if (live(h) && h.held != null && (first == null || h.slot < first.slot)) first = h;
        return first == null ? null : first.held;
    }

    public static boolean selectFate(ServerPlayer player, int fate) {
        Group g = HANDS.get(player.getUUID());
        if (g == null || fate < 0 || fate >= Fate.values().length) return false;
        boolean any = false;
        for (Hand h : g.hands) any |= live(h) && h.task == Task.HOLD;
        if (!any) return false;
        setFate(player, g, Fate.values()[fate]);
        return true;
    }

    /** From the wheel: that fate, at once. */
    public static void choose(ServerPlayer player, int fate) {
        Group g = HANDS.get(player.getUUID());
        if (g == null || fate < 0 || fate >= Fate.values().length) return;
        setFate(player, g, Fate.values()[fate]);
        boolean any = false;
        for (Hand h : g.hands) any |= live(h) && h.task == Task.HOLD && h.held != null;
        if (any) performAll(player, g, g.fate);
    }

    private static Component name(Fate fate) {
        return Component.translatable("rangi.grasp." + fate.name().toLowerCase(Locale.ROOT));
    }

    public static void dismiss(ServerPlayer player) {
        Group g = HANDS.remove(player.getUUID());
        if (g == null) return;
        for (Hand hand : g.hands) {
            if (hand.held != null) hand.held.fallDistance = 0;
            gone(player, hand);
        }
    }

    private static void gone(ServerPlayer player, Hand hand) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId(), hand.slot)));
    }

    /**
     * Every held one done with as was chosen, a few ticks apart, from one end of the row to the other (all the
     * arms beating down only the one looked at); each takes its place across the row along, so that what is set
     * down or thrown is spread out as it was held.
     */
    private static void performAll(ServerPlayer player, Group g, Fate fate) {
        g.fate = fate;
        // looking right at one of them: that one alone (but what is done with them together)
        Hand one = fate == Fate.COLLIDE || fate == Fate.PILE ? null : aimedHeld(player, g);
        if (one != null && fate != Fate.BEATDOWN) {
            if (one.task == Task.HOLD && one.pending == null) {
                one.spread = 0;
                perform(player, one, fate);
            }
            return;
        }
        if (fate == Fate.COLLIDE) {
            collide(player, g);
            return;
        }
        if (fate == Fate.BEATDOWN) {
            Entity e = held(player);
            for (Hand h : g.hands)
                if (live(h) && h.held == e && h.task == Task.HOLD) perform(player, h, fate);
            return;
        }
        List<Hand> ready = new ArrayList<>();
        for (Hand h : g.hands) if (live(h) && h.task == Task.HOLD && h.held != null && h.pending == null) ready.add(h);
        ready.sort(java.util.Comparator.comparingDouble(h -> fanAngle(player, g, h)));
        long now = player.level().getGameTime();
        double above = 0;
        for (int k = 0; k < ready.size(); k++) {
            Hand h = ready.get(k);
            h.spread = fate == Fate.PILE ? 0 : k - (ready.size() - 1) * 0.5;
            // (piled: each on top of those before it)
            h.above = fate == Fate.PILE ? above : 0;
            above += h.held.getBbHeight() + 0.05;
            if (k == 0) perform(player, h, fate);
            else {
                h.fate = fate;
                h.pending = fate;
                h.startAt = now + (long) k * WAVE;
            }
        }
    }

    private static void perform(ServerPlayer player, Hand hand, Fate fate) {
        hand.fate = fate;
        hand.pending = null;
        stopPlaying(hand);
        hand.heldSince = -1;
        switch (fate) {
            case HURL -> { hand.task = Task.WIND; hand.timer = 7; }
            case SLAM -> { hand.task = Task.RAISE; hand.timer = 9; }
            case BEAT -> { hand.task = Task.BEAT; hand.blows = 0; hand.phase = 0; }
            case CRUSH -> { hand.task = Task.CRUSH; hand.blows = 0; hand.timer = 0; hand.squeeze = 0; }
            case BEATDOWN -> { // every arm brought to beat it down, the hand holding it for them
                hand.task = Task.HOLD;
                hand.grip = Legion.Grip.HOLD;
                Legion.beatDown(player);
                sync(player, hand);
                return;
            }
            case PLACE, PILE -> {
                hand.task = Task.CARRY;
                hand.timer = 200;
                hand.spot = aimed(player, hand.held, sideways(hand)).add(0, hand.above, 0);
            }
            case COLLIDE -> { // alone, there is nothing to dash it against but the ground
                perform(player, hand, Fate.SLAM);
                return;
            }
            case DISARM -> { // another hand comes and takes from it whatever it has in its hands
                hand.task = Task.HOLD;
                hand.grip = Legion.Grip.HOLD;
                hand.heldSince = player.level().getGameTime();
                start(hand, Play.DISARM, player.level().getGameTime(), hand.held);
                sync(player, hand);
                return;
            }
        }
        hand.grip = Legion.Grip.FIST;
        sync(player, hand);
    }

    /** How far to one side of where its owner aims this hand's load goes (as spread out as they were held). */
    private static double sideways(Hand hand) {
        double wide = hand.held == null ? 1 : hand.held.getBbWidth();
        return hand.spread * Math.max(2.0, wide + 1.5);
    }

    // ------------------------------------------------------------------ the shape of it

    /**
     * Where a hand comes out of the air: the first behind and above its owner's right shoulder, the next the
     * left, and each pair after a little higher, farther back and farther out.
     */
    private static Vec3 shoulder(ServerPlayer player, int slot) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        int row = slot / 2;
        double side = slot % 2 == 0 ? 1 : -1;
        return player.position().add(0, 4.5 + row * 1.3, 0).subtract(fwd.scale(3 + row * 0.9)).add(right.scale(side * (2.2 + row * 1.4)));
    }

    /** Whether a hand is one of the row held up before its owner (holding, squeezing, or lifting to slam). */
    private static boolean inRow(Hand h) {
        return live(h) && h.held != null && (h.task == Task.HOLD || h.task == Task.CRUSH || h.task == Task.RAISE);
    }

    /** How far round from straight ahead this hand holds what it has, in the fan of all of them (radians; 0 alone). */
    private static double fanAngle(ServerPlayer player, Group g, Hand hand) {
        int n = 0, rank = 0;
        for (Hand h : g.hands)
            if (inRow(h)) {
                if (h.slot < hand.slot) rank++;
                n++;
            }
        if (n <= 1 || !inRow(hand)) return 0;
        double step = Math.min(gap(g) / Math.max(1, rowOut(g, hand.ahead)), FAN / (n - 1));
        return (rank - (n - 1) * 0.5) * step;
    }

    /**
     * The fan of held things turned only as far as its owner looks past its edge (a little leeway): looking
     * about within it leaves it still, so that any one of them can be looked at, and done with alone.
     */
    private static void turnFan(ServerPlayer player, Group g, long now) {
        Vec3 look = flatLook(player);
        int n = 0;
        double half = 0;
        for (Hand h : g.hands)
            if (inRow(h)) {
                n++;
                half = Math.max(half, Math.abs(fanAngle(player, g, h)));
            }
        if (n <= 1 || g.fanWay == null) {
            g.fanWay = look;
            return;
        }
        double off = Math.atan2(g.fanWay.x * look.z - g.fanWay.z * look.x, g.fanWay.x * look.x + g.fanWay.z * look.z);
        double edge = half + Math.toRadians(20);
        if (Math.abs(off) > edge) {
            double a = off - Math.signum(off) * edge;
            g.fanWay = new Vec3(g.fanWay.x * Math.cos(a) - g.fanWay.z * Math.sin(a), 0, g.fanWay.x * Math.sin(a) + g.fanWay.z * Math.cos(a)).normalize();
        }
        // (the one looked at is outlined on its owner's own screen: see the client's hands)
    }

    /** Room each held one needs across the row (blocks). */
    private static double gap(Group g) {
        double wide = 0;
        for (Hand h : g.hands) if (inRow(h)) wide = Math.max(wide, h.held.getBbWidth() * 1.2 + 3);
        return Math.max(4, wide);
    }

    /** How far out the row is: as far as it was sent, and farther if there are too many to fit in the fan. */
    private static double rowOut(Group g, double out) {
        int n = 0;
        for (Hand h : g.hands) if (inRow(h)) n++;
        return n <= 1 ? out : Math.max(out, gap(g) * (n - 1) / FAN);
    }

    private static Vec3 flatLook(ServerPlayer player) {
        Vec3 look = player.getLookAngle().multiply(1, 0, 1);
        return look.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, player.getYRot()) : look.normalize();
    }

    /** Where it holds what it took: up before its owner's eyes, as far out as it has been sent (or where it is bid). */
    private static Vec3 before(ServerPlayer player, Hand hand) {
        if (hand.holdAt != null) {
            if (Legion.beating(player, hand.held)) return hand.holdAt.get();
            hand.holdAt = null;
        }
        // (something huge held well out before them, as far as its size needs, never on top of them)
        double out = hand.ahead;
        if (hand.held != null) out = Math.max(out, hand.held.getBbWidth() * 0.6 + hand.held.getBbHeight() * 0.35 + 4);
        // (one of many: in its place in the fan of them, the fan as far out as they need to fit)
        Group g = HANDS.get(player.getUUID());
        Vec3 way = flatLook(player);
        if (g != null && inRow(hand) && g.fanWay != null) way = g.fanWay;
        if (g != null && inRow(hand)) {
            out = rowOut(g, out);
            double a = fanAngle(player, g, hand);
            way = new Vec3(way.x * Math.cos(a) - way.z * Math.sin(a), 0, way.x * Math.sin(a) + way.z * Math.cos(a));
        }
        return player.getEyePosition().add(way.scale(out)).add(0, 1.5, 0);
    }

    /** The mouse wheel, holding something: held farther out (above one) or nearer (below one), by so much. */
    public static void reach(ServerPlayer player, float times) {
        Group g = HANDS.get(player.getUUID());
        if (g == null || !(times > 0.2F && times < 5F)) return;
        g.ahead = Mth.clamp(g.ahead * times, 3, 200);
        for (Hand hand : g.hands) {
            if (!live(hand) || hand.held == null) continue;
            double least = hand.held.getBbWidth() * 0.6 + hand.held.getBbHeight() * 0.35 + 4;
            hand.ahead = Mth.clamp(Math.max(hand.ahead, least) * times, Math.max(3, least), 200);
        }
    }

    /**
     * Where the next blow of a beating lands: here and there all round before its owner (left,
     * right, ahead, the diagonals, and back again), never twice in the same place running.
     */
    static Vec3 blowAt(Vec3 owner, Vec3 look, int blow) {
        double[] angles = {-75, 70, 0, -35, 40, -100, 95, 15};
        double[] reach = {8, 8, 10, 9, 9, 7, 7, 11};
        int i = Math.floorMod(blow, angles.length);
        double a = Math.toRadians(angles[i]);
        Vec3 side = new Vec3(-look.z, 0, look.x);
        Vec3 way = look.scale(Math.cos(a)).add(side.scale(Math.sin(a)));
        return owner.add(way.scale(reach[i]));
    }

    /** The creature its owner looks at (a little off the line still counts), or the nearest in front. */
    static LivingEntity sought(ServerPlayer player) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(REACH));
        AABB box = player.getBoundingBox().expandTowards(look.scale(REACH)).inflate(2);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player.level(), player, eye, end, box,
                e -> e instanceof LivingEntity l && seizable(player, l));
        if (hit != null && hit.getEntity() instanceof LivingEntity l) return l;
        LivingEntity best = null;
        double bestAngle = Math.toRadians(15);
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, box, e -> Legion.isPrey(player, e) && !riding(player, e))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double d = to.length();
            if (d > REACH || d < 1.0E-3) continue;
            double angle = Math.acos(Mth.clamp(to.dot(look) / d, -1, 1));
            if (angle < bestAngle) {
                bestAngle = angle;
                best = e;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ the life of it

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        DEBRIS.removeIf(Entity::isRemoved);
        List<Flung> flung = FLUNG.get(player.getUUID());
        if (flung != null) {
            LimboProtection.push(player);
            try {
                fly(player.serverLevel(), player, flung);
            } finally {
                LimboProtection.pop();
            }
            if (flung.isEmpty()) FLUNG.remove(player.getUUID());
        }
        Group g = HANDS.get(player.getUUID());
        if (g == null) return;
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            dismiss(player);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        sweep(player, g, now);
        turnFan(player, g, now);
        for (Iterator<Hand> it = g.hands.iterator(); it.hasNext(); ) {
            Hand hand = it.next();
            if (tickHand(level, player, hand, now)) {
                it.remove();
                gone(player, hand);
            }
        }
        if (g.hands.isEmpty() && !g.sweeping && g.performAt < 0) HANDS.remove(player.getUUID());
    }

    /** One hand's tick; true once it has faded away. */
    private static boolean tickHand(ServerLevel level, ServerPlayer player, Hand hand, long now) {
        hand.root = hand.root.lerp(shoulder(player, hand.slot), 0.3);
        if (hand.fading >= 0) {
            if (now - hand.fading > GROW) return true;
            sync(player, hand);
            return false;
        }
        // its turn come in the wave
        if (hand.pending != null && now >= hand.startAt) {
            if (hand.task == Task.HOLD && hand.held != null) perform(player, hand, hand.pending);
            hand.pending = null;
        }
        if (hand.held != null && (!hand.held.isAlive() || hand.held.isRemoved() || hand.held.level() != level)) {
            hand.held = null;
            if (hand.task != Task.REACH) fade(hand, now);
        }
        LimboProtection.push(player);
        try {
            step(level, player, hand, now);
            double speed = switch (hand.task) {
                case SLAM, BEAT -> 4.8;
                case DRIVE -> 1.8;
                case CARRY -> 2.6;
                case LOWER -> 0.3; // set down gently
                case HURL -> 5.0;
                case HOLD -> hand.shieldWay != null && now < hand.shieldUntil ? 4.5 : hand.play == Play.TWIRL || hand.play == Play.SHAKE ? 3.0 : hand.play == Play.CATCH ? 2.4 : 1.4;
                default -> hand.grip == Legion.Grip.REACH ? 2.6 : hand.grip == Legion.Grip.FIST ? 3.4 : 1.4;
            };
            Vec3 to = hand.goal.subtract(hand.tip);
            double d = to.length();
            hand.tip = d <= speed ? hand.goal : hand.tip.add(to.scale(speed / d));
            if (hand.held != null) {
                Entity e = hand.held;
                Vec3 at = hand.heldAt != null ? hand.heldAt : new Vec3(hand.tip.x, hand.tip.y - e.getBbHeight() * 0.5, hand.tip.z);
                hand.pinned = at;
                e.teleportTo(at.x, at.y, at.z);
                e.setDeltaMovement(Vec3.ZERO);
                e.fallDistance = 0;
                e.hurtMarked = true;
            }
        } finally {
            LimboProtection.pop();
        }
        sync(player, hand);
        return false;
    }

    private static void step(ServerLevel level, ServerPlayer player, Hand hand, long now) {
        switch (hand.task) {
            case REACH -> {
                Entity e = level.getEntity(hand.targetId);
                if (!(e instanceof LivingEntity target) || !target.isAlive() || --hand.timer <= 0) {
                    fade(hand, now);
                    return;
                }
                hand.grip = Legion.Grip.REACH;
                hand.goal = target.getBoundingBox().getCenter();
                if (hand.tip.distanceTo(hand.goal) < 2.0 + target.getBbWidth()) {
                    hand.held = target;
                    hand.task = Task.HOLD;
                    hand.timer = HOLD_MAX;
                    hand.grip = Legion.Grip.HOLD;
                    level.playSound(null, target.blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.4F, 0.7F);
                    player.displayClientMessage(Component.translatable("rangi.grasp.held", name(hand.fate)).withStyle(ChatFormatting.DARK_PURPLE), true);
                }
            }
            case HOLD -> { // up before its owner, swaying a little, waiting to be told (and, held long, played with)
                hand.grip = Legion.Grip.HOLD;
                hand.goal = before(player, hand).add(0, Math.sin(now * 0.08) * 0.4, 0);
                if (hand.shieldWay != null && now < hand.shieldUntil) { // swung into the way of a blow, close before its owner
                    double r = 2.2 + (hand.held == null ? 0 : hand.held.getBbWidth() * 0.6);
                    hand.goal = player.position().add(0, player.getBbHeight() * 0.5, 0).add(hand.shieldWay.scale(r));
                    break;
                }
                if (hand.heldSince < 0) {
                    hand.heldSince = now;
                    hand.nextPlay = now + 100;
                }
                play(level, player, hand, now);
                // (held until it is told otherwise: never let go of by itself)
            }
            case WIND -> { // drawn far back over the shoulder
                hand.goal = hand.root.add(0, 6, 0).subtract(player.getLookAngle().scale(5));
                if (--hand.timer <= 0) {
                    hand.task = Task.HURL;
                    hand.timer = 3;
                }
            }
            case HURL -> { // swung through and let go of at full stretch
                Vec3 look = player.getLookAngle();
                hand.goal = player.getEyePosition().add(look.scale(12));
                if (--hand.timer <= 0) {
                    Entity e = hand.held;
                    hand.held = null;
                    if (e != null) {
                        if (e instanceof LivingEntity victim) hurt(player, victim, Math.max(20.0F, victim.getMaxHealth() * 0.12F));
                        // thrown as hard as the arms throw something so heavy, to land where its owner aims
                        double mass = Ballistics.mass(e);
                        Vec3 from = e.getBoundingBox().getCenter();
                        // (one of many: spread out about where its owner aims, as they were held)
                        Vec3 aim = Ballistics.aimedPoint(player).add(flatLook(player).cross(new Vec3(0, 1, 0)).scale(sideways(hand) * 1.5));
                        Vec3 v = Ballistics.aim(from, aim, Ballistics.launchSpeed(mass) / Ballistics.TICK);
                        double size = Math.max(0.4, Math.max(e.getBbWidth(), e.getBbHeight()) * 0.5);
                        FLUNG.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(new Flung(e, new Ballistics.Body(from, v, mass, size)));
                    }
                    level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 3.0F, 0.4F);
                    level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.2F, 1.4F);
                    level.sendParticles(ParticleTypes.SONIC_BOOM, hand.tip.x, hand.tip.y, hand.tip.z, 1, 0, 0, 0, 0);
                    fade(hand, now);
                }
            }
            case CARRY -> { // carried over where its owner looks (followed until it is let down)
                hand.grip = Legion.Grip.HOLD;
                if (hand.held == null) {
                    fade(hand, now);
                    return;
                }
                hand.spot = aimed(player, hand.held, sideways(hand)).add(0, hand.above, 0);
                hand.goal = hand.spot.add(0, hand.held.getBbHeight() * 0.5 + 3, 0);
                if (hand.tip.distanceTo(hand.goal) < 1.0 || --hand.timer <= 0) {
                    hand.task = Task.LOWER;
                    hand.timer = 80;
                }
            }
            case LOWER -> { // let down there, slowly, until it stands, and let go of unhurt
                Entity e = hand.held;
                if (e == null) {
                    fade(hand, now);
                    return;
                }
                hand.goal = hand.spot.add(0, e.getBbHeight() * 0.5 + 0.02, 0);
                if (hand.tip.distanceTo(hand.goal) < 0.05 || --hand.timer <= 0) {
                    hand.held = null;
                    e.teleportTo(hand.spot.x, hand.spot.y, hand.spot.z);
                    e.setDeltaMovement(Vec3.ZERO);
                    e.fallDistance = 0;
                    e.hurtMarked = true;
                    hand.grip = Legion.Grip.OPEN;
                    level.playSound(null, BlockPos.containing(hand.spot), SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1.0F, 0.6F);
                    fade(hand, now);
                }
            }
            case RAISE -> { // lifted high
                hand.goal = before(player, hand).add(0, 16, 0);
                if (--hand.timer <= 0) {
                    hand.task = Task.SLAM;
                    hand.timer = 20;
                }
            }
            case SLAM -> { // brought straight down on the ground, and into it
                Vec3 ground = ground(level, hand.tip);
                double half = hand.held == null ? 0 : hand.held.getBbHeight() * 0.5;
                hand.goal = new Vec3(hand.tip.x, ground.y + half - 4, hand.tip.z);
                if (--hand.timer <= 0 || hand.tip.y <= ground.y + half + 0.5) {
                    if (hand.held instanceof LivingEntity victim) hurt(player, victim, Math.max(40.0F, victim.getMaxHealth() * 0.2F));
                    impact(level, player, ground, 5.0, hand.held, 28, 1.3);
                    hand.spot = ground;
                    hand.floor = Math.max(level.getMinBuildHeight() + 3,
                            ground.y - DRIVE_MIN - level.random.nextInt(DRIVE_MAX - DRIVE_MIN + 1));
                    hand.task = Task.DRIVE;
                    hand.timer = 40;
                }
            }
            case DRIVE -> { // pushed on down through the ground, the ground thrown up out of the hole behind it
                Entity e = hand.held;
                if (e == null) {
                    fade(hand, now);
                    return;
                }
                hand.goal = new Vec3(hand.spot.x, hand.floor + e.getBbHeight() * 0.5, hand.spot.z);
                double r = Math.max(1.4, e.getBbWidth() * 0.7 + 0.6);
                double tall = Math.max(r, e.getBbHeight() * 0.6 + 0.4);
                // where it is and where it is going this tick
                List<BlockState> torn = bore(level, player, hand.tip, r + 0.4, tall);
                torn.addAll(bore(level, player, hand.tip.subtract(0, 1.8, 0), r + 0.4, tall));
                if (!torn.isEmpty() && level.random.nextInt(2) == 0) {
                    // out of the mouth of the hole
                    spew(level, hand.spot.add(0, 1, 0), torn, 3, new Vec3(0, 1.4, 0), 0.5);
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, hand.spot.x, hand.spot.y + 1, hand.spot.z, 4, 0.6, 0.4, 0.6, 0.04);
                }
                if (level.random.nextInt(3) == 0) {
                    level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.2F, 0.4F);
                }
                if (--hand.timer <= 0 || hand.tip.y <= hand.floor + e.getBbHeight() * 0.5 + 0.3) {
                    hand.held = null;
                    if (e instanceof LivingEntity victim) hurt(player, victim, Math.max(80.0F, victim.getMaxHealth() * 0.4F));
                    level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 3.0F, 0.3F);
                    level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, hand.spot.x, hand.spot.y + 1, hand.spot.z, 1, 0, 0, 0, 0);
                    fade(hand, now);
                }
            }
            case CRUSH -> crush(level, player, hand, now);
            case CLASH -> clash(level, player, hand, now);
            case BEAT -> { // beaten against the ground, here and there all round, then held up again
                Entity e = hand.held;
                if (e == null) {
                    fade(hand, now);
                    return;
                }
                Vec3 look = flatLook(player);
                double half = e.getBbHeight() * 0.5;
                if (hand.phase == 0) { // swung up and over toward where the blow will land
                    hand.spot = blowAt(player.position(), look, hand.blows + hand.slot * 3); // (many hands: each its own places)
                    hand.goal = player.position().lerp(hand.spot, 0.6).add(0, 7 + half, 0);
                    hand.timer = 6;
                    hand.phase = 1;
                } else if (hand.phase == 1) {
                    if (--hand.timer <= 0 || hand.tip.distanceTo(hand.goal) < 1.5) {
                        hand.phase = 2;
                        hand.timer = 8;
                    }
                } else {
                    Vec3 ground = ground(level, hand.spot);
                    hand.goal = new Vec3(hand.spot.x, ground.y + half - 2, hand.spot.z);
                    if (--hand.timer <= 0 || hand.tip.y <= ground.y + half + 0.5) {
                        if (e instanceof LivingEntity victim) hurt(player, victim, Math.max(20.0F, victim.getMaxHealth() * 0.09F));
                        impact(level, player, new Vec3(hand.tip.x, ground.y, hand.tip.z), 3.2, e, 14, 1.0);
                        hand.phase = 0;
                        if (++hand.blows >= BLOWS) {
                            hand.task = Task.HOLD;
                            hand.timer = HOLD_MAX;
                            hand.grip = Legion.Grip.HOLD;
                        }
                    }
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ played with

    /**
     * What a hand does with something it has held a long while, now and then, for fun: another, smaller hand
     * comes to scratch it under the chin, pat it on the head, or rub its head; held longer, a hand as big as
     * this one comes and the two toss it back and forth between them, or this one swings it round and round
     * over its owner's head. Over after a while, and not again for a while.
     */
    private static void play(ServerLevel level, ServerPlayer player, Hand hand, long now) {
        Entity e = hand.held;
        hand.heldAt = null;
        hand.helperRoot = otherShoulder(player);
        if (e == null) {
            stopPlaying(hand);
            return;
        }
        if (hand.play != Play.NONE && now >= hand.playUntil) stopPlaying(hand);
        if (hand.play == Play.NONE) {
            // the other hand going back where it came from, and gone
            if (hand.helperLen > 0) {
                hand.helperGoal = hand.helperRoot;
                hand.helperGrip = Legion.Grip.OPEN;
                if (hand.helperTip.distanceTo(hand.helperRoot) < 0.5) hand.helperLen = 0;
            }
            long held = now - hand.heldSince;
            // a pet about one minute in five; held longer, a game about one minute in four
            Play next = null;
            if (now >= hand.nextPlay && held >= 100) {
                float roll = level.random.nextFloat();
                if (roll < PET) next = new Play[]{Play.CHIN, Play.PAT, Play.RUB}[level.random.nextInt(3)];
                else if (held > 300 && roll < PET + GAME && alone(player)) next = level.random.nextBoolean() ? Play.CATCH : Play.TWIRL;
            }
            if (next == null) {
                moveHelper(hand);
                return;
            }
            start(hand, next, now, e);
        }
        Vec3 c = before(player, hand), look = flatLook(player), right = look.cross(new Vec3(0, 1, 0)).normalize();
        double k = now - hand.playFrom;
        double tall = e.getBbHeight(), wide = Math.max(0.4, e.getBbWidth());
        // where its head is, and which way it faces (toward its owner)
        Vec3 head = hand.tip.add(0, tall * 0.5 - Math.min(0.25, tall * 0.15), 0);
        Vec3 front = look.scale(-1);
        switch (hand.play) {
            case CHIN -> { // a scratch under the chin
                Vec3 chin = head.add(front.scale(wide * 0.45)).add(0, -Math.min(0.3, tall * 0.12), 0);
                hand.helperGoal = chin.add(right.scale(Math.sin(k * 0.9) * 0.12)).add(0, Math.sin(k * 1.8) * 0.06, 0);
                hand.helperGrip = Legion.Grip.HOLD;
                cheer(level, e, k, 18);
            }
            case PAT -> { // pats on the head
                Vec3 top = hand.tip.add(0, tall * 0.5 + 0.1, 0);
                hand.helperGoal = top.add(0, 0.12 + 0.3 * Math.max(0, Math.sin(k * 0.55)), 0);
                hand.helperGrip = Legion.Grip.OPEN;
                if (k % 11 == 0) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.8F, 1.4F);
                cheer(level, e, k, 22);
            }
            case RUB -> { // its head rubbed round and round
                Vec3 top = hand.tip.add(0, tall * 0.5 + 0.08, 0);
                hand.helperGoal = top.add(right.scale(Math.cos(k * 0.5) * wide * 0.3)).add(look.scale(Math.sin(k * 0.5) * wide * 0.3));
                hand.helperGrip = Legion.Grip.OPEN;
                cheer(level, e, k, 20);
            }
            case CATCH -> catchIt(level, hand, e, c, right, k);
            case DISARM -> { // a smaller hand comes to its hands and takes what they hold
                Vec3 hands = hand.tip.add(front.scale(wide * 0.5 + 0.3)).add(right.scale(wide * 0.4)).add(0, -tall * 0.05, 0);
                hand.helperGoal = hands;
                hand.helperGrip = k < 12 ? Legion.Grip.OPEN : Legion.Grip.HOLD;
                if (k == 12) disarm(level, player, e);
            }
            case TWIRL -> { // swung round and round over its owner's head
                double a = k * 0.42, r = 3.2;
                hand.goal = c.add(0, 2.5, 0).add(right.scale(Math.cos(a) * r)).add(look.scale(Math.sin(a) * r));
                if (k % 8 == 0) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9F, 0.8F);
            }
            case SHAKE -> {
                if (k < WAG) {
                    // first a finger wagged at it, before its face: no, no
                    hand.helperGoal = head.add(front.scale(wide * 0.5 + 0.9)).add(right.scale(Math.sin(k * 0.7) * 0.3)).add(0, 0.2, 0);
                    hand.helperGrip = Legion.Grip.POINT;
                    if (k % 9 == 2) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.7F, 0.6F);
                } else {
                    // then shaken from side to side, hard, the finger gone
                    hand.helperGoal = hand.helperRoot;
                    hand.helperGrip = Legion.Grip.OPEN;
                    hand.goal = c.add(right.scale(Math.sin(k * 1.7) * 1.5)).add(0, Math.cos(k * 2.6) * 0.5, 0);
                    if (k % 4 == 0) level.sendParticles(ParticleTypes.CRIT, head.x, head.y + 0.3, head.z, 4, 0.3, 0.2, 0.3, 0.1);
                    if (k % 6 == 0) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 0.8F, 0.6F);
                }
            }
            default -> { }
        }
        moveHelper(hand);
    }

    /** Whether just one thing is held up before its owner (games that swing it about want the room). */
    private static boolean alone(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        int n = 0;
        if (g != null) for (Hand h : g.hands) if (inRow(h)) n++;
        return n <= 1;
    }

    private static void start(Hand hand, Play play, long now, Entity e) {
        hand.play = play;
        hand.playFrom = now;
        hand.playUntil = now + switch (play) {
            case CATCH -> TOSS * 4; // (an even number of tosses: it ends back in this hand)
            case TWIRL -> 70;
            case SHAKE -> WAG + 32;
            case DISARM -> 26;
            default -> 80;
        };
        hand.holder = 0;
        boolean big = play == Play.CATCH;
        if (play == Play.CHIN || play == Play.PAT || play == Play.RUB || play == Play.SHAKE || play == Play.DISARM || big) {
            // (a hand to pet it no bigger than suits it; one to toss it to as big as this one)
            hand.helperLen = big ? 0.3 * 26 : Math.max(0.7, Math.min(3.5, e.getBbHeight() * 0.45 + 0.35));
            if (hand.helperTip.distanceTo(hand.helperRoot) > 30 || hand.helperTip == Vec3.ZERO) hand.helperTip = hand.helperRoot;
        }
    }

    /** How likely a pet is, each tick (one minute in five), and a game (one minute in four, once held long). */
    private static final float PET = 0.2F / 1200, GAME = 0.25F / 1200;

    /** How long a finger is wagged at it before it is shaken (ticks). */
    private static final int WAG = 30;

    private static void stopPlaying(Hand hand) {
        if (hand.play == Play.CATCH && hand.holder != 0) hand.holder = 0;
        hand.play = Play.NONE;
        hand.heldAt = null;
        hand.nextPlay = hand.playUntil + 80;
    }

    /** The other hand on its way to where it is going (quick, but not at once). */
    private static void moveHelper(Hand hand) {
        if (hand.helperLen <= 0) return;
        Vec3 to = hand.helperGoal.subtract(hand.helperTip);
        double d = to.length(), speed = hand.play == Play.CATCH ? 2.4 : 1.2;
        hand.helperTip = d <= speed ? hand.helperGoal : hand.helperTip.add(to.scale(speed / d));
    }

    /** One toss of a game of catch, in ticks: settled, drawn back, thrown, in the air, caught. */
    private static final int TOSS = 42, DRAW = 10, SWING = 20, LET_GO = 23, CAUGHT = 37;

    /**
     * Tossed back and forth between two hands, one either side before its owner, as people play catch: the
     * hand that has it turns and draws it back and up, swings through and lets go of it in the swing; it
     * flies across in an arc; the other hand, open and reaching out for it as it comes, closes on it and
     * gives a little back with it; and throws it in its turn.
     */
    private static void catchIt(ServerLevel level, Hand hand, Entity e, Vec3 c, Vec3 right, double k) {
        Vec3 a = c.add(right.scale(3.6)), b = c.subtract(right.scale(3.6)), up = new Vec3(0, 1, 0);
        int in = (int) (k % TOSS), toss = (int) (k / TOSS);
        boolean fromA = toss % 2 == 0; // (this hand throws first)
        Vec3 from = fromA ? a : b, to = fromA ? b : a, toward = to.subtract(from).normalize();
        Vec3 drawn = from.subtract(toward.scale(1.9)).add(0, 1.5, 0), through = from.add(toward.scale(1.7)).add(0, -0.3, 0);
        Vec3 thrower, catcher;
        Legion.Grip throwerGrip = Legion.Grip.HOLD, catcherGrip = Legion.Grip.OPEN;
        if (in < DRAW) thrower = from; // settled with it
        else if (in < SWING) thrower = from.lerp(drawn, smooth((in - DRAW) / (double) (SWING - DRAW))); // drawn back and up
        else if (in < LET_GO + 2) thrower = drawn.lerp(through, Math.min(1, (in - SWING) / 4.0)); // swung through
        else {
            thrower = through.lerp(from, Math.min(1, (in - LET_GO - 2) / 8.0)); // and back, empty
            throwerGrip = Legion.Grip.OPEN;
        }
        if (in < LET_GO - 4) catcher = to; // waiting, open
        else if (in < CAUGHT) catcher = to.subtract(toward.scale(1.3)).add(0, 0.5, 0); // reaching out for it
        else {
            // caught: closed on it, given back a little with it, and settled
            double give = Math.sin(Math.PI * Math.min(1, (in - CAUGHT) / 5.0));
            catcher = to.add(toward.scale(0.9 * give));
            catcherGrip = Legion.Grip.HOLD;
        }
        if (fromA) {
            hand.goal = thrower;
            hand.helperGoal = catcher;
        } else {
            hand.goal = catcher;
            hand.helperGoal = thrower;
        }
        // (this hand's own grip: a hand of nothing is drawn open)
        hand.grip = fromA ? throwerGrip : catcherGrip;
        hand.helperGrip = fromA ? catcherGrip : throwerGrip;
        Vec3 helperHas = hand.helperTip.subtract(0, e.getBbHeight() * 0.5, 0);
        if (in < LET_GO) {
            hand.holder = fromA ? 0 : 1;
            hand.heldAt = fromA ? null : helperHas;
            if (in == LET_GO - 1) hand.tossFrom = fromA ? hand.tip : hand.helperTip;
        } else if (in < CAUGHT) {
            hand.holder = -1;
            if (in == LET_GO) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.9F, 0.8F);
            // in the air, from where it was let go of to where the other hand is reaching for it
            double f = (in - LET_GO) / (double) (CAUGHT - LET_GO);
            Vec3 start = hand.tossFrom != null ? hand.tossFrom : from;
            Vec3 end = fromA ? hand.helperTip : hand.tip;
            hand.heldAt = start.lerp(end, f).add(0, 4 * f * (1 - f) * 3.2, 0).subtract(0, e.getBbHeight() * 0.5, 0);
        } else {
            hand.holder = fromA ? 1 : 0;
            hand.heldAt = fromA ? helperHas : null;
            if (in == CAUGHT) level.playSound(null, e.blockPosition(), net.minecraft.sounds.SoundEvents.WOOL_PLACE, SoundSource.PLAYERS, 1.0F, 0.7F);
        }
    }

    /** Whatever it has in its hands, taken from it and brought to the owner (into their inventory, or at their feet). */
    private static void disarm(ServerLevel level, ServerPlayer player, Entity e) {
        if (!(e instanceof LivingEntity held)) return;
        boolean any = false;
        for (net.minecraft.world.InteractionHand side : net.minecraft.world.InteractionHand.values()) {
            net.minecraft.world.item.ItemStack stack = held.getItemInHand(side);
            if (stack.isEmpty()) continue;
            held.setItemInHand(side, net.minecraft.world.item.ItemStack.EMPTY);
            if (!player.getInventory().add(stack)) player.drop(stack, false);
            any = true;
        }
        // told to everyone at once: what is held may not be ticking (see Restless), and its own tick is what tells of it
        if (any) level.getChunkSource().broadcast(held, new net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket(held.getId(), java.util.List.of(
                com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.MAINHAND, held.getMainHandItem().copy()),
                com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.OFFHAND, held.getOffhandItem().copy()))));
        level.playSound(null, e.blockPosition(), any ? SoundEvents.ITEM_PICKUP : SoundEvents.ARMOR_EQUIP_GENERIC, SoundSource.PLAYERS, 1.0F, any ? 0.6F : 1.4F);
        player.displayClientMessage(Component.translatable(any ? "rangi.grasp.disarmed" : "rangi.grasp.unarmed", e.getDisplayName())
                .withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    private static double smooth(double t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Pleased with it, now and then: hearts over it, and its own sound. */
    private static void cheer(ServerLevel level, Entity e, double k, int every) {
        if (k % every != 5) return;
        level.sendParticles(ParticleTypes.HEART, e.getX(), e.getY() + e.getBbHeight() + 0.3, e.getZ(), 2, 0.3, 0.1, 0.3, 0);
        if (e instanceof net.minecraft.world.entity.Mob mob && k % (every * 2) == 5) mob.playAmbientSound();
    }

    /** The shoulder the other hand comes out of: behind and above its owner's left one. */
    private static Vec3 otherShoulder(ServerPlayer player) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        return player.position().add(0, 4.5, 0).subtract(fwd.scale(3)).subtract(right.scale(2.2));
    }

    /**
     * The hand holding this creature for its owner shakes it hard a moment (what is shaken so is left dazed);
     * true if the hand did.
     */
    public static boolean shake(ServerPlayer player, Entity held) {
        Hand hand = holder(player, held);
        if (hand == null || hand.task != Task.HOLD) return false;
        if (hand.heldSince < 0) hand.heldSince = player.level().getGameTime();
        start(hand, Play.SHAKE, player.level().getGameTime(), held);
        return true;
    }

    /** The hand of this owner's holding this creature (null if none does). */
    private static Hand holder(ServerPlayer player, Entity e) {
        Group g = HANDS.get(player.getUUID());
        if (g == null || e == null) return null;
        for (Hand h : g.hands) if (live(h) && h.held == e) return h;
        return null;
    }

    /** The hand holding this creature holds it there instead (while all the arms beat it down there). */
    public static void holdAt(ServerPlayer player, Entity held, java.util.function.Supplier<Vec3> where) {
        Hand hand = holder(player, held);
        if (hand != null) hand.holdAt = where;
    }

    /** What this owner's hands hold, the one nearest where they look (null if nothing). */
    public static Entity held(ServerPlayer player) {
        Group g = HANDS.get(player.getUUID());
        if (g == null) return null;
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Entity best = null;
        double bestDot = -2;
        for (Hand h : g.hands) {
            if (!live(h) || h.held == null) continue;
            Vec3 to = h.held.getBoundingBox().getCenter().subtract(eye);
            double dot = to.lengthSqr() < 1.0E-6 ? 1 : to.normalize().dot(look);
            if (dot > bestDot) {
                bestDot = dot;
                best = h.held;
            }
        }
        return best;
    }

    /** Whether a creature is held by one of this owner's hands. */
    public static boolean holds(ServerPlayer player, Entity e) {
        return holder(player, e) != null;
    }

    /**
     * Crushed in the fist, held up before its owner: squeezed harder and harder, a blow at the height of each
     * squeeze, the fist shaking with the strain; the last one crushes it flat, and what it drops goes to its
     * owner. What the fist cannot crush (the strongest) is held again, as it was.
     */
    private static void crush(ServerLevel level, ServerPlayer player, Hand hand, long now) {
        Entity e = hand.held;
        if (e == null) {
            fade(hand, now);
            return;
        }
        hand.grip = Legion.Grip.FIST;
        int tick = hand.timer++ % SQUEEZE_TICKS;
        double from = hand.blows / (double) SQUEEZES, to = (hand.blows + 1) / (double) SQUEEZES;
        // tightening, then (past the blow) easing off a little before the next
        double k = tick < 8 ? tick / 8.0 : 1 - (tick - 8) / 4.0 * 0.35;
        hand.squeeze = from + (to - from) * Math.max(0, k);
        double strain = 0.08 + hand.squeeze * 0.3;
        hand.goal = before(player, hand).add((level.random.nextDouble() - 0.5) * strain, (level.random.nextDouble() - 0.5) * strain,
                (level.random.nextDouble() - 0.5) * strain);
        if (tick == 2) level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.2F, 0.6F);
        if (tick != 8) return;
        Vec3 at = e.getBoundingBox().getCenter();
        boolean last = ++hand.blows >= SQUEEZES;
        if (e instanceof LivingEntity victim)
            hurt(player, victim, last ? Math.max(200.0F, victim.getMaxHealth() * 2) : Math.max(15.0F, victim.getMaxHealth() * 0.25F));
        float size = (float) Math.max(0.5, Math.max(e.getBbWidth(), e.getBbHeight()) * 0.5);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.6F, last ? 0.5F : 0.8F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.BONE_BLOCK_BREAK, SoundSource.PLAYERS, 2.0F, last ? 0.5F : 0.7F + hand.blows * 0.1F);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, at.x, at.y, at.z, last ? 18 : 6, size, size, size, 0.2);
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, last ? 30 : 10, size, size, size, 0.5);
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BONE)),
                at.x, at.y, at.z, last ? 24 : 6, size * 0.5, size * 0.5, size * 0.5, 0.25);
        if (last) {
            level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.0F, 1.4F);
            level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            // (dead, it is let go of on the next tick; still alive, it is held again)
            if (e.isAlive()) {
                hand.task = Task.HOLD;
                hand.timer = HOLD_MAX;
                hand.grip = Legion.Grip.HOLD;
                hand.squeeze = 0;
            }
        }
    }

    /**
     * Hurled creatures go on, boring through whatever is in their way, slowing as they go and
     * falling a little; where one stops (spent, or against what cannot be broken), a crater bursts.
     */
    private static void fly(ServerLevel level, ServerPlayer player, List<Flung> flung) {
        for (Iterator<Flung> it = flung.iterator(); it.hasNext(); ) {
            Flung f = it.next();
            Entity e = f.entity;
            if (!e.isAlive() || e.isRemoved() || e.level() != level) {
                it.remove();
                continue;
            }
            Ballistics.Body b = f.body;
            Ballistics.Step step = Ballistics.step(level, player, b, x -> x == e || x == player);
            Vec3 at = b.pos;
            if (!step.broke.isEmpty()) {
                spew(level, at, step.broke, 2, b.velocity.scale(0.25).add(0, 0.6, 0), 0.6);
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, step.broke.get(0)), at.x, at.y, at.z, 12, b.radius, b.radius, b.radius, 0.2);
            }
            e.teleportTo(at.x, at.y - e.getBbHeight() * 0.5, at.z);
            e.setDeltaMovement(Vec3.ZERO);
            e.fallDistance = 0;
            e.hurtMarked = true;
            level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, 2, 0.3, 0.3, 0.3, 0.01);
            // (flown on and on, thrown into the sky or out of the world: let go of, nothing struck)
            if (b.ticks > 6000 || at.y < level.getMinBuildHeight() - 64) {
                e.setDeltaMovement(b.velocity.scale(0.1));
                it.remove();
                continue;
            }
            if (step.stopped != null) {
                double energy = b.impact();
                // stopped as it was going: hurt by how hard it was stopped
                if (e instanceof LivingEntity victim) hurt(player, victim, (float) Math.min(5000, energy / (b.mass * 300)));
                double radius = Ballistics.burst(level, player, at, energy, x -> x == e || x == player);
                impact(level, player, at.subtract(0, e.getBbHeight() * 0.5, 0), radius, e, (int) Math.min(40, 4 + Math.cbrt(energy) / 25),
                        Math.min(2.5, 0.6 + radius * 0.08));
                e.setDeltaMovement(b.velocity.scale(0.1));
                it.remove();
            }
        }
    }

    private static void fade(Hand hand, long now) {
        if (hand.held != null) {
            hand.held.fallDistance = 0;
            hand.held = null;
        }
        hand.task = Task.GONE;
        hand.grip = Legion.Grip.OPEN;
        hand.fading = now;
    }

    private static void hurt(ServerPlayer player, LivingEntity victim, float amount) {
        victim.invulnerableTime = 0;
        ArmLoot.hurt(player, victim, amount);
    }

    /** The ground under a point. */
    /**
     * Where a creature would be set down at what its owner looks at: on the block looked at (or, if
     * that is a wall or a ceiling, on the ground under the place before it), or far off on the ground
     * if nothing is looked at; raised until it has room to stand.
     */
    private static Vec3 aimed(ServerPlayer player, Entity held, double side) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        var hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(128)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? eye.add(look.scale(Math.min(32, eye.distanceTo(hit.getLocation()))))
                : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.5));
        // (one of many: so far to one side, along across the way its owner looks)
        if (side != 0) at = at.add(flatLook(player).cross(new Vec3(0, 1, 0)).scale(side));
        // down to the ground under it
        double y = at.y;
        for (int i = 0; i < 64 && y > level.getMinBuildHeight(); i++) {
            BlockPos below = BlockPos.containing(at.x, y - 1, at.z);
            if (!level.isLoaded(below)) break;
            if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                y = Math.floor(y);
                break;
            }
            y -= 1;
        }
        Vec3 spot = new Vec3(at.x, y, at.z);
        // with room to stand
        if (held != null) {
            for (int i = 0; i < 6; i++) {
                AABB box = held.getType().getDimensions().makeBoundingBox(spot);
                if (level.noCollision(held, box)) break;
                spot = spot.add(0, 1, 0);
            }
        }
        return spot;
    }

    private static Vec3 ground(ServerLevel level, Vec3 at) {
        int x = Mth.floor(at.x), z = Mth.floor(at.z);
        if (!level.isLoaded(new BlockPos(x, 0, z))) return new Vec3(at.x, at.y - 8, at.z);
        return new Vec3(at.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), at.z);
    }

    /** Whether something stands at a point that nothing here breaks. */
    private static boolean solidAt(ServerLevel level, Vec3 at) {
        BlockPos pos = BlockPos.containing(at);
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !state.canBeReplaced() && state.getBlock() != null && !(state.getBlock() instanceof LiquidBlock)
                && !state.getCollisionShape(level, pos).isEmpty();
    }

    /** Whether a block may be broken by the hand: real, breakable, holding nothing, not near its owner, not protected. */
    private static boolean breakable(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        if (state.isAir() || Legion.kept(state) || state.getDestroySpeed(level, pos) < 0) return false;
        if (state.getBlock() instanceof LiquidBlock || pos.getCenter().distanceTo(player.position()) <= SPARE) return false;
        return LimboProtection.allowed(level, pos, player);
    }

    /** Breaks what is in an upright ellipsoid about a point (as wide as `r`, as high as `tall`); returns what it broke. */
    private static List<BlockState> bore(ServerLevel level, ServerPlayer player, Vec3 at, double r, double tall) {
        List<BlockState> torn = new ArrayList<>();
        int ri = Mth.ceil(r), ti = Mth.ceil(tall);
        BlockPos centre = BlockPos.containing(at);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -ri; dx <= ri; dx++)
                for (int dy = -ti; dy <= ti; dy++)
                    for (int dz = -ri; dz <= ri; dz++) {
                        double fx = (centre.getX() + dx + 0.5 - at.x) / r, fy = (centre.getY() + dy + 0.5 - at.y) / tall,
                                fz = (centre.getZ() + dz + 0.5 - at.z) / r;
                        if (fx * fx + fy * fy + fz * fz > 1) continue;
                        pos.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
                        BlockState state = batch.state(pos);
                        if (!breakable(level, player, pos, state)) continue;
                        if (batch.remove(pos, state)) torn.add(state);
                    }
        }
        return torn;
    }

    /**
     * Where something is beaten down: a crater; blocks of it thrown up and out; a burst of dust;
     * and whatever stands near thrown off its feet.
     */
    private static void impact(ServerLevel level, ServerPlayer player, Vec3 at, double radius, Entity victim, int thrown, double power) {
        level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, (float) (radius * 0.8), 0.5F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.5F, 0.4F);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 6, radius * 0.5, 0.4, radius * 0.5, 0);
        // a bowl: as wide as the radius, about half as deep
        List<BlockState> torn = new ArrayList<>();
        List<BlockPos> where = new ArrayList<>();
        BlockPos centre = BlockPos.containing(at.subtract(0, 0.5, 0));
        int r = Mth.ceil(radius);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -r; dx <= r; dx++)
                for (int dy = -r; dy <= 1; dy++)
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dy * dy * 4 + dz * dz > radius * radius) continue;
                        pos.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
                        BlockState state = batch.state(pos);
                        if (!breakable(level, player, pos, state)) continue;
                        if (batch.remove(pos, state)) {
                            torn.add(state);
                            where.add(pos.immutable());
                        }
                    }
        }
        if (!torn.isEmpty()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, torn.get(0)), at.x, at.y + 0.5, at.z, 40, radius * 0.6, 0.5, radius * 0.6, 0.3);
        }
        // blocks of it thrown up and out, from where they were
        for (int i = 0; i < Math.min(thrown, torn.size()) && DEBRIS.size() < DEBRIS_MAX; i++) {
            int k = level.random.nextInt(torn.size());
            BlockPos from = where.get(k);
            if (!level.getBlockState(from).isAir()) continue;
            Vec3 out = from.getCenter().subtract(at).multiply(1, 0, 1);
            out = out.lengthSqr() < 1.0E-4 ? new Vec3(level.random.nextDouble() - 0.5, 0, level.random.nextDouble() - 0.5) : out.normalize();
            Vec3 v = out.scale((0.4 + level.random.nextDouble() * 0.6) * power).add(0, (0.7 + level.random.nextDouble() * 0.8) * power, 0);
            throwBlock(level, from, torn.get(k), v);
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(radius * 2.5), e -> Legion.isPrey(player, e) && e != victim)) {
            Vec3 out = e.position().subtract(at).multiply(1, 0, 1);
            out = out.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : out.normalize();
            e.setDeltaMovement(out.scale(1.5).add(0, 0.9, 0));
            e.hurtMarked = true;
        }
    }

    /** Some of what was torn out, thrown from a point the way given (spread a little). */
    static void spew(ServerLevel level, Vec3 from, List<BlockState> torn, int count, Vec3 way, double spread) {
        for (int i = 0; i < count && DEBRIS.size() < DEBRIS_MAX; i++) {
            BlockPos at = BlockPos.containing(from.add((level.random.nextDouble() - 0.5) * 2, 0, (level.random.nextDouble() - 0.5) * 2));
            if (!level.getBlockState(at).isAir()) continue;
            Vec3 v = way.add((level.random.nextDouble() - 0.5) * spread, level.random.nextDouble() * spread, (level.random.nextDouble() - 0.5) * spread);
            throwBlock(level, at, torn.get(level.random.nextInt(torn.size())), v);
        }
    }

    private static void throwBlock(ServerLevel level, BlockPos at, BlockState state, Vec3 velocity) {
        if (state.hasBlockEntity()) return;
        FallingBlockEntity block = FallingBlockEntity.fall(level, at, state);
        block.dropItem = false;
        block.setHurtsEntities(1.5F, 30);
        block.setDeltaMovement(velocity);
        block.hurtMarked = true;
        DEBRIS.add(block);
    }

    // ------------------------------------------------------------------ telling the clients

    private static void sync(ServerPlayer player, Hand hand) {
        long now = player.level().getGameTime();
        float grow = (float) (hand.fading >= 0 ? Mth.clamp(1 - (now - hand.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - hand.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        // (after its arm, and the other hand if one has come to play, how tight its fist is: a crushed creature
        // is drawn squeezed; a hand's eighth number is how big it is, if not as big as a hand of the arms grows)
        boolean helper = hand.helperLen > 0 && hand.fading < 0;
        float[] arm = new float[Legion.STRIDE * (helper ? 2 : 1) + 1];
        arm[0] = (float) (hand.root.x - anchor.x);
        arm[1] = (float) (hand.root.y - anchor.y);
        arm[2] = (float) (hand.root.z - anchor.z);
        arm[3] = (float) (hand.tip.x - anchor.x);
        arm[4] = (float) (hand.tip.y - anchor.y);
        arm[5] = (float) (hand.tip.z - anchor.z);
        arm[6] = hand.grip.ordinal();
        int s = Legion.STRIDE;
        if (helper) {
            arm[s] = (float) (hand.helperRoot.x - anchor.x);
            arm[s + 1] = (float) (hand.helperRoot.y - anchor.y);
            arm[s + 2] = (float) (hand.helperRoot.z - anchor.z);
            arm[s + 3] = (float) (hand.helperTip.x - anchor.x);
            arm[s + 4] = (float) (hand.helperTip.y - anchor.y);
            arm[s + 5] = (float) (hand.helperTip.z - anchor.z);
            arm[s + 6] = hand.helperGrip.ordinal();
            arm[s + 7] = (float) hand.helperLen;
        }
        arm[arm.length - 1] = (float) (hand.task == Task.CRUSH ? hand.squeeze : 0);
        int caught = hand.held != null && hand.held.isAlive() ? hand.held.getId() : -1;
        // (in whichever hand has it: none, while it is in the air between them)
        int captive = hand.play == Play.CATCH && hand.holder != 0 ? -1 : caught;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId(), hand.slot), true, hand.fate.ordinal(), grow, anchor, arm,
                        helper ? new int[]{captive, hand.play == Play.CATCH && hand.holder == 1 ? caught : -1} : new int[]{captive}));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismiss(p);
            FLUNG.remove(p.getUUID());
            TAPPED.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismiss(p);
            FLUNG.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        HANDS.clear();
        FLUNG.clear();
        TAPPED.clear();
        DEBRIS.clear();
    }
}
