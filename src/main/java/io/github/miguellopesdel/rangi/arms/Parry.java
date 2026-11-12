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
 * The arms parry: a blow on its way to their owner (a creature about to strike them, someone squaring up
 * to them, an arrow or a fireball whose path runs through them) is seen coming, and a hand comes out of
 * the air over their shoulder and goes to stand between them and it. It has to get there: one that has
 * not got there in time lets the blow through. One that has takes it on the palm: the arrow falls, the
 * one who struck is thrown back. Turned on and off (the Parry technique, V); and whatever would kill
 * them outright is parried so whether it is on or not, whenever the arms watch over them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Parry {
    /** How far out blows are watched for; how fast a hand goes (blocks a tick); how near its place it must be to take a blow. */
    static final double WATCH = 48, SPEED = 3.2, READY = 0.7;
    /** How far before them a hand stands; how near a projectile must pass to be taken on it. */
    static final double STAND = 1.3, CATCH = 1.2;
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

        /** A watchful hand kept about them all the while (its post: see POSTS), or -1: one sent for a blow seen coming. */
        int post = -1;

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
        return -owner - 2_000_000;
    }

    public static boolean on(ServerPlayer player) {
        return player.getPersistentData().getBoolean(ON);
    }

    /** V, with the Parry technique: on or off. */
    public static void toggle(ServerPlayer player) {
        boolean on = !on(player);
        player.getPersistentData().putBoolean(ON, on);
        player.displayClientMessage(Component.translatable(on ? "rangi.parry.on" : "rangi.parry.off").withStyle(ChatFormatting.DARK_PURPLE), true);
        player.serverLevel().playSound(null, player.blockPosition(), on ? SoundEvents.ARMOR_EQUIP_NETHERITE : SoundEvents.ARMOR_EQUIP_LEATHER,
                SoundSource.PLAYERS, 1.0F, 0.7F);
    }

    // ------------------------------------------------------------------ seeing blows coming

    /** How hard a creature's blow would land on them (its strength, weapon and all). */
    static double blow(LivingEntity e) {
        return e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? e.getAttributeValue(Attributes.ATTACK_DAMAGE) : 2;
    }

    /** Whether a blow of so much would kill them outright. */
    static boolean deadly(ServerPlayer player, double damage) {
        return damage >= player.getHealth() + player.getAbsorptionAmount();
    }

    /** A creature about to strike them: set on them (or squaring up to them, a player) and nearly within reach. */
    static boolean striking(ServerPlayer player, LivingEntity e) {
        if (e == player || !e.isAlive()) return false;
        double d = e.distanceTo(player);
        if (e instanceof Player other) {
            if (other.isSpectator() || d > 5.5) return false;
            Vec3 to = player.position().subtract(other.position()).normalize();
            return other.getLookAngle().dot(to) > 0.85;
        }
        if (!(e instanceof Mob mob) || mob.getTarget() != player) return false;
        double reach = e.getBbWidth() * 0.5 + 1.8 + player.getBbWidth() * 0.5;
        if (d <= reach + 2.5) return true;
        // what strikes from afar with nothing thrown (a warden's roar, a guardian's beam, fangs out of the
        // ground): set on them, near enough, and seeing them, it could strike at any moment
        return d <= RANGED && mob.hasLineOfSight(player);
    }

    /** How far off a creature set on them is watched for a blow from afar. */
    static final double RANGED = 20;

    /** When a projectile would pass nearest them, and how near (ticks, blocks); null if it is not coming their way. */
    static double[] passing(ServerPlayer player, Projectile p) {
        if (p.getOwner() == player) return null;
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
        if (!Ward.watching(player)) {
            if (guards != null) {
                GUARDS.remove(player.getUUID());
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
            }
            return;
        }
        boolean all = on(player);
        // the watchful hands, kept about them while parrying is on (for what comes unseen); let go when it is off
        for (int post = 0; post < POSTS.length; post++) {
            boolean has = false;
            for (Guard g : guards) if (g.post == post) has = true;
            if (all && !has) {
                Guard g = new Guard(Integer.MIN_VALUE + post, false, root(player, post), 1.4);
                g.post = post;
                guards.add(g);
            }
        }
        if (!all) for (Guard g : guards) if (g.post >= 0) g.leaving = true;
        ServerLevel level = player.serverLevel();
        if (guards == null) guards = new ArrayList<>();
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        // blows coming: each that has no hand yet gets one (all of them if parrying is on; only those that would kill if not)
        for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(WATCH))) {
            if (guards.size() >= HANDS) break;
            boolean coming;
            double damage;
            if (e instanceof Projectile p) {
                double[] pass = passing(player, p);
                coming = pass != null;
                damage = coming ? hit(p) : 0;
            } else if (e instanceof LivingEntity l && l.distanceTo(player) < RANGED + 1) {
                coming = striking(player, l);
                damage = coming ? blow(l) : 0;
            } else continue;
            if (!coming || !(all || deadly(player, damage))) continue;
            boolean has = false;
            for (Guard g : guards) if (g.threat == e.getId()) has = true;
            if (!has) guards.add(new Guard(e.getId(), e instanceof Projectile, root(player, guards.size()), size(e)));
        }
        // each hand: to its place in the way of its blow (that place moving as the blow does), and taking it there
        for (Guard g : guards) {
            g.root = root(player, guards.indexOf(g));
            if (g.post >= 0) {
                // on watch at its post (turning with them); after taking a blow, back to it
                if (g.linger >= 0) g.linger--;
                if (!g.leaving) g.goal = post(player, g.post);
                else g.goal = g.root;
                Vec3 to = g.goal.subtract(g.tip);
                double d = to.length();
                g.tip = d <= SPEED ? g.goal : g.tip.add(to.scale(SPEED / d));
                continue;
            }
            Entity threat = level.getEntity(g.threat);
            if (g.linger >= 0 && --g.linger < 0) g.leaving = true;
            if (threat == null || !threat.isAlive() || threat.isRemoved()) {
                if (g.linger < 0) g.leaving = true;
            } else if (!g.leaving && g.linger < 0) {
                g.goal = place(player, centre, threat, g.projectile);
                if (g.projectile && threat instanceof Projectile p && g.ready()) {
                    // what passes through its palm this tick is taken on it
                    Vec3 from = p.position(), to = from.add(p.getDeltaMovement());
                    if (nearest(g.tip, from, to) <= CATCH) take(level, player, g, p);
                }
                if (g.projectile ? threat instanceof Projectile p && passing(player, p) == null : !(threat instanceof LivingEntity l && striking(player, l))) {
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

    /**
     * Where the watchful hands keep (as the body faces: ahead, aside, behind, up): behind them, at each side,
     * over their head, and one ahead, low (by the waist, out of the way of their seeing). Each covers a wide
     * reach of ways a blow may come from.
     */
    static final double[][] POSTS = {{0, 0.1, -1}, {1, 0.15, 0}, {-1, 0.15, 0}, {0, 1, -0.2}, {0, -0.55, 0.85}};

    static Vec3 post(ServerPlayer player, int post) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot), right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        double[] p = POSTS[post];
        Vec3 way = right.scale(p[0]).add(0, p[1], 0).add(fwd.scale(p[2])).normalize();
        return player.position().add(0, player.getBbHeight() * 0.55, 0).add(way.scale(STAND + 0.2));
    }

    /** Where a hand comes out of the air: over their shoulder, behind them, a little apart from the others. */
    static Vec3 root(ServerPlayer player, int slot) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot), right = fwd.cross(new Vec3(0, 1, 0));
        double side = ((slot % 2 == 0) ? 1 : -1) * (0.8 + (slot / 2) * 0.7);
        return player.position().add(0, 3.0 + (slot / 2) * 0.4, 0).subtract(fwd.scale(1.2)).add(right.scale(side));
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
    static void take(ServerLevel level, ServerPlayer player, Guard g, Projectile p) {
        if (p instanceof AbstractHurtingProjectile) p.discard();
        else p.setDeltaMovement(p.getDeltaMovement().scale(-0.15).add(0, 0.1, 0));
        struck(level, g);
    }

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
        List<Guard> guards = GUARDS.get(player.getUUID());
        if (guards == null) return;
        Entity direct = event.getSource().getDirectEntity(), cause = event.getSource().getEntity();
        Vec3 centre = player.position().add(0, player.getBbHeight() * 0.5, 0);
        Vec3 from = direct != null ? direct.position() : cause != null ? cause.position() : null;
        if (from == null) return;
        Vec3 way = from.subtract(centre).normalize();
        boolean blast = event.getSource().is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION);
        for (Guard g : guards) {
            if (!g.ready() && g.linger < 0) continue;
            boolean that = direct != null && g.threat == direct.getId() || cause != null && g.threat == cause.getId();
            // (a blast is wide: a hand anywhere on its side takes it; a watchful hand covers a wide reach of ways)
            boolean between = g.tip.subtract(centre).normalize().dot(way) > (blast ? 0.3 : g.post >= 0 ? 0.5 : 0.7);
            if (!that && !between) continue;
            event.setCanceled(true);
            struck(player.serverLevel(), g);
            if (cause instanceof LivingEntity striker && direct == cause) {
                // thrown back off the palm
                striker.knockback(0.9, -way.x, -way.z);
                striker.hurtMarked = true;
            }
            if (direct instanceof Projectile p && !(direct == cause)) take(player.serverLevel(), player, g, p);
            return;
        }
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

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        GUARDS.remove(event.getEntity().getUUID());
    }
}
