package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.authority.ImpossiblePath;
import io.github.miguellopesdel.rangi.network.PathPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Walking on everything, client side. The walker's frame is its surface: "up" is straight out of
 * it, the mouse turns the view around that up (and tilts it around the walker's right), input moves
 * it in the surface's plane, jumping pushes off, sneaking steps back toward it, and with nothing
 * underfoot it stays where it is (walking on air). The hitbox and eyes turn with the frame (see
 * PathBodyMixin), so the real block collision applies: it never passes through solid blocks.
 * <ul>
 *   <li>walk into a wall: the wall becomes the floor;</li>
 *   <li>jump into a ceiling: the ceiling becomes the floor;</li>
 *   <li>walk past the edge of the surface: the walker rolls over the edge onto the next face;</li>
 *   <li>R: back on the ground the normal way.</li>
 * </ul>
 * A turn only happens if the body fits where it would stand; the view swings round over a few ticks.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientPath {
    private static final int SWING_TICKS = 6;
    private static final Map<Integer, Direction> FEET = new HashMap<>();
    private static final Set<Integer> pushed = new HashSet<>();
    private static Object world;
    private static double lift;
    /** The rest of the view's swing after a turn, applied a share per tick. */
    private static Quaternionf swing = new Quaternionf();
    private static int swingLeft;
    /** The camera's up, eased toward the surface's up so the roll never snaps. */
    private static Vec3 viewUp = new Vec3(0, 1, 0);

    private ClientPath() {
    }

    public static void install() {
        ImpossiblePath.clientActive = p -> feet(p) != null;
        ImpossiblePath.clientFeet = ClientPath::feet;
    }

    public static void accept(PathPacket packet) {
        sync();
        var mc = Minecraft.getInstance();
        boolean self = mc.player != null && mc.player.getId() == packet.entityId();
        Direction before = FEET.get(packet.entityId());
        if (packet.feet() < 0) {
            if (self && before != null && before != Direction.DOWN) {
                // switched off on a wall: stand up the normal way, out of the wall
                Vec3 at = standing(mc.player, Direction.DOWN);
                FEET.remove(packet.entityId());
                mc.player.setPos(at.x, at.y, at.z);
            } else {
                FEET.remove(packet.entityId());
            }
            return;
        }
        if (self && before != null) {
            return; // our own turns are decided here; the server's echo changes nothing
        }
        FEET.put(packet.entityId(), Direction.values()[packet.feet() % 6]);
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            FEET.clear();
        }
    }

    public static Direction feet(Player p) {
        sync();
        return FEET.get(p.getId());
    }

    public static boolean controls(LocalPlayer p) {
        return feet(p) != null && !p.isPassenger() && !p.isSpectator();
    }

    private static Vec3 up(Direction g) {
        return Vec3.atLowerCornerOf(g.getOpposite().getNormal());
    }

    // ------------------------------------------------------------------ turning onto another surface

    /** Where the feet go when the walker stands on a surface the other way (the body's middle, on it). */
    private static Vec3 standing(LocalPlayer p, Direction g) {
        AABB box = p.getBoundingBox();
        Vec3 c = box.getCenter();
        double face = switch (g) {
            case DOWN -> box.minY;
            case UP -> box.maxY;
            case WEST -> box.minX;
            case EAST -> box.maxX;
            case NORTH -> box.minZ;
            case SOUTH -> box.maxZ;
        };
        return switch (g.getAxis()) {
            case X -> new Vec3(face, c.y, c.z);
            case Y -> new Vec3(c.x, face, c.z);
            case Z -> new Vec3(c.x, c.y, face);
        };
    }

    /** Turns the walker onto another surface if its body fits there. */
    private static boolean turn(LocalPlayer p, Direction g, Vec3 feet) {
        Direction old = feet(p);
        if (old == null || old == g) {
            return false;
        }
        AABB body = g == Direction.DOWN ? p.getDimensions(p.getPose()).makeBoundingBox(feet) : ImpossiblePath.body(p, feet, g);
        if (!p.level().noCollision(p, body.deflate(1.0E-4))) {
            return false;
        }
        FEET.put(p.getId(), g);
        p.setPos(feet.x, feet.y, feet.z);
        lift = 0;
        RangiNetwork.CHANNEL.sendToServer(new PathPacket(p.getId(), g.ordinal()));
        // the view swings with the body: whatever turns the old up into the new one
        swing = new Quaternionf().rotationTo(up(old).toVector3f(), up(g).toVector3f());
        swingLeft = SWING_TICKS;
        return true;
    }

    /** R: back on the ground the normal way. */
    public static boolean resetToGround() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !controls(p) || feet(p) == Direction.DOWN) {
            return false;
        }
        return turn(p, Direction.DOWN, standing(p, Direction.DOWN));
    }

    // ------------------------------------------------------------------ the look

    /** The mouse, in the surface's frame (called instead of Entity.turn for a turned walker). */
    public static void look(LocalPlayer p, double yawDelta, double pitchDelta) {
        Direction g = feet(p);
        Vec3 up = up(g);
        Vec3 f = p.getViewVector(1.0F);
        Vec3 right = f.cross(up);
        if (right.lengthSqr() < 1.0E-6) {
            right = new Vec3(1, 0, 0).cross(up);
            if (right.lengthSqr() < 1.0E-6) {
                right = new Vec3(0, 0, 1).cross(up);
            }
        }
        right = right.normalize();
        f = rotate(f, up, -Math.toRadians(yawDelta * 0.15));
        Vec3 tilted = rotate(f, right, -Math.toRadians(pitchDelta * 0.15));
        // never past straight up or straight down along the surface's own up
        if (Math.abs(tilted.dot(up)) < 0.995) {
            f = tilted;
        }
        apply(p, f);
    }

    private static Vec3 rotate(Vec3 v, Vec3 axis, double angle) {
        Vector3f r = new Quaternionf().rotationAxis((float) angle, (float) axis.x, (float) axis.y, (float) axis.z)
                .transform(v.toVector3f());
        return new Vec3(r.x(), r.y(), r.z());
    }

    /** Points the walker's view along f (yaw and pitch are how the rest of the game reads it). */
    private static void apply(LocalPlayer p, Vec3 f) {
        f = f.normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-f.x, f.z));
        float pitch = (float) Math.toDegrees(-Math.asin(Mth.clamp(f.y, -1, 1)));
        float dy = Mth.wrapDegrees(yaw - p.getYRot()), dp = pitch - p.getXRot();
        p.setYRot(p.getYRot() + dy);
        p.setXRot(pitch);
        p.yRotO += dy;
        p.xRotO += dp;
        p.setYHeadRot(p.getYRot());
    }

    // ------------------------------------------------------------------ walking

    /** Replaces Player.travel for the walker. */
    public static void travel(LocalPlayer p) {
        var mc = Minecraft.getInstance();
        Direction g = feet(p);
        Vec3 up = up(g), down = up.scale(-1);
        p.getAbilities().flying = false;
        p.setSwimming(false);

        if (swingLeft > 0) {
            // a share of the remaining swing each tick
            Quaternionf step = new Quaternionf().slerp(swing, 1.0F / swingLeft);
            Vector3f f = step.transform(p.getViewVector(1.0F).toVector3f());
            swing = new Quaternionf(step).conjugate().mul(swing);
            swingLeft--;
            apply(p, new Vec3(f.x(), f.y(), f.z()));
        }

        Vec3 look = p.getViewVector(1.0F);
        Vec3 fwd = look.subtract(down.scale(look.dot(down)));
        if (fwd.lengthSqr() < 1.0E-4) {
            fwd = Math.abs(up.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(0, 0, 1);
            fwd = fwd.subtract(up.scale(fwd.dot(up)));
        }
        fwd = fwd.normalize();
        Vec3 right = fwd.cross(up).normalize();

        int f = 0, s = 0;
        boolean jump = false, sneak = false, sprint = false;
        if (mc.screen == null) {
            f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            s = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            jump = mc.options.keyJump.isDown();
            sneak = mc.options.keyShift.isDown();
            sprint = mc.options.keySprint.isDown();
        }
        double speed = sneak ? 0.065 : sprint ? 0.28 : 0.2;
        Vec3 walk = fwd.scale(f).add(right.scale(s));
        if (walk.lengthSqr() > 1.0E-6) {
            walk = walk.normalize().scale(speed);
        }

        // On the ground the normal way, a fluid's real surface is a floor too (any fluid, flowing
        // or still): standing exactly on it, the feet are dry and lava does not burn.
        double surface = g == Direction.DOWN ? fluidSurface(p) : Double.NaN;
        if (!Double.isNaN(surface) && p.getY() < surface && surface - p.getY() < 1.6) {
            p.setPos(p.getX(), surface, p.getZ());
        }
        boolean onFluid = !Double.isNaN(surface) && Math.abs(p.getY() - surface) < 0.06;
        boolean grounded = onFluid || !p.level().noCollision(p, p.getBoundingBox().move(down.scale(0.06)));
        if (jump && grounded && lift <= 0) {
            lift = 0.42; // a jump pushes off the surface...
        } else if (sneak && !grounded) {
            lift = -0.18; // ...sneaking steps back down toward it...
        } else {
            lift *= 0.55; // ...and with nothing pushing, the walker holds where it stands
        }
        Vec3 motion = walk.add(up.scale(lift));
        Vec3 before = p.position();
        p.move(MoverType.SELF, motion);
        if (!Double.isNaN(surface) && before.y >= surface - 0.01 && p.getY() < surface) {
            p.setPos(p.getX(), surface, p.getZ()); // stepping down never sinks into the fluid
        }
        Vec3 moved = p.position().subtract(before);
        p.setDeltaMovement(Vec3.ZERO);
        ClientDomeStill.mine(p);
        p.fallDistance = 0.0F;
        p.setOnGround(grounded || p.onGround());

        if (swingLeft > 0) {
            return; // settle into one surface before turning onto another
        }
        // jumped into a ceiling: it becomes the floor
        if (lift > 0.05 && moved.dot(up) < lift * 0.3) {
            Direction ceiling = g.getOpposite();
            if (turn(p, ceiling, standing(p, ceiling))) {
                return;
            }
        }
        // walked into a wall: it becomes the floor
        Direction wall = blocked(walk, moved, g);
        if (wall != null && turn(p, wall, standing(p, wall))) {
            return;
        }
        // walked off the edge of the surface: roll over it onto the next face
        if (!grounded && walk.lengthSqr() > 1.0E-4 && lift <= 0.05) {
            edge(p, g, walk.normalize());
        }
    }

    /**
     * Over a convex edge: the walker just left its surface going "fwd"; if the block it stood on
     * is now behind-and-under it, that block's next face (facing fwd) becomes the floor.
     */
    private static void edge(LocalPlayer p, Direction g, Vec3 fwd) {
        Direction next = Direction.getNearest(-fwd.x, -fwd.y, -fwd.z); // the new feet point back where we came from
        if (next.getAxis() == g.getAxis()) {
            return;
        }
        Vec3 down = Vec3.atLowerCornerOf(g.getNormal());
        Vec3 feet = p.position();
        BlockPos under = BlockPos.containing(feet.add(down.scale(0.5)).subtract(fwd.scale(0.5)));
        if (p.level().getBlockState(under).getCollisionShape(p.level(), under).isEmpty()) {
            return;
        }
        // the face of that block the walker now stands on
        Vec3 faceCentre = Vec3.atCenterOf(under).add(Vec3.atLowerCornerOf(next.getOpposite().getNormal()).scale(0.5));
        Vec3 onFace = switch (next.getAxis()) {
            case X -> new Vec3(faceCentre.x, feet.y, feet.z);
            case Y -> new Vec3(feet.x, faceCentre.y, feet.z);
            case Z -> new Vec3(feet.x, feet.y, faceCentre.z);
        };
        turn(p, next, onFace.add(fwd.scale(0.1)));
    }

    /** Which wall stopped the walk (the in-plane axis whose motion was cut short), if any. */
    private static Direction blocked(Vec3 wanted, Vec3 moved, Direction g) {
        Direction best = null;
        double most = 0.02;
        for (Direction.Axis axis : Direction.Axis.values()) {
            if (axis == g.getAxis()) {
                continue;
            }
            double w = wanted.get(axis), m = moved.get(axis);
            if (Math.abs(w) > 0.05 && Math.abs(m) < Math.abs(w) * 0.2 && Math.abs(w) > most) {
                most = Math.abs(w);
                best = Direction.fromAxisAndDirection(axis, w > 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
            }
        }
        return best;
    }

    /**
     * The top of the fluid under the walker's feet (the highest one under its footprint), or NaN.
     * Looks a little above and below the feet, so walking onto water from a bank finds it.
     */
    private static double fluidSurface(LocalPlayer p) {
        var level = p.level();
        var box = p.getBoundingBox();
        double best = Double.NaN;
        int y0 = Mth.floor(p.getY() - 1.6), y1 = Mth.floor(p.getY() + 0.6);
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1e-6); x++) {
            for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1e-6); z++) {
                for (int y = y1; y >= y0; y--) {
                    BlockPos pos = new BlockPos(x, y, z);
                    var fluid = level.getFluidState(pos);
                    if (fluid.isEmpty()) {
                        continue;
                    }
                    double top = y + fluid.getHeight(level, pos);
                    if (Double.isNaN(best) || top > best) {
                        best = top;
                    }
                    break; // the topmost fluid of this column
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ the view

    /** The camera rolls so the walker's floor is "down" on screen, eased so it never snaps. */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return;
        }
        Direction g = feet(p);
        Vec3 want = g == null ? new Vec3(0, 1, 0) : up(g);
        viewUp = viewUp.lerp(want, 0.2).normalize();
        if (viewUp.y > 0.9999 && (g == null || g == Direction.DOWN)) {
            viewUp = new Vec3(0, 1, 0);
            return;
        }
        double yaw = Math.toRadians(event.getYaw()), pitch = Math.toRadians(event.getPitch());
        Vec3 f = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        Vec3 camRight = f.cross(new Vec3(0, 1, 0));
        if (camRight.lengthSqr() < 1.0E-6) {
            camRight = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw)); // looking straight up or down
        }
        camRight = camRight.normalize();
        Vec3 camUp = camRight.cross(f).normalize();
        Vec3 projected = viewUp.subtract(f.scale(viewUp.dot(f)));
        if (projected.lengthSqr() < 1.0E-6) {
            return;
        }
        double roll = Math.toDegrees(Math.atan2(projected.dot(camRight), projected.dot(camUp)));
        event.setRoll((float) (event.getRoll() + roll));
    }

    /** Walkers stand on their surface: the body turns about the feet, like its hitbox. */
    // Last, and only for a render that will happen: a handler that cancels Pre (another mod drawing
    // the player its own way) also skips Post, which would leave our pose pushed and break the frame.
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        if (event.isCanceled()) {
            return;
        }
        Direction g = feet(event.getEntity());
        if (g == null || g == Direction.DOWN) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pushed.add(event.getEntity().getId());
        Vec3 d = Vec3.atLowerCornerOf(g.getNormal());
        pose.mulPose(new Quaternionf().rotationTo(0, -1, 0, (float) d.x, (float) d.y, (float) d.z));
    }

    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        if (pushed.remove(event.getEntity().getId())) {
            event.getPoseStack().popPose();
        }
    }
}
