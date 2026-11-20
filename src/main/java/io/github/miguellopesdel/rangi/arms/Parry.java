package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The arms parry. No hand is there while nothing strikes: the arms only watch. Something on its way to
 * their owner (an arrow or a fireball whose path runs through them, something heavy falling on them) is
 * seen coming, and a hand comes out of the air over their shoulder and goes to stand in its way; one that
 * has not got there in time lets it through. A blow that comes with nothing in flight (a creature's or a
 * player's, a beam, a blast) brings a hand out at the very moment it lands, between them and it, to take
 * it. Taken on the palm, the arrow falls and the one who struck is thrown back. A creature merely near, or
 * set on them, brings out no hand. Turned on and off (the Parry technique, V); and whatever would kill
 * them outright is parried so whether it is on or not, whenever the arms watch over them. While the one who
 * truly owns the arms is called by them and about, every blow is parried, on or not.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Parry {
    /** How far out blows are watched for; how fast a hand goes (blocks a tick); how near its place it must be to take a blow. */
    static final double WATCH = 48, SPEED = 3.2, READY = 0.7;
    /**
     * How far before them a hand stands at the nearest, and how far out it would rather take a blow (out of
     * their way, not before their eyes) when it can get there in time; how near a projectile must pass to be
     * taken on it.
     */
    static final double STAND = 1.3, FAR = 5.0, CATCH = 1.2;
    /** Hands at once, at most; ticks a hand waits on for a blow that does not come; ticks it lingers after taking one. */
    static final int HANDS = 24, WAIT = 30, LINGER = 4;
    private static final String ON = "rangiParry";

    /** A hand on its way to a blow, standing in its way, or going back. */
    static final class Guard {
        final int threat;
        final boolean projectile;
        /** How big a hand it is (as long as a hand that size is): as big as what it takes, no bigger. */
        final double size;
        Vec3 root, tip, goal;
        int idle;
        /** Ticks left before it goes back (after taking a blow); -1 while it waits for one. */
        int linger = -1;
        boolean leaving;
        /** How far out from them it takes what it came for, once it is there (it stays out there; -1 until then). */
        double out = -1;

        Guard(int threat, boolean projectile, Vec3 root, double size) {
            this.threat = threat;
            this.projectile = projectile;
            this.size = size;
            this.root = root;
            this.tip = root;
            this.goal = root;
        }

        boolean ready() {
            return !leaving && tip.distanceTo(goal) <= READY;
        }
    }

    private static final Map<UUID, List<Guard>> GUARDS = new HashMap<>();
    private static boolean listening;

    private Parry() {
    }

    /** A class added while the game runs is not on the event bus by itself (called from a tick that always runs). */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Parry.class);
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.PARRY);
    }

    /** Its owner's client told whether parrying is on (for the postures' wheel). */
    public static void tell(ServerPlayer player) {
        Postures.tell(player);
    }

    public static boolean on(ServerPlayer player) {
        return player.getPersistentData().getBoolean(ON);
    }

    /** V, with the Parry technique: on or off. */
    public static void toggle(ServerPlayer player) {
        boolean on = !on(player);
        player.getPersistentData().putBoolean(ON, on);
        tell(player);
        player.displayClientMessage(Component.translatable(on ? "rangi.parry.on" : "rangi.parry.off").withStyle(ChatFormatting.DARK_PURPLE), true);
        player.serverLevel().playSound(null, player.blockPosition(), on ? SoundEvents.ARMOR_EQUIP_NETHERITE : SoundEvents.ARMOR_EQUIP_LEATHER,
                SoundSource.PLAYERS, 1.0F, 0.7F);
    }

    // ------------------------------------------------------------------ seeing blows coming

    /**
     * Whether the arms watch over their owner for blows: whenever they have the arms, whatever they have in
     * hand just now (parrying is a passive, kept up while another technique, or another power, is in use).
     */
    static boolean watching(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && io.github.miguellopesdel.rangi.ability.RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS);
    }

    /** Whether a blow of so much would kill them outright. */
    static boolean deadly(ServerPlayer player, double damage) {
        return damage >= player.getHealth() + player.getAbsorptionAmount();
    }

    /** When a projectile would pass nearest them, and how near (ticks, blocks); null if it is not coming their way. */
    static double[] passing(ServerPlayer player, Entity p) {
        if (p instanceof Projectile shot && shot.getOwner() == player) return null;
        Vec3 v = p.getDeltaMovement();
        double speed2 = v.lengthSqr();
        if (speed2 < 0.04) return null;
        Vec3 rel = player.position().add(0, player.getBbHeight() * 0.5, 0).subtract(p.position());
        double t = rel.dot(v) / speed2;
        if (t <= 0 || t > 40) return null;
        double miss = rel.subtract(v.scale(t)).length();
        return miss < CATCH + player.getBbWidth() * 0.5 ? new double[]{t, miss} : null;
    }

    /** How hard a projectile would strike. */
    static double hit(Projectile p) {
        if (p instanceof AbstractArrow arrow) return arrow.getBaseDamage() * p.getDeltaMovement().length();
        if (p instanceof AbstractHurtingProjectile) return 12;
        return 4;
    }

    // ------------------------------------------------------------------ the hands

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        List<Guard> guards = GUARDS.get(player.getUUID());
        if (!watching(player)) {
            if (guards != null) {
                GUARDS.remove(player.getUUID());
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
            }
            return;
        }
        boolean all = on(player) || io.github.miguellopesdel.rangi.mistress.Mistress.guards(player);

        ServerLevel level = player.serverLevel();
        if (guards == null) guards = new ArrayList<>();
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        // things in flight coming at them: each that has no hand yet gets one (all of them if parrying is on; only those that would kill if not)
        for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(WATCH))) {
            if (guards.size() >= HANDS) break;
            boolean coming;
            double damage;
            if (e instanceof Projectile p) {
                double[] pass = passing(player, p);
                coming = pass != null;
                damage = coming ? hit(p) : 0;
            } else if (e instanceof net.minecraft.world.entity.item.FallingBlockEntity fall) {
                // something heavy falling on them
                coming = passing(player, fall) != null;
                damage = coming ? 10 : 0;
            } else continue; // (a creature's blow, a beam, a blast: met as it lands, see attacked)
            if (!coming || !(all || deadly(player, damage))) continue;
            boolean has = false;
            for (Guard g : guards) if (g.threat == e.getId()) has = true;
            if (!has) guards.add(new Guard(e.getId(), e instanceof Projectile || e instanceof net.minecraft.world.entity.item.FallingBlockEntity,
                    root(player, guards.size()), size(e)));
        }
        // each hand: to its place in the way of its blow (that place moving as the blow does), and taking it there
        for (Guard g : guards) {
            g.root = root(player, guards.indexOf(g));
            Entity threat = level.getEntity(g.threat);
            if (g.linger >= 0 && --g.linger < 0) g.leaving = true;
            if (threat == null || !threat.isAlive() || threat.isRemoved()) {
                if (g.linger < 0) g.leaving = true;
            } else if (!g.leaving && g.linger < 0) {
                g.goal = g.projectile ? meet(centre, threat, g) : place(player, centre, threat, false);
                if (g.projectile && threat instanceof Projectile p && g.ready()) {
                    // what passes through its palm this tick is taken on it
                    Vec3 from = p.position(), to = from.add(p.getDeltaMovement());
                    if (nearest(g.tip, from, to) <= CATCH) take(level, player, g, p);
                }
                boolean still = g.projectile && passing(player, threat) != null;
                if (!still) {
                    if (++g.idle > WAIT) g.leaving = true;
                } else g.idle = 0;
            }
            if (g.leaving) g.goal = g.root;
            Vec3 to = g.goal.subtract(g.tip);
            double d = to.length();
            g.tip = d <= SPEED ? g.goal : g.tip.add(to.scale(SPEED / d));
        }
        guards.removeIf(g -> g.leaving && g.tip.distanceTo(g.root) < 0.3);
        if (guards.isEmpty()) {
            if (GUARDS.remove(player.getUUID()) != null)
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
            return;
        }
        GUARDS.put(player.getUUID(), guards);
        sync(player, guards);
    }

    /**
     * How long a hand comes for a blow: an arrow, a small one (enough to take it); a fireball or a skull, a
     * little bigger; a creature's blow, as big as the creature (a giant's fist is met by a hand to match).
     */
    static double size(Entity e) {
        if (e instanceof AbstractArrow) return 0.9;
        if (e instanceof Projectile) return Math.max(1.2, Math.max(e.getBbWidth(), e.getBbHeight()) * 2.5);
        return Math.max(1.2, Math.min(8, Math.max(e.getBbHeight(), e.getBbWidth()) * 0.85));
    }

    /** Where a hand comes out of the air: over their shoulder, behind them, a little apart from the others. */
    static Vec3 root(ServerPlayer player, int slot) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot), right = fwd.cross(new Vec3(0, 1, 0));
        double side = ((slot % 2 == 0) ? 1 : -1) * (0.8 + (slot / 2) * 0.7);
        return player.position().add(0, 3.0 + (slot / 2) * 0.4, 0).subtract(fwd.scale(1.2)).add(right.scale(side));
    }

    /**
     * Where a hand goes to meet something coming at them: on its way, as far out from them as it can be and
     * still be there before it (out of their way, never between their eyes and what they see if it can help
     * it), nearer only if it must. Once there, it stays as far out as it got.
     */
    static Vec3 meet(Vec3 centre, Entity threat, Guard g) {
        Vec3 v = threat.getDeltaMovement();
        double speed = v.length();
        if (speed < 1e-3) return place(null, centre, threat, true);
        Vec3 way = v.scale(1 / speed);
        Vec3 rel = centre.subtract(threat.position());
        double along = rel.dot(way);
        Vec3 nearest = threat.position().add(way.scale(Math.max(0, along)));
        double miss = centre.distanceTo(nearest);
        if (!g.ready() || g.out < 0) {
            double chosen = STAND;
            for (double out = FAR; out > STAND; out -= 0.5) {
                if (out <= miss) break;
                Vec3 spot = nearest.subtract(way.scale(Math.sqrt(out * out - miss * miss)));
                double ahead = spot.subtract(threat.position()).dot(way);
                // (it must be there a tick before the thing is)
                if (ahead > 0 && g.tip.distanceTo(spot) / SPEED + 1 <= ahead / speed) {
                    chosen = out;
                    break;
                }
            }
            if (g.ready() || g.out < 0) g.out = chosen;
            else g.out = Math.min(g.out, chosen);
        }
        double out = Math.max(g.out, miss + 0.05);
        return nearest.subtract(way.scale(Math.sqrt(Math.max(0, out * out - miss * miss))));
    }

    /** Where a hand stands to take a blow: before them, toward what strikes (in an arrow's path, where it will pass). */
    static Vec3 place(ServerPlayer player, Vec3 centre, Entity threat, boolean projectile) {
        if (projectile) {
            Vec3 v = threat.getDeltaMovement();
            Vec3 back = v.lengthSqr() < 1e-6 ? threat.position().subtract(centre) : v.scale(-1);
            back = back.normalize();
            // on its line, as far out before them as a hand stands
            Vec3 rel = centre.subtract(threat.position());
            double t = v.lengthSqr() < 1e-6 ? 0 : rel.dot(v) / v.lengthSqr();
            Vec3 nearest = threat.position().add(v.scale(Math.max(0, t)));
            return nearest.add(back.scale(STAND));
        }
        Vec3 to = threat.position().add(0, threat.getBbHeight() * 0.5, 0).subtract(centre);
        to = to.lengthSqr() < 1e-6 ? player.getLookAngle() : to.normalize();
        return centre.add(to.scale(STAND));
    }

    /** How near a point comes to a stretch of line. */
    static double nearest(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double t = ab.lengthSqr() < 1e-9 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / ab.lengthSqr()));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    /** A projectile taken on the palm: stopped dead and dropped (a fireball put out). */
    /** Set while a projectile is being met before it strikes (it can still be sent back then; once it has struck, only stopped). */
    private static boolean meeting;

    private static void catchOrReturn(ServerLevel level, ServerPlayer player, Guard g, Projectile p) {
        if (meeting) send(level, player, g, p);
        else take(level, player, g, p);
    }

    /**
     * A projectile about to strike them: if a hand takes it (as it would the blow), it is not let strike at all but
     * sent straight back the way it came, at whoever shot it, faster, and theirs now.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void impact(net.minecraftforge.event.entity.ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit) || !(hit.getEntity() instanceof ServerPlayer player)) return;
        Projectile p = event.getProjectile();
        if (p.level().isClientSide || p.getOwner() == player || event.getImpactResult() != net.minecraftforge.event.entity.ProjectileImpactEvent.ImpactResult.DEFAULT) return;
        meeting = true;
        try {
            if (blocks(player, player.damageSources().thrown(p, p.getOwner()), (float) hit(p)))
                event.setImpactResult(net.minecraftforge.event.entity.ProjectileImpactEvent.ImpactResult.SKIP_ENTITY);
        } finally {
            meeting = false;
        }
    }

    /** Sent back at whoever shot it (or back the way it came), faster than it came. */
    static void send(ServerLevel level, ServerPlayer player, Guard g, Projectile p) {
        Entity shooter = p.getOwner();
        Vec3 from = p.position(), v = p.getDeltaMovement();
        Vec3 to = shooter != null && shooter.isAlive() && shooter.level() == level && shooter.distanceTo(player) < 96
                ? shooter.getBoundingBox().getCenter() : from.subtract(v.lengthSqr() < 1.0E-4 ? player.getLookAngle().scale(-20) : v.normalize().scale(20));
        // (a little above, for what falls as it flies)
        to = to.add(0, to.distanceTo(from) * 0.02, 0);
        Vec3 way = to.subtract(from).normalize();
        double speed = Math.max(1.2, v.length() * 1.3);
        p.setOwner(player);
        if (p instanceof AbstractHurtingProjectile f) {
            f.xPower = way.x * 0.1;
            f.yPower = way.y * 0.1;
            f.zPower = way.z * 0.1;
        }
        p.setDeltaMovement(way.scale(speed));
        p.hurtMarked = true;
        struck(level, g);
        level.playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.2F, 0.7F);
    }

    static void take(ServerLevel level, ServerPlayer player, Guard g, Projectile p) {
        if (p instanceof AbstractHurtingProjectile) p.discard();
        else p.setDeltaMovement(p.getDeltaMovement().scale(-0.15).add(0, 0.1, 0));
        struck(level, g);
        // thrown at them by what their own hand holds: now and then the hand shakes it senseless for it
        Entity thrower = p.getOwner();
        if (thrower instanceof net.minecraft.world.entity.LivingEntity held && Grasp.holds(player, held) && level.random.nextFloat() < DAZE_CHANCE
                && Grasp.shake(player, held)) {
            Stun.daze(held, DAZE_TICKS);
            level.playSound(null, held.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.2F, 1.4F);
        }
    }

    /** How likely what one's own hand holds is shaken senseless for throwing something at one; and for how long. */
    static final float DAZE_CHANCE = 0.07F;
    static final int DAZE_TICKS = 20 * 40;

    /** The sight and sound of a blow taken on the palm. */
    static void struck(ServerLevel level, Guard g) {
        g.linger = LINGER;
        Vec3 at = g.tip;
        level.playSound(null, BlockPos.containing(at), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.6F, 0.6F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 0.9F, 1.1F);
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 14, 0.3, 0.3, 0.3, 0.3);
        level.sendParticles(ParticleTypes.SQUID_INK, at.x, at.y, at.z, 6, 0.2, 0.2, 0.2, 0.05);
        // (the hand gives a little under the blow)
        g.tip = g.tip.add(g.tip.subtract(g.root).normalize().scale(-0.3));
    }

    /**
     * A blow reaching them: if a hand stands in its way, ready (for that very blow, or anywhere between them
     * and whoever struck it), the hand takes it instead, and a creature that struck it is thrown back.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void attacked(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.isCanceled()) return;
        if (blocks(player, event.getSource(), event.getAmount())) {
            event.setCanceled(true);
            Warded.blocked(player);
        }
    }

    /** Whether a hand takes this blow (one standing in its way, or one come out of the air for it); it does if so. */
    static boolean blocks(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source, float amount) {
        List<Guard> guards = GUARDS.getOrDefault(player.getUUID(), List.of());
        Entity direct = source.getDirectEntity(), cause = source.getEntity();
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        Vec3 from = direct != null ? direct.position() : cause != null ? cause.position() : null;
        if (from == null) return false;
        Vec3 way = from.subtract(centre).normalize();
        boolean blast = source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION);
        // a living shield first, if one is held up and wanted: what the hand holds takes it
        if (!blast && Postures.on(player, Postures.SHIELD) && Grasp.interpose(player, way, source, amount)) {
            if (meeting && direct instanceof Projectile shot) shot.discard(); // (stuck in it)
            return true;
        }
        for (Guard g : guards) {
            if (!g.ready() && g.linger < 0) continue;
            boolean that = direct != null && g.threat == direct.getId() || cause != null && g.threat == cause.getId();
            // (a blast is wide: a hand anywhere on its side takes it)
            boolean between = g.tip.subtract(centre).normalize().dot(way) > (blast ? 0.3 : 0.7);
            if (!that && !between) continue;
            struck(player.serverLevel(), g);
            if (cause instanceof LivingEntity striker && direct == cause) {
                // thrown back off the palm
                striker.knockback(0.9, -way.x, -way.z);
                striker.hurtMarked = true;
            }
            if (direct instanceof Projectile p && !(direct == cause)) catchOrReturn(player.serverLevel(), player, g, p);
            return true;
        }
        // no hand there: one comes out of the air as the blow lands, between them and it, and takes it
        if (!watching(player) || !(on(player) || io.github.miguellopesdel.rangi.mistress.Mistress.guards(player) || deadly(player, amount))) return false;
        if (guards.size() >= HANDS) {
            io.github.miguellopesdel.rangi.Rangi.LOGGER.debug("Parry: a blow from {} got through, every hand already out ({})",
                    source.getEntity(), guards.size());
            return false;
        }
        Entity threat = direct != null ? direct : cause;
        Guard g = new Guard(threat.getId(), direct instanceof Projectile, root(player, guards.size()),
                size(cause instanceof LivingEntity && direct == cause ? cause : threat));
        // as far out toward whoever struck as there is room for (between them, not at their eyes), at least a hand's stand
        double room = from.distanceTo(centre) - (cause != null ? cause.getBbWidth() * 0.5 : 0) - 0.4;
        Vec3 spot = centre.add(way.scale(Math.max(STAND, Math.min(FAR, room * 0.6))));
        g.goal = spot;
        // (caught at the last instant: still coming in, it meets the blow on the way)
        g.tip = spot.add(g.root.subtract(spot).normalize().scale(Math.min(0.8, g.root.distanceTo(spot))));
        GUARDS.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(g);
        struck(player.serverLevel(), g);
        if (cause instanceof LivingEntity striker && direct == cause) {
            striker.knockback(0.9, -way.x, -way.z);
            striker.hurtMarked = true;
        }
        if (direct instanceof Projectile p && direct != cause) catchOrReturn(player.serverLevel(), player, g, p);
        return true;
    }

    /** The hands as clients draw them: each out of the air to where it is, palm open toward the blow. */
    private static void sync(ServerPlayer player, List<Guard> guards) {
        Vec3 anchor = player.position();
        float[] arms = new float[guards.size() * Legion.STRIDE];
        for (int i = 0; i < guards.size(); i++) {
            Guard g = guards.get(i);
            int o = i * Legion.STRIDE;
            arms[o] = (float) (g.root.x - anchor.x);
            arms[o + 1] = (float) (g.root.y - anchor.y);
            arms[o + 2] = (float) (g.root.z - anchor.z);
            arms[o + 3] = (float) (g.tip.x - anchor.x);
            arms[o + 4] = (float) (g.tip.y - anchor.y);
            arms[o + 5] = (float) (g.tip.z - anchor.z);
            arms[o + 6] = Legion.Grip.OPEN.ordinal();
            // (where what a hand holds would be told, these hands hold nothing: how big each is, instead)
            arms[o + 7] = (float) g.size;
            arms[o + 8] = 0;
            arms[o + 9] = 0;
        }
        int[] none = new int[guards.size()];
        java.util.Arrays.fill(none, -1);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, Legion.Behavior.BARRIER.ordinal(), 1.0F, anchor, arms, none));
    }

    /**
     * Gone to another world: the hands that were out there stay behind (what they watched is not here, and a
     * creature here could carry the same number as one there).
     */
    @SubscribeEvent
    public static void changedWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && GUARDS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        GUARDS.remove(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer p) LastBlow.forget(p);
    }
}
