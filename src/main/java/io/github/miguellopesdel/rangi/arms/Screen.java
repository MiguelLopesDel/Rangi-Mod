package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * While the legion hunts, it also keeps whatever comes at its owner off them. Every foe coming their
 * way is weighed by how hard it could strike them (a blow that could kill them outright weighs most);
 * the nearest arms go for it (from wherever they are: they have to get there, the faster the more it
 * matters) and, once they have it, throw it away and aside. More arms go for the more dangerous. And
 * when too many come at once, or something deadly is already close, the whole legion gathers into a
 * ball about its owner and swells out, every hand at once, throwing everything about them away in every
 * direction.
 */
final class Screen {
    /** Ticks an arm goes after a foe before it gives up; ticks it keeps between them and the foe after throwing it. */
    static final int CHASE = 60, AFTER = 10;
    /** The swelling ball: ticks to gather, ticks to swell, how wide it swells, and ticks before it may swell again. */
    static final int GATHER = 10, SWELL = 8, REST = 160;
    static final double BALL = 2.2, WIDE = 18;

    private Screen() {
    }

    /** How hard a creature could strike the owner, as a share of all the life they have (one or more: it could kill them). */
    static double danger(LivingEntity owner, LivingEntity foe) {
        double blow = foe.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? foe.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0;
        if (foe instanceof Creeper) blow = Math.max(blow, 40);
        // (what strikes from afar, or has no blow of its own to go by: by how strong it is)
        if (blow <= 0) blow = Math.min(30, foe.getMaxHealth() * 0.1);
        return blow / Math.max(1, owner.getHealth() + owner.getAbsorptionAmount());
    }

    /** Whether a creature is coming at the owner: hostile to them, and drawing nearer (or already near). */
    static boolean coming(ArmsWielder w, LivingEntity foe, Legion.Host host) {
        if (!Legion.isPrey(w, foe, Legion.huntsPlayers(host)) || Legion.untouchable(host, foe, foe.level().getGameTime())) return false;
        LivingEntity owner = w.guarded();
        boolean hostile = foe instanceof Enemy || foe instanceof Mob m && m.getTarget() == owner || foe instanceof Player;
        if (!hostile) return false;
        Vec3 to = owner.position().subtract(foe.position());
        double d = to.length();
        if (d < 5) return true;
        Vec3 v = foe.getDeltaMovement();
        return v.x * to.x + v.z * to.z > 0.02 * d || foe instanceof Mob m && m.getTarget() == owner && d < Ranges.WATCH_NEAR;
    }

    /** How many arms go for a foe, by how much it matters. */
    static int arms(double danger, double distance) {
        if (danger >= 1) return 4;
        if (danger >= 0.3) return 2;
        return distance < Ranges.WATCH_NEAR ? 1 : 0;
    }

