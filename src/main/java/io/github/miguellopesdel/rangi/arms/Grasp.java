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
    public enum Fate { HURL, SLAM, BEAT, CRUSH, PLACE }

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

    private enum Task { REACH, HOLD, WIND, HURL, RAISE, SLAM, DRIVE, BEAT, CRUSH, CARRY, LOWER, GONE }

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
        /** How far out before its owner it holds what it took (the mouse wheel sends it out or brings it in). */
        double ahead = 7;

        Hand(ServerPlayer player) {
            root = shoulder(player);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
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

    private static final Map<UUID, Hand> HANDS = new HashMap<>();
    private static final Map<UUID, List<Flung>> FLUNG = new HashMap<>();
    private static final List<FallingBlockEntity> DEBRIS = new ArrayList<>();

    private Grasp() {
    }

    /** The number clients know the hand by: its owner's, made negative (a legion goes by the owner's own). */
    public static int key(int owner) {
        return -owner - 1;
    }

    public static boolean holding(ServerPlayer player) {
        Hand hand = HANDS.get(player.getUUID());
        return hand != null && hand.held != null && hand.fading < 0;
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

    /** V: the hand reaches for what its owner looks at; holding it, does with it what was chosen. */
    public static void use(ServerPlayer player) {
        listen();
        Hand hand = HANDS.get(player.getUUID());
        if (hand != null && hand.fading < 0) {
            if (hand.task == Task.HOLD) perform(player, hand, hand.fate);
            return;
        }
        LivingEntity target = sought(player);
        if (target == null) {
            player.displayClientMessage(Component.translatable("rangi.grasp.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        hand = new Hand(player);
        hand.targetId = target.getId();
        hand.timer = 50;
        HANDS.put(player.getUUID(), hand);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.2F, 1.1F);
        sync(player, hand);
    }

    /** B: the next fate (shown, not yet done). */
    public static void cycle(ServerPlayer player) {
        Hand hand = HANDS.get(player.getUUID());
        if (hand == null) return;
        hand.fate = Fate.values()[(hand.fate.ordinal() + 1) % Fate.values().length];
        player.displayClientMessage(Component.translatable("rangi.grasp.chosen", name(hand.fate)).withStyle(ChatFormatting.DARK_PURPLE), true);
        sync(player, hand);
    }

    /** From the wheel: that fate, at once. */
    public static void choose(ServerPlayer player, int fate) {
        Hand hand = HANDS.get(player.getUUID());
        if (hand == null || fate < 0 || fate >= Fate.values().length) return;
        hand.fate = Fate.values()[fate];
        if (hand.task == Task.HOLD) perform(player, hand, hand.fate);
        else sync(player, hand);
    }

    private static Component name(Fate fate) {
        return Component.translatable("rangi.grasp." + fate.name().toLowerCase(Locale.ROOT));
    }

    public static void dismiss(ServerPlayer player) {
        Hand hand = HANDS.remove(player.getUUID());
        if (hand == null) return;
        if (hand.held != null) hand.held.fallDistance = 0;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    private static void perform(ServerPlayer player, Hand hand, Fate fate) {
        hand.fate = fate;
        switch (fate) {
            case HURL -> { hand.task = Task.WIND; hand.timer = 7; }
            case SLAM -> { hand.task = Task.RAISE; hand.timer = 9; }
            case BEAT -> { hand.task = Task.BEAT; hand.blows = 0; hand.phase = 0; }
            case CRUSH -> { hand.task = Task.CRUSH; hand.blows = 0; hand.timer = 0; hand.squeeze = 0; }
            case PLACE -> { hand.task = Task.CARRY; hand.timer = 200; hand.spot = aimed(player, hand.held); }
        }
        hand.grip = Legion.Grip.FIST;
        sync(player, hand);
    }

    // ------------------------------------------------------------------ the shape of it

    /** Where it comes out of the air: behind and above its owner's right shoulder. */
    private static Vec3 shoulder(ServerPlayer player) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        return player.position().add(0, 4.5, 0).subtract(fwd.scale(3)).add(right.scale(2.2));
    }

    private static Vec3 flatLook(ServerPlayer player) {
        Vec3 look = player.getLookAngle().multiply(1, 0, 1);
        return look.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, player.getYRot()) : look.normalize();
    }

    /** Where it holds what it took: up before its owner's eyes, as far out as it has been sent. */
    private static Vec3 before(ServerPlayer player, Hand hand) {
        return player.getEyePosition().add(flatLook(player).scale(hand.ahead)).add(0, 1.5, 0);
    }

    /** The mouse wheel, holding something: held farther out (above one) or nearer (below one), by so much. */
    public static void reach(ServerPlayer player, float times) {
        Hand hand = HANDS.get(player.getUUID());
        if (hand == null || hand.held == null || !(times > 0.2F && times < 5F)) return;
        hand.ahead = Mth.clamp(hand.ahead * times, 3, 64);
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
                e -> e instanceof LivingEntity l && Legion.isPrey(player, l));
        if (hit != null && hit.getEntity() instanceof LivingEntity l) return l;
        LivingEntity best = null;
        double bestAngle = Math.toRadians(15);
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, box, e -> Legion.isPrey(player, e))) {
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
        Hand hand = HANDS.get(player.getUUID());
        if (hand == null) return;
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            dismiss(player);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        hand.root = hand.root.lerp(shoulder(player), 0.3);
        if (hand.fading >= 0) {
            if (now - hand.fading > GROW) {
                dismiss(player);
                return;
            }
            sync(player, hand);
            return;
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
                default -> hand.grip == Legion.Grip.REACH ? 2.6 : hand.grip == Legion.Grip.FIST ? 3.4 : 1.4;
            };
            Vec3 to = hand.goal.subtract(hand.tip);
            double d = to.length();
            hand.tip = d <= speed ? hand.goal : hand.tip.add(to.scale(speed / d));
            if (hand.held != null) {
                Entity e = hand.held;
                e.teleportTo(hand.tip.x, hand.tip.y - e.getBbHeight() * 0.5, hand.tip.z);
                e.setDeltaMovement(Vec3.ZERO);
                e.fallDistance = 0;
                e.hurtMarked = true;
            }
        } finally {
            LimboProtection.pop();
        }
        sync(player, hand);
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
            case HOLD -> { // up before its owner, swaying a little, waiting to be told
                hand.grip = Legion.Grip.HOLD;
                hand.goal = before(player, hand).add(0, Math.sin(now * 0.08) * 0.4, 0);
                if (--hand.timer <= 0) fade(hand, now);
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
                        Vec3 v = Ballistics.aim(from, Ballistics.aimedPoint(player), Ballistics.launchSpeed(mass) / Ballistics.TICK);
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
                hand.spot = aimed(player, hand.held);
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
            case BEAT -> { // beaten against the ground, here and there all round, then held up again
                Entity e = hand.held;
                if (e == null) {
                    fade(hand, now);
                    return;
                }
                Vec3 look = flatLook(player);
                double half = e.getBbHeight() * 0.5;
                if (hand.phase == 0) { // swung up and over toward where the blow will land
                    hand.spot = blowAt(player.position(), look, hand.blows);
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
    private static Vec3 aimed(ServerPlayer player, Entity held) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(128)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? eye.add(look.scale(32))
                : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.5));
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
        // (after its one arm, how tight its fist is: a crushed creature is drawn squeezed)
        float[] arm = new float[Legion.STRIDE + 1];
        arm[0] = (float) (hand.root.x - anchor.x);
        arm[1] = (float) (hand.root.y - anchor.y);
        arm[2] = (float) (hand.root.z - anchor.z);
        arm[3] = (float) (hand.tip.x - anchor.x);
        arm[4] = (float) (hand.tip.y - anchor.y);
        arm[5] = (float) (hand.tip.z - anchor.z);
        arm[6] = hand.grip.ordinal();
        arm[7] = arm[3];
        arm[8] = arm[4];
        arm[9] = arm[5];
        arm[Legion.STRIDE] = (float) (hand.task == Task.CRUSH ? hand.squeeze : 0);
        int captive = hand.held != null && hand.held.isAlive() ? hand.held.getId() : -1;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, hand.fate.ordinal(), grow, anchor, arm, new int[]{captive}));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismiss(p);
            FLUNG.remove(p.getUUID());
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
        DEBRIS.clear();
    }
}
