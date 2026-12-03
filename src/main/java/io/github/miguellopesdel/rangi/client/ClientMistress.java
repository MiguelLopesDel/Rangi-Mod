package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * Amaya's arms of shadow: the very arms everyone else borrows, drawn by the same hand ({@link ClientArms}).
 * At rest they come out of the tears in her back and hover beside her like folded wings; when she strikes, they lunge
 * out to what she kills, close on it, and sink back.
 */
public final class ClientMistress {
    private static final double REACH = 3, HOLD = 4, BACK = 6;
    /** Her arms are larger than a player's at rest: the hand is {@code 0.3 × grow} blocks. */
    private static final double GROW = 4, LUNGE_GROW = 5;
    private static final Map<Integer, List<Lunge>> LUNGES = new HashMap<>();

    static final class Lunge {
        final int target, side;
        final double start;
        Vec3 seen;

        Lunge(int target, int side, double start, Vec3 seen) {
            this.target = target;
            this.side = side;
            this.start = start;
            this.seen = seen;
        }
    }

    private ClientMistress() {
    }

    public static void scorn(io.github.miguellopesdel.rangi.network.MistressScornPacket packet) {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(packet.mistress()) instanceof ArmsMistress her) her.scorned(packet.attacker());
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            LUNGES.clear();
            return;
        }
        double clock = mc.level.getGameTime() + partial;
        Vec3 cam = camera.getPosition();
        ClientArms.Frame frame = new ClientArms.Frame();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ArmsMistress her) || her.distanceToSqr(cam) > 160 * 160) continue;
            // (while her legion is out, its arms are hers: the resting ones are not drawn)
            if (ClientLegion.active(her.getId())) continue;
            // roused and struck, after her look, an arm flicks back at whoever did it
            int flick = her.flickDue();
            if (flick >= 0) {
                Entity t = mc.level.getEntity(flick);
                // (from her right: the left is brushing her shoulder)
                LUNGES.computeIfAbsent(her.getId(), k -> new ArrayList<>()).add(new Lunge(flick, -1, clock, t == null ? null : t.getBoundingBox().getCenter()));
            }
            List<Lunge> lunges = LUNGES.getOrDefault(her.getId(), List.of());
            // struck, she brushes her shoulder off with a hand of shadow; long idle, its fingers drum on the air
            float scorn = her.scorn(partial), bored = her.bored(partial);
            float dust = scorn > .25F && scorn < .8F ? Mth.sin((scorn - .25F) / .55F * Mth.PI) : 0;
            int kind = her.boredWith();
            float drum = kind == 1 ? Mth.sin(bored * Mth.PI) : 0;
            float stoop = MistressFigure.stooping(her.snowPhase(), her.snowTime(partial));
            // her umbrella covers her owner too, when near: it is held over the middle of them both
            Entity owner = mc.level.getEntity(her.ownerId());
            Vec3 cover = owner != null && owner.distanceToSqr(her) < 5 * 5 ? her.getPosition(partial).add(owner.getPosition(partial)).scale(.5) : null;
            build(frame, her.getPosition(partial), Mth.rotLerp(partial, her.yBodyRotO, her.yBodyRot), her.tickCount + partial,
                    her.fury(partial), her.walkAnimation.speed(partial), Math.max(her.sit(partial), her.carry(partial)) * (1 - her.asleep(partial)),
                    dust, drum, her.shelter(partial), cover, her.tuck(partial), her.asleep(partial), stoop,
                    her.snowPhase() == ArmsMistress.SNOW_GATHER ? her.snowSpot() : null, her.snowTime(partial),
                    her.chore(), her.chore() == ArmsMistress.CHORE_NONE ? null : her.choreSpot(), her.choreTime(partial), clock, lunges, id -> {
                        Entity t = mc.level.getEntity(id);
                        return t == null ? null : t.getPosition(partial).add(0, t.getBbHeight() * .55, 0);
                    }, cam);
            // whoever she carries, flying, sits in a hand of hers at her right side
            Entity rider = her.getFirstPassenger();
            if (rider != null) carryRider(frame, her, rider, partial, clock, cam);
        }
        LUNGES.entrySet().removeIf(entry -> {
            entry.getValue().removeIf(l -> clock - l.start > REACH + HOLD + BACK);
            return entry.getValue().isEmpty() || mc.level.getEntity(entry.getKey()) == null;
        });
        ClientArms.draw(frame, pose, camera);
    }

    /** A great hand of hers out of her right tear, palm up under the one she carries, fingers round before them. */
    private static void carryRider(ClientArms.Frame frame, ArmsMistress her, Entity rider, float partial, double clock, Vec3 cam) {
        float yaw = Mth.rotLerp(partial, her.yBodyRotO, her.yBodyRot);
        Vec3 feet = her.getPosition(partial);
        Vec3 tear = ArmsMistressRenderer.rift(-1, her.tickCount + partial);
        Vec3 root = on(feet, yaw, tear.x, tear.y, tear.z);
        Vec3 wrist = rider.getPosition(partial).add(along(yaw, .15, -.25, -.35));
        Vec3 c1 = root.add(along(yaw, -.45, -.25, -.3));
        Vec3 c2 = wrist.add(along(yaw, -.2, -.55, -.2));
        ClientArms.arm(frame, root, c1, c2, wrist, CARRY_GROW, clock, 4.1, 1, cam);
        Vec3 fingers = along(yaw, 0, .25, 1).normalize();
        Vec3 back = upright(new Vec3(0, -1, 0), fingers);
        ClientArms.hand(frame, wrist, fingers, back, handed(-1), .3 * CARRY_GROW, .35 + .03 * Math.sin(clock * .05), .2, clock, 4.1, 1, root, cam);
    }

    private static Vec3 lerp(Vec3 a, Vec3 b, double k) {
        return a.add(b.subtract(a).scale(k));
    }

    /** A point given on her (blocks, before her turn: x to her left, z ahead), in the world. */
    private static Vec3 on(Vec3 feet, float bodyYaw, double x, double y, double z) {
        double b = bodyYaw * Mth.DEG_TO_RAD, cos = Math.cos(b), sin = Math.sin(b);
        return feet.add(x * cos - z * sin, y, x * sin + z * cos);
    }

    private static Vec3 along(float bodyYaw, double x, double y, double z) {
        return on(Vec3.ZERO, bodyYaw, x, y, z);
    }

    /** {@code wanted}, made square to {@code forward} (the back of a hand must be), or straight up if they run together. */
    private static Vec3 upright(Vec3 wanted, Vec3 forward) {
        Vec3 back = wanted.subtract(forward.scale(wanted.dot(forward)));
        if (back.lengthSqr() < 1.0E-6) back = new Vec3(0, 1, 0).subtract(forward.scale(forward.y));
        return back.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : back.normalize();
    }

    /** How far her free hand points at what she strikes (0 to 1), from the lunges under way: up quickly, down slowly. */
    public static float strike(int mistress, double clock) {
        float most = 0;
        for (Lunge lunge : LUNGES.getOrDefault(mistress, List.of())) {
            double t = clock - lunge.start;
            if (t < 0 || t > REACH + HOLD + BACK + 4) continue;
            double k = t < REACH ? t / REACH : t < REACH + HOLD ? 1 : 1 - (t - REACH - HOLD) / (BACK + 4);
            most = Math.max(most, (float) (k * k * (3 - 2 * k)));
        }
        return most;
    }

    /**
     * Which hand a hand of hers is, for {@code ClientArms.hand}, from the side of her it hangs on: the hand's own
     * convention runs the other way round (given hers, the thumb came out behind a hanging hand, as a mirrored one).
     */
    private static int handed(int side) {
        return -side;
    }

    /** Her umbrella hand: long and broad enough to cover her and her owner beside her (its length, 0.3 of this). */
    private static final double SHELTER_GROW = 12;

    /** Her arms are larger than a player's at rest; the one she sits on, larger still. */
    private static final double CARRY_GROW = 4;

    /**
     * Lays her arms into a frame: the resting wings; when she sits, one of them reaching down out of its tear and
     * round under her, palm up, holding her; then whatever lunges are under way. Pure: tests and previews call it too.
     */
    static void build(ClientArms.Frame frame, Vec3 feet, float bodyYaw, float time, float fury, float stride, float sit,
                      float dust, float drum, float shelter, Vec3 cover, float tuckBack, float asleep, float stoop, Vec3 scoopAt, float scoopT,
                      int chore, Vec3 choreAt, float choreT, double clock, List<Lunge> lunges, IntFunction<Vec3> where, Vec3 cam) {
        // (a hand's moments: in and out over their span)
        double tuck = tuckBack <= 0 || tuckBack >= 1 ? 0 : Math.sin(tuckBack * Math.PI);
        int pairs = fury > .5F ? 2 : 1;
        double lift = MistressFigure.lift(time, stride, sit) * MistressFigure.SCALE;
        double sat = sit * sit * (3 - 2 * sit);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 tear = ArmsMistressRenderer.rift(side, time);
            Vec3 root = on(feet, bodyYaw, tear.x, tear.y + lift, tear.z);
            if (side > 0 && sat > .01) {
                // the arm she sits on: down behind her, behind her long hair, then in from behind and below; the palm up
                // under her seat, just beneath her thighs, and short fingers reaching forward that stop short of her knees
                // The arm she sits on, found by measuring it against her body from every side: the wrist (beside her right
                // hip, below the seat, a little forward), the two bends that bring it down behind her and in from the side,
                // the fingers' heading (across beneath her) and their curl. (Local, so a live class swap can take it.)
                double[] CARRY = {.58, -.34, .08, .48, -.48, -.3, .45, -.34, 0, -6, .25, .2};
                double seat = 17.2 * MistressFigure.SCALE + lift;
                Vec3 wrist = on(feet, bodyYaw, CARRY[0], seat + CARRY[1], CARRY[2]);
                Vec3 c1 = root.add(along(bodyYaw, CARRY[3], CARRY[4], CARRY[5]));
                Vec3 c2 = wrist.add(along(bodyYaw, CARRY[6], CARRY[7], CARRY[8]));
                ClientArms.arm(frame, root, c1, c2, wrist, CARRY_GROW, clock, 4.1, Math.max(.02, sat), cam);
                Vec3 fingers = along(bodyYaw, CARRY[9], CARRY[10], 1).normalize();
                Vec3 back = upright(new Vec3(0, -1, 0), fingers);
                ClientArms.hand(frame, wrist, fingers, back, handed(side), .3 * CARRY_GROW, CARRY[11] + .03 * Math.sin(clock * .05), .2, clock, 4.1,
                        Math.max(.02, sat), root, cam);
            }
            if (side > 0 && asleep > .01) {
                // asleep, she lies on a hand of hers: palm up under her back, fingers along her toward her head
                double[] BED = {.04, 1.12, .2, .6, -.55, .1, .45, -.35, .2, .08, -1, .25};
                Vec3 wrist = on(feet, bodyYaw, BED[0], BED[1], BED[2]);
                Vec3 c1 = root.add(along(bodyYaw, BED[3], BED[4], BED[5]));
                Vec3 c2 = wrist.add(along(bodyYaw, BED[6], BED[7], BED[8]));
                ClientArms.arm(frame, root, c1, c2, wrist, CARRY_GROW, clock, 4.1, Math.max(.02, asleep), cam);
                Vec3 fingers = along(bodyYaw, 0, BED[9], -1).normalize();
                ClientArms.hand(frame, wrist, fingers, upright(new Vec3(0, -1, 0), fingers), handed(side), .3 * CARRY_GROW, BED[11], .25, clock, 4.1,
                        Math.max(.02, asleep), root, cam);
            }
            for (int j = 0; j < pairs; j++) {
                double phase = side * 1.7 + j * 2.3;
                double bob = .08 * Math.sin(clock * .05 + phase);
                Vec3 wrist = on(feet, bodyYaw, side * (.95 + .35 * j + .35 * fury), 1.95 + .3 * j - .25 * fury + bob, -.55 - .25 * j);
                Vec3 fingers = along(bodyYaw, side * .3, -.9, .25).normalize();
                double grow = GROW, handGrow = GROW, spread = .3 - .15 * fury, open = 0;
                Vec3 backWanted = along(bodyYaw, side, .15, -.2);
                if (j == 0 && side > 0 && shelter > 0) {
                    // in the rain, her left arm holds a hand flat over her head, palm down: her umbrella
                    // a great hand, its palm centred over her (or over her and her owner, laid along from her to them),
                    // high enough to clear them both; the wrist back from the middle, the fingers on ahead
                    Vec3 middle = cover != null ? cover : feet;
                    Vec3 way = cover != null && cover.subtract(feet).horizontalDistanceSqr() > .04
                            ? new Vec3(cover.x - feet.x, 0, cover.z - feet.z).normalize() : along(bodyYaw, 0, 0, 1);
                    Vec3 over = new Vec3(middle.x, feet.y + 2.95 + lift, middle.z).subtract(way.scale(.3 * SHELTER_GROW * .45));
                    wrist = wrist.add(over.subtract(wrist).scale(shelter));
                    fingers = fingers.add(way.add(0, -.12, 0).normalize().subtract(fingers).scale(shelter)).normalize();
                    handGrow = Mth.lerp(shelter, GROW, SHELTER_GROW);
                    backWanted = backWanted.add(new Vec3(0, 1, 0).subtract(backWanted).scale(shelter));
                    open = shelter;
                }
                if (j == 0 && side < 0 && tuck > 0) {
                    // now and then her right arm comes small to her right ear and tucks a lock of hair back
                    Vec3 ear = on(feet, bodyYaw, -.37, 1.96 + lift, .02);
                    wrist = wrist.add(ear.subtract(wrist).scale(tuck));
                    fingers = fingers.add(along(bodyYaw, .25, -.25, -.9).normalize().subtract(fingers).scale(tuck)).normalize();
                    grow = Mth.lerp(tuck, GROW, 1.1);
                }
                if (j == 0 && side > 0 && dust > 0) {
                    // the left arm comes in small over her left shoulder and brushes it, three strokes back and forth
                    // (outside the shoulder, the fingers sweeping down its outer side: well clear of her face)
                    Vec3 brush = on(feet, bodyYaw, .56, 1.74 + lift + .04 * Math.sin(clock * 1.4), .04);
                    wrist = wrist.add(brush.subtract(wrist).scale(dust));
                    fingers = fingers.add(along(bodyYaw, -.6, -.6, .15).normalize().subtract(fingers).scale(dust)).normalize();
                    grow = Mth.lerp(dust, GROW, 1.0);
                }
                double cup = 0;
                if (j == 0 && side < 0 && scoopAt != null) {
                    // gathering snow: her right arm, small, scoops it off the ground three times and brings it to her
                    // cupped hands before her
                    double in = Mth.clamp(Math.min(scoopT / 6, (ArmsMistress.GATHER - scoopT) / 6), 0, 1);
                    double c = scoopT % 20 / 20;
                    Vec3 hands = on(feet, bodyYaw, 0, 1.2 + lift, .42), ground = scoopAt.add(0, .3, 0);
                    Vec3 at = c < .45 ? lerp(hands, ground, Mth.smoothstep(c / .45)) : c < .6 ? ground : lerp(ground, hands, Mth.smoothstep((c - .6) / .4));
                    wrist = lerp(wrist, at, in);
                    Vec3 reach = c < .6 ? new Vec3(0, -1, 0).add(along(bodyYaw, 0, 0, .3)) : hands.subtract(at).add(0, .2, 0);
                    fingers = lerp(fingers, reach.lengthSqr() < 1.0E-4 ? new Vec3(0, -1, 0) : reach.normalize(), in).normalize();
                    grow = Mth.lerp(in, GROW, 1.3);
                    cup = in;
                }
                if (j == 0 && side < 0 && drum > 0) wrist = wrist.add(0, -.03 * drum * Math.abs(Math.sin(clock * 1.6)), 0);
                Vec3 c1 = root.add(along(bodyYaw, side * .15, .6, -.4));
                Vec3 c2 = wrist.add(0, .5, 0).add(along(bodyYaw, 0, 0, -.1));
                if (j == 0 && side > 0 && shelter > 0) {
                    // (up behind her shoulder and over)
                    // (straight up out of her back and over, a little thicker to bear so great a hand)
                    c1 = c1.add(root.add(along(bodyYaw, .1, .8, -.25)).subtract(c1).scale(shelter));
                    c2 = c2.add(wrist.add(0, -.35, 0).subtract(c2).scale(shelter));
                    grow = Mth.lerp(shelter, GROW, GROW * 1.4);
                }
                if (j == 0 && side < 0 && tuck > 0) {
                    c1 = c1.add(root.add(along(bodyYaw, -.4, .2, -.1)).subtract(c1).scale(tuck));
                    c2 = c2.add(wrist.add(along(bodyYaw, -.3, .05, -.15)).subtract(c2).scale(tuck));
                }
                if (j == 0 && side > 0 && dust > 0) {
                    // (round the outside of her shoulder, low, never over her head)
                    c1 = c1.add(root.add(along(bodyYaw, .45, .15, -.15)).subtract(c1).scale(dust));
                    c2 = c2.add(wrist.add(along(bodyYaw, .3, .05, -.2)).subtract(c2).scale(dust));
                }
                // (the arm she sits on draws back from its resting place as it goes to carry her)
                // (asleep, her arms draw back into their tears)
                // (and while she stoops: they come from where her shoulders are when she stands)
                double grown = Math.max(.02, (side > 0 ? 1 - sat : 1) * (1 - .98 * Math.max(asleep, stoop)));
                if (side > 0 && sat > .98) continue;
                ClientArms.arm(frame, root, c1, c2, wrist, grow, clock, phase, grown, cam);
                // the back of the hand faces out, away from her; the palm turned in toward her
                Vec3 back = upright(backWanted, fingers);
                // (sheltering her, the fingers bend a little down: a dome over her)
                double curl = (.3 + .15 * Math.sin(clock * .06 + phase) + .4 * fury) * (1 - open) + .18 * open;
                // (drumming: the fingers tap, quick and even)
                if (j == 0 && side < 0) curl = Mth.lerp(drum, curl, .2 + .35 * Math.abs(Math.sin(clock * 1.6)));
                // (scooping, the fingers cup)
                curl = Mth.lerp(cup, curl, .62);
                // (sheltering her, the fingers lie together: one broad palm over her, not a fan)
                ClientArms.hand(frame, wrist, fingers, back, handed(side), .3 * (open > 0 ? handGrow : grow), curl, Mth.lerp(open, spread, .08), clock, phase, grown, root, cam);
            }
        }
        if (choreAt != null) {
            // a hand at a small task, out of the tear at her right: resting in the water as her owner fishes (bobbing,
            // fingers down in it), or out to a flower, plucking it, and back
            double grown, t = choreT;
            Vec3 wrist;
            if (chore == ArmsMistress.CHORE_FISH) {
                grown = Math.min(1, t / 12);
                wrist = choreAt.add(0, .06 * Math.sin(clock * .08), 0);
            } else {
                double out = t < ArmsMistress.PICK ? Mth.smoothstep(t / ArmsMistress.PICK) : 1 - Mth.smoothstep((t - ArmsMistress.PICK) / (ArmsMistress.FLOWER - ArmsMistress.PICK));
                grown = out;
                wrist = on(feet, bodyYaw, -.6, 1.3 + lift, .6).lerp(choreAt, out);
            }
            Vec3 tear = ArmsMistressRenderer.rift(-1, time);
            Vec3 root = on(feet, bodyYaw, tear.x, tear.y + lift, tear.z);
            Vec3 reach = wrist.subtract(root);
            double distance = Math.max(.5, reach.length());
            Vec3 dir = reach.scale(1 / distance);
            Vec3 c1 = root.add(along(bodyYaw, -.9, .5, -.4).scale(Math.min(1.6, distance * .35)));
            Vec3 c2 = wrist.subtract(dir.scale(Math.min(1.2, distance * .35))).add(0, .5, 0);
            Vec3 fingers = new Vec3(dir.x * .3, -1, dir.z * .3).normalize();
            ClientArms.arm(frame, root, c1, c2, wrist, 1.4, clock, 9.1, Math.max(.02, grown), cam);
            ClientArms.hand(frame, wrist, fingers, upright(dir, fingers), handed(-1), .3 * 1.4, chore == ArmsMistress.CHORE_FISH ? .25 : .7, .12,
                    clock, 9.1, Math.max(.02, grown), root, cam);
        }
        for (Lunge lunge : lunges) {
            double t = clock - lunge.start;
            if (t < 0 || t > REACH + HOLD + BACK) continue;
            double grown = t < REACH ? t / REACH : t < REACH + HOLD ? 1 : 1 - (t - REACH - HOLD) / BACK;
            grown = grown * grown * (3 - 2 * grown);
            Vec3 now = where.apply(lunge.target);
            if (now != null) lunge.seen = now;
            if (lunge.seen == null) continue;
            Vec3 tear = ArmsMistressRenderer.rift(lunge.side, time);
            Vec3 root = on(feet, bodyYaw, tear.x, tear.y + lift, tear.z);
            Vec3 wrist = lunge.seen;
            Vec3 reach = wrist.subtract(root);
            double distance = Math.max(.5, reach.length());
            Vec3 dir = reach.scale(1 / distance);
            // (out wide of her first, clear of her hair, then on to what it strikes)
            Vec3 c1 = root.add(along(bodyYaw, lunge.side * .9, .5, -.6).scale(Math.min(1.6, distance * .35)));
            Vec3 c2 = wrist.subtract(dir.scale(Math.min(1.2, distance * .35))).add(0, .4, 0);
            double phase = lunge.target * .37;
            ClientArms.arm(frame, root, c1, c2, wrist, LUNGE_GROW, clock, phase, Math.max(.02, grown), cam);
            // seizing from above: the back of the hand up, the palm down on what it takes
            Vec3 back = upright(new Vec3(0, 1, 0), dir);
            ClientArms.hand(frame, wrist, dir, back, handed(lunge.side), .3 * LUNGE_GROW, .95, .1, clock, phase, Math.max(.02, grown), root, cam);
        }
    }
}
