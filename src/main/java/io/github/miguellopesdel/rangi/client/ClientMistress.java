package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.network.MistressStrikePacket;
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
 * The Mistress's arms of shadow: the very arms everyone else borrows, drawn by the same hand ({@link ClientArms}).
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

    public static void strike(MistressStrikePacket packet) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        List<Lunge> lunges = LUNGES.computeIfAbsent(packet.mistress(), k -> new ArrayList<>());
        long now = level.getGameTime();
        int[] targets = packet.targets();
        for (int i = 0; i < targets.length; i++) {
            Entity target = level.getEntity(targets[i]);
            lunges.add(new Lunge(targets[i], i % 2 == 0 ? -1 : 1, now + i * .7, target == null ? null : target.getBoundingBox().getCenter()));
        }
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
            List<Lunge> lunges = LUNGES.getOrDefault(her.getId(), List.of());
            build(frame, her.getPosition(partial), Mth.rotLerp(partial, her.yBodyRotO, her.yBodyRot), her.tickCount + partial,
                    her.fury(partial), her.walkAnimation.speed(partial), her.sit(partial), clock, lunges, id -> {
                        Entity t = mc.level.getEntity(id);
                        return t == null ? null : t.getPosition(partial).add(0, t.getBbHeight() * .55, 0);
                    }, cam);
        }
        LUNGES.entrySet().removeIf(entry -> {
            entry.getValue().removeIf(l -> clock - l.start > REACH + HOLD + BACK);
            return entry.getValue().isEmpty() || mc.level.getEntity(entry.getKey()) == null;
        });
        ClientArms.draw(frame, pose, camera);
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

    /** Her arms are larger than a player's at rest; the one she sits on, larger still. */
    private static final double CARRY_GROW = 4;

    /**
     * Lays her arms into a frame: the resting wings; when she sits, one of them reaching down out of its tear and
     * round under her, palm up, holding her; then whatever lunges are under way. Pure: tests and previews call it too.
     */
    static void build(ClientArms.Frame frame, Vec3 feet, float bodyYaw, float time, float fury, float stride, float sit,
                      double clock, List<Lunge> lunges, IntFunction<Vec3> where, Vec3 cam) {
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
                ClientArms.hand(frame, wrist, fingers, back, side, .3 * CARRY_GROW, CARRY[11] + .03 * Math.sin(clock * .05), .2, clock, 4.1,
                        Math.max(.02, sat), root, cam);
            }
            for (int j = 0; j < pairs; j++) {
                double phase = side * 1.7 + j * 2.3;
                double bob = .08 * Math.sin(clock * .05 + phase);
                Vec3 wrist = on(feet, bodyYaw, side * (.95 + .35 * j + .35 * fury), 1.95 + .3 * j - .25 * fury + bob, -.55 - .25 * j);
                Vec3 c1 = root.add(along(bodyYaw, side * .15, .6, -.4));
                Vec3 c2 = wrist.add(0, .5, 0).add(along(bodyYaw, 0, 0, -.1));
                // (the arm she sits on draws back from its resting place as it goes to carry her)
                double grown = side > 0 ? Math.max(.02, 1 - sat) : 1;
                if (side > 0 && sat > .98) continue;
                ClientArms.arm(frame, root, c1, c2, wrist, GROW, clock, phase, grown, cam);
                Vec3 fingers = along(bodyYaw, side * .3, -.9, .25).normalize();
                // the back of the hand faces out, away from her; the palm turned in toward her
                Vec3 back = upright(along(bodyYaw, side, .15, -.2), fingers);
                double curl = .3 + .15 * Math.sin(clock * .06 + phase) + .4 * fury;
                ClientArms.hand(frame, wrist, fingers, back, side, .3 * GROW, curl, .3 - .15 * fury, clock, phase, grown, root, cam);
            }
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
            ClientArms.hand(frame, wrist, dir, back, lunge.side, .3 * LUNGE_GROW, .95, .1, clock, phase, Math.max(.02, grown), root, cam);
        }
    }
}