    /** The legion's own part in it, each tick: whether to swell, and who goes for what. */
    static void command(ServerLevel level, ArmsWielder w, Legion.Host host, long now) {
        LivingEntity owner = w.guarded();
        List<LivingEntity> foes = new ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, owner.getBoundingBox().inflate(Ranges.WATCH), e -> coming(w, e, host)))
            foes.add(e);
        if (host.swellAt == Long.MIN_VALUE && now >= host.swellAgain && crowded(owner, foes)) {
            host.swellAt = now;
            host.swellCentre = owner.position().add(0, owner.getBbHeight() * 0.5, 0);
            // every hand lets go of what it is doing, and comes
            for (Legion.Arm a : host.arms) {
                if (a.shell) continue; // (the dome stays closed)
                if (a.held != null) a.held.fallDistance = 0;
                Legion.reset(a, 0);
            }
            for (Legion.Fight f : host.fights.values()) {
                f.crew.clear();
                f.holder = null;
            }
            level.playSound(null, owner.blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 2.0F, 0.6F);
        }
        if (host.swellAt != Long.MIN_VALUE) {
            swell(level, w, host, now);
            return;
        }
        // who goes for what: the most dangerous first, the nearest arms to each
        foes.sort(java.util.Comparator.comparingDouble((LivingEntity e) -> -danger(owner, e)));
        for (LivingEntity foe : foes) {
            double d = Ranges.gap(foe, owner.position());
            int want = arms(danger(owner, foe), d), have = 0;
            for (Legion.Arm a : host.arms) if (a.duty == Legion.Duty.SCREEN && a.targetId == foe.getId()) have++;
            if (have >= want) continue;
            List<Legion.Arm> free = new ArrayList<>();
            for (Legion.Arm a : host.arms) if (spare(host, a)) free.add(a);
            Vec3 at = foe.position();
            free.sort(java.util.Comparator.comparingDouble(a -> a.tip.distanceToSqr(at)));
            for (int k = 0; k < free.size() && have < want; k++, have++) send(host, free.get(k), foe);
        }
    }

    /** Whether an arm may be sent: not already keeping a foe off, nor holding anything, nor in the middle of a blow. */
    private static boolean spare(Legion.Host host, Legion.Arm a) {
        if (a.shell || a.duty == Legion.Duty.SCREEN || a.held != null) return false;
        if (a.duty == Legion.Duty.HOLD || a.duty == Legion.Duty.CATCH) return false;
        return a.duty != Legion.Duty.STRIKE || a.task == 0;
    }

    private static void send(Legion.Host host, Legion.Arm a, LivingEntity foe) {
        // out of whatever fight it was in
        for (Legion.Fight f : host.fights.values()) f.crew.remove(a);
        Legion.reset(a, 0);
        a.duty = Legion.Duty.SCREEN;
        Legion.setTarget(a, foe);
        a.timer = CHASE;
        a.task = 0;
        a.grip = Legion.Grip.REACH;
    }

    /** Too many coming at once, or something that could kill them already close. */
    static boolean crowded(LivingEntity owner, List<LivingEntity> foes) {
        int near = 0;
        boolean deadly = false, deadlyClose = false;
        for (LivingEntity e : foes) {
            double d = Ranges.gap(e, owner.position());
            if (d < Ranges.CROWD) near++;
            if (danger(owner, e) >= 1) {
                if (d < 7) deadly = true;
                if (d < 3.5) deadlyClose = true;
            }
        }
        return near >= 6 || deadly && near >= 3 || deadlyClose;
    }

    /** Where an arm stands in the ball: spread evenly over a sphere (a golden spiral), so many out from its middle. */
    static Vec3 onBall(int index, int count, double radius) {
        double y = 1 - (index + 0.5) * 2.0 / count, r = Math.sqrt(Math.max(0, 1 - y * y));
        double a = index * Math.PI * (3 - Math.sqrt(5));
        return new Vec3(Math.cos(a) * r, y, Math.sin(a) * r).scale(radius);
    }

    /** The ball: gathered close about its owner, then swelling out, throwing away whatever it meets. */
    private static void swell(ServerLevel level, ArmsWielder w, Legion.Host host, long now) {
        LivingEntity owner = w.guarded();
        int t = (int) (now - host.swellAt);
        // it gathers about where its owner is, and swells from there
        if (t < GATHER) host.swellCentre = owner.position().add(0, owner.getBbHeight() * 0.5, 0);
        if (t == GATHER) {
            level.playSound(null, owner.blockPosition(), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 2.5F, 0.5F);
            level.playSound(null, owner.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 2.0F, 0.6F);
        }
        if (t >= GATHER && t < GATHER + SWELL) {
            double was = radius(t - 1), now2 = radius(t);
            Vec3 c = host.swellCentre;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(now2 + 2),
                    e -> e != owner && Legion.isPrey(w, e, Legion.huntsPlayers(host)))) {
                Vec3 away = e.position().add(0, e.getBbHeight() * 0.5, 0).subtract(c);
                double d = away.length();
                // what the swelling shell meets this tick (and what was inside it, overtaken)
                if (d > now2 + 1.5 || d < was - 3 && t > GATHER) continue;
                Vec3 way = d < 1e-4 ? new Vec3(1, 0, 0) : away.scale(1 / d);
                double push = 2.2 + 1.6 * Math.min(1, now2 / WIDE);
                e.setDeltaMovement(way.x * push, 0.5 + Math.max(0, way.y) * push, way.z * push);
                e.hurtMarked = true;
                if (host.struck.getOrDefault(e.getId(), Long.MIN_VALUE) < host.swellAt) {
                    e.invulnerableTime = 0;
                    Legion.hit(host, w, e, Math.max(4.0F, e.getMaxHealth() * 0.05F));
                    host.struck.put(e.getId(), now);
                }
            }
            for (int k = 0; k < 24; k++) {
                Vec3 p = c.add(onBall(k * 5, 120, now2));
                level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 1, 0.2, 0.2, 0.2, 0.05);
            }
        }
        if (t >= GATHER + SWELL + 4) {
            host.swellAt = Long.MIN_VALUE;
            host.swellAgain = now + REST;
            for (Legion.Arm a : host.arms) if (!a.shell) Legion.reset(a, 4);
        }
    }

    /** How far out the ball is, so many ticks after it began. */
    static double radius(int t) {
        if (t < GATHER) return BALL;
        double f = Mth.clamp((t - GATHER) / (double) SWELL, 0, 1);
        return BALL + (WIDE - BALL) * (1 - (1 - f) * (1 - f));
    }

    /**
     * An arm's part in it, this tick (true if it has one): in the ball, its place on it; going for a foe,
     * after it (as fast as an arm reaching goes), and once it has it, throws it away from its owner and
     * aside, then keeps between them a moment.
     */
    static boolean arm(ServerLevel level, ArmsWielder w, Legion.Host host, Legion.Arm arm, long now) {
        LivingEntity owner = w.guarded();
        if (arm.shell) return false;
        if (host.swellAt != Long.MIN_VALUE) {
            int t = (int) (now - host.swellAt);
            arm.goal = host.swellCentre.add(onBall(arm.index, host.arms.length, radius(t)));
            arm.grip = t < GATHER ? Legion.Grip.FIST : Legion.Grip.OPEN;
            return true;
        }
        if (arm.duty != Legion.Duty.SCREEN) return false;
        LivingEntity foe = Legion.target(arm);
        if (foe == null || !foe.isAlive() || Ranges.gap(foe, owner.position()) > Ranges.WATCH_LOST || --arm.timer <= 0) {
            Legion.reset(arm, 6);
            return true;
        }
        Vec3 c = foe.position().add(0, foe.getBbHeight() * 0.5, 0);
        if (arm.task == 1) {
            // thrown: between them and it a moment, then free
            arm.goal = owner.position().add(0, 1.4, 0).lerp(c, 0.4);
            arm.grip = Legion.Grip.OPEN;
            if (arm.timer > AFTER) arm.timer = AFTER;
            return true;
        }
        arm.goal = c;
        // the more it matters, the faster it goes (a reaching hand goes fast; a fist, faster)
        arm.grip = danger(owner, foe) >= 1 ? Legion.Grip.FIST : Legion.Grip.REACH;
        if (arm.tip.distanceTo(c) <= Ranges.SCREEN_TOUCH + foe.getBbWidth() * Ranges.SCREEN_TOUCH_WIDTH) {
            throwAway(level, w, host, foe, arm, now);
            arm.task = 1;
            arm.timer = AFTER;
        }
        return true;
    }

    /** A foe thrown away from the owner and to one side (the side the hand came from), hard, and hurt a little. */
    static void throwAway(ServerLevel level, ArmsWielder w, Legion.Host host, LivingEntity foe, Legion.Arm arm, long now) {
        LivingEntity owner = w.guarded();
        Vec3 away = foe.position().subtract(owner.position());
        away = new Vec3(away.x, 0, away.z);
        if (away.lengthSqr() < 1e-4) away = arm.tip.subtract(arm.root).multiply(1, 0, 1);
        away = away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
        Vec3 side = new Vec3(-away.z, 0, away.x).scale(arm.index % 2 == 0 ? 1 : -1);
        // (one too big for a hand is only struck, where it stands)
        boolean thrown = Ranges.holdable(foe);
        if (thrown) {
            double power = danger(owner, foe) >= 1 ? 3.2 : 2.2;
            // (the heavy are not thrown as far)
            power /= Math.max(1, Math.sqrt(foe.getBbWidth() * foe.getBbWidth() * foe.getBbHeight() / 1.2));
            Vec3 fling = away.scale(0.8).add(side.scale(0.5)).normalize().scale(Math.max(1.2, power));
            foe.setDeltaMovement(fling.x, 0.55, fling.z);
            foe.hurtMarked = true;
        }
        foe.invulnerableTime = 0;
        Legion.hit(host, w, foe, Math.max(2.0F, foe.getMaxHealth() * 0.02F));
        host.struck.put(foe.getId(), now);
        // (thrown off only to keep it away: the arms go after it to finish it)
        if (thrown) host.flung.put(foe.getId(), now);
        if (foe instanceof Mob m && m.getTarget() == owner) m.setTarget(null);
        Vec3 at = foe.position().add(0, foe.getBbHeight() * 0.5, 0);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.1);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 1.2F, 0.9F);
    }
}
