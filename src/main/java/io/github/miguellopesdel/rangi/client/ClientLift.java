package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.arms.BorneHands;
import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The hands that carry their owner, as clients see them: steered from the rider's own keys on the
 * rider's side, and drawn every frame just where they are, palms up, their arms out of tears in
 * the air behind and below. The rider stands on them: their shape is laid first, then fitted under
 * the rider's soles (measured on that same shape), and only then drawn.
 */
public final class ClientLift {
    private static final ClientArms.Frame FRAME = new ClientArms.Frame();
    /** How far the palms turn in toward each other (a bowl between them), and out to their own sides. */
    static final double TILT = Math.toRadians(21), OUT = Math.toRadians(7);
    /** The rider's soles: as wide and as long as a player's feet together. */
    static final double SOLE_WIDE = 0.5, SOLE_LONG = 0.25;

    private ClientLift() {
    }

    /** The rider's bidding, read from their own keys: ahead and aside as they walk, up as they jump, faster as they sprint. */
    public static void steer(BorneHands hands) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.getVehicle() != hands) return;
        hands.forward = player.input.forwardImpulse;
        hands.strafe = player.input.leftImpulse;
        hands.rising = player.input.jumping;
        hands.sprinting = mc.options.keySprint.isDown();
    }

    /**
     * The two hands, cupped as one holds out one's hands to be given something: side by side,
     * palms up and turned in toward each other, the edges of the little fingers together under the
     * rider's feet, fingers ahead closing up round them, thumbs at their sides; then moved up or
     * down until the rider's soles rest on them.
     */
    static HandShape.Pose[] hands(Vec3 at, float yaw, double grow, double clock) {
        return hands(at, yaw, grow, clock, null);
    }

    /**
     * The same, kept out of the world as well: what would go into a block bends away or draws in
     * (see {@link Contact#keepOut}), and the soles are fitted again on what is left; going into
     * nothing comes first.
     */
    static HandShape.Pose[] hands(Vec3 at, float yaw, double grow, double clock, Contact.Solid world) {
        HandShape.Pose[] hands = laid(at, yaw, grow, clock);
        if (world == null) return hands;
        // made smaller, if they must be, about the place under the rider's feet: that stays under them
        Vec3 under = new Vec3(at.x, at.y + BorneHands.PALMS, at.z);
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 2; i++) hands[i] = Contact.keepOut(world, hands[i], under);
            Contact.Rest rest = Contact.rest(Contact.Shape.of(hands), soles(at, yaw), at.y + BorneHands.PALMS);
            if (Math.abs(rest.lift()) < 1.0E-4) break;
            for (int i = 0; i < 2; i++) hands[i] = hands[i].moved(new Vec3(0, rest.lift(), 0));
        }
        for (int i = 0; i < 2; i++) hands[i] = Contact.keepOut(world, hands[i], under);
        return hands;
    }

    /** The hands as they are laid under their rider, before anything about them is looked at. */
    private static HandShape.Pose[] laid(Vec3 at, float yaw, double grow, double clock) {
        Vec3 fwd = Vec3.directionFromRotation(0, yaw);
        Vec3 side = fwd.cross(new Vec3(0, 1, 0)).normalize();
        double scale = 1 + 25 * grow;
        double len = 0.3 * scale * 0.72;
        double feet = at.y + BorneHands.PALMS;
        HandShape.Pose[] hands = new HandShape.Pose[2];
        for (int i = 0; i < 2; i++) {
            double s = i == 0 ? -1 : 1;
            Vec3 dir = fwd.scale(Math.cos(OUT)).add(side.scale(s * Math.sin(OUT))).normalize();
            Vec3 back = new Vec3(0, -Math.cos(TILT), 0).add(side.scale(s * Math.sin(TILT)));
            back = back.subtract(dir.scale(back.dot(dir))).normalize();
            // the palms meet under the middle (overlapping a little, all along, even where they narrow
            // to the wrist), the rider at the heel of them
            Vec3 palm = new Vec3(at.x, feet, at.z).add(side.scale(s * (len * 0.16 * 0.72 - 0.1))).add(fwd.scale(len * 0.06));
            Vec3 wrist = palm.subtract(dir.scale(len * 0.22));
            double phase = i * 1.7;
            double curl = 0.52 + 0.04 * Math.sin(clock * 0.07 + phase);
            double[] curls = new double[5];
            for (int f = 0; f < 4; f++) curls[f] = curl + 0.08 * Math.sin(clock * 0.08 + phase + f * 0.9);
            curls[4] = HandShape.thumbCurl(curl);
            // the fingers drawn together a little (fanned in, not out), so the little fingers, which meet
            // in the middle where the palms do, curl up beside each other and not across
            hands[i] = new HandShape.Pose(wrist, dir, back, i == 0 ? -1 : 1, len, curls, -0.16);
        }
        // fitted under the soles, as the hands are
        Contact.Rest rest = Contact.rest(Contact.Shape.of(hands), soles(at, yaw), feet);
        Vec3 lift = new Vec3(0, rest.lift(), 0);
        for (int i = 0; i < 2; i++) hands[i] = hands[i].moved(lift);
        return hands;
    }

    /** Points under the rider's soles. */
    static Vec3[] soles(Vec3 at, float yaw) {
        return Contact.sole(new Vec3(at.x, at.y + BorneHands.PALMS, at.z), yaw, SOLE_WIDE, SOLE_LONG);
    }

    /**
     * The way of one hand's arm: out of a tear behind and below its side, under and up to the
     * wrist; kept clear of the world (the tear out of the ground, the arm over whatever is in its
     * way), these hands breaking nothing. Root, the two middle points, and the wrist.
     */
    static Vec3[] armPath(Vec3 at, float yaw, int i, HandShape.Pose hand, Contact.Solid world) {
        Vec3 fwd = Vec3.directionFromRotation(0, yaw);
        Vec3 side = fwd.cross(new Vec3(0, 1, 0)).normalize();
        double s = i == 0 ? -1 : 1;
        Vec3 wrist = hand.wrist();
        Vec3 root = at.add(side.scale(s * 2.6)).subtract(fwd.scale(5.0)).subtract(0, 3.2, 0);
        double reach = Math.max(2, wrist.distanceTo(root));
        Vec3 rise = root.lerp(wrist, 0.35).subtract(0, Math.min(reach * 0.15, 1.2), 0);
        Vec3 c = wrist.subtract(hand.forward().scale(Math.min(reach * 0.3, 2))).subtract(0, 0.7, 0);
        if (world != null) {
            Vec3[] clear = Contact.clearArm(world, root, rise, c, wrist, ARM_RADIUS, 0.85);
            root = clear[0];
            rise = clear[1];
            c = clear[2];
        }
        return new Vec3[]{root, rise, c, wrist};
    }

    /** How thick these arms are along their way, at most (as drawn at their scale). */
    static final double ARM_RADIUS = 0.35;

    /** Draws the hands carrying a rider: each with its arm out of a tear behind and below. */
    static void carry(ClientArms.Frame frame, Vec3 at, float yaw, double grow, double clock, Vec3 cam) {
        var level = Minecraft.getInstance().level;
        carry(frame, at, yaw, grow, clock, cam, level == null ? null : Contact.of(level));
    }

    static void carry(ClientArms.Frame frame, Vec3 at, float yaw, double grow, double clock, Vec3 cam, Contact.Solid world) {
        HandShape.Pose[] hands = hands(at, yaw, grow, clock, world);
        double scale = 1 + 25 * grow;
        for (int i = 0; i < 2; i++) {
            HandShape.Pose hand = hands[i];
            Vec3[] way = armPath(at, yaw, i, hand, world);
            Vec3 root = way[0];
            ClientArms.arm(frame, root, way[1], way[2], way[3], scale * 0.55, clock, i * 1.7, grow, cam);
            ClientArms.hand(frame, hand, grow, root, cam);
            frame.puffs.add(new ClientArms.Puff(root.subtract(cam), 1.6 * grow, (float) (0.5 * grow)));
        }
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = camera.getPosition();
        FRAME.reset();
        boolean any = false;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof BorneHands hands)) continue;
            if (hands.getFirstPassenger() != null && ClientArms.hidden(hands.getFirstPassenger().getId())) continue;
            Vec3 at = hands.getPosition(partial);
            if (at.distanceToSqr(cam) > 200 * 200) continue;
            any = true;
            double grow = Math.min(1, (hands.tickCount + partial) / 6.0);
            float yaw = Mth.rotLerp(partial, hands.yRotO, hands.getYRot());
            carry(FRAME, at, yaw, grow, mc.level.getGameTime() + partial, cam);
        }
        if (any) ClientArms.draw(FRAME, pose, camera);
    }
}
