package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.EyeMode;
import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Sight (Cosmic Eye): you look through the eye. The view is the eye's own, hanging in the sky
 * around you; it opens looking down at you and your surroundings. Moving it moves the eye itself:
 * the server is told, everyone sees it there, and it sees (and keeps watch) from there.
 * <ul>
 *   <li>the mouse turns the eye's gaze;</li>
 *   <li>the scroll wheel zooms its lens, like a camera's (1x to 64x; the gaze turns finer with it);</li>
 *   <li>the movement keys move the eye itself around the world, round the spot it is looking at,
 *       to see it from other sides (A/D round it, W/S higher or lower in the sky, space/shift
 *       nearer or farther; Ctrl faster), and it keeps looking at that spot as it goes.</li>
 * </ul>
 * Your body stays where it is, still, until the eye leaves sight mode or closes.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientEyeSight {
    /** The eye's point of view: an entity of our own, never added to the world. */
    private static Entity view;
    /** Where the eye hangs, round the body: bearing, height in the sky, distance. */
    private static double bearing, elevation, distance;
    private static double zoom = 1.0;
    private static boolean told;
    public static final double MAX_ZOOM = 64.0, NEAREST = CosmicEyeEntity.SIGHT_NEAREST, FARTHEST = CosmicEyeEntity.SIGHT_FARTHEST;
    private static final double MIN_ELEVATION = CosmicEyeEntity.SIGHT_LOWEST, MAX_ELEVATION = CosmicEyeEntity.SIGHT_HIGHEST;
    /** What the server was last told (only changes are sent). */
    private static double sentBearing = Double.NaN, sentElevation, sentDistance;

    private ClientEyeSight() {
    }

    private static CosmicEyeEntity ownSightEye(LocalPlayer player) {
        for (CosmicEyeEntity eye : ClientEyes.get()) {
            if (eye.casterEntityId() == player.getId() && eye.getMode() == EyeMode.SIGHT && !eye.isClosing()
                    && eye.getAge() >= CosmicEyeEntity.LID_END) {
                return eye;
            }
        }
        return null;
    }

    public static boolean seeing() {
        return view != null && Minecraft.getInstance().getCameraEntity() == view;
    }

    /** Where the eye is now, round the body. */
    private static Vec3 eyePoint(LocalPlayer player) {
        return CosmicEyeEntity.sightPoint(player.getEyePosition(), bearing, elevation, distance);
    }

    /** The eye itself goes where it was moved: the server is told (only when it changed). */
    private static void tellServer() {
        if (bearing != sentBearing || elevation != sentElevation || distance != sentDistance) {
            sentBearing = bearing;
            sentElevation = elevation;
            sentDistance = distance;
            io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.sendToServer(
                    new io.github.miguellopesdel.rangi.network.EyeSightPacket(bearing, elevation, distance));
        }
    }

    /** Turns the gaze (the player's look, which the view follows) toward a point. */
    private static void lookAt(LocalPlayer player, Vec3 from, Vec3 at) {
        Vec3 d = at.subtract(from);
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        player.setYRot(yaw);
        player.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));
        player.yRotO = player.getYRot();
        player.xRotO = player.getXRot();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        CosmicEyeEntity eye = player == null || mc.level == null ? null : ownSightEye(player);
        if (eye == null) {
            if (view != null) {
                if (player != null && mc.getCameraEntity() == view) {
                    mc.setCameraEntity(player);
                }
                view = null;
                zoom = 1.0;
                told = false;
                sentBearing = Double.NaN;
            }
            return;
        }
        if (view == null || view.level() != mc.level) {
            // it opens where the eye is, looking down at you
            Vec3 rel = eye.renderAnchor(1.0F).subtract(player.getEyePosition());
            bearing = Math.atan2(rel.z, rel.x);
            elevation = Mth.clamp(Math.asin(Mth.clamp(rel.y / Math.max(rel.length(), 1e-3), -1, 1)), MIN_ELEVATION, MAX_ELEVATION);
            distance = Mth.clamp(rel.length(), NEAREST, FARTHEST);
            view = new Marker(EntityType.MARKER, mc.level);
            Vec3 at = eyePoint(player);
            view.setPos(at.x, at.y, at.z);
            lookAt(player, at, player.position());
        }
        if (!told) {
            told = true;
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.message.eye_sight_hint")
                    .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        }
        moveEye(mc, player);
        tellServer();
        Vec3 at = eyePoint(player);
        view.setOldPosAndRot();
        view.setPos(at.x, at.y, at.z);
        view.setYRot(player.getYRot());
        view.setXRot(player.getXRot());
        view.yRotO = player.yRotO;
        view.xRotO = player.xRotO;
        if (mc.getCameraEntity() != view) {
            mc.setCameraEntity(view);
        }
    }

    /** The movement keys move the eye round the spot it is looking at, and it keeps looking there. */
    private static void moveEye(Minecraft mc, LocalPlayer player) {
        var keys = mc.options;
        double turn = 0, rise = 0, near = 0;
        if (keys.keyLeft.isDown()) turn -= 1;
        if (keys.keyRight.isDown()) turn += 1;
        if (keys.keyUp.isDown()) rise += 1;
        if (keys.keyDown.isDown()) rise -= 1;
        if (keys.keyJump.isDown()) near -= 1;
        if (keys.keyShift.isDown()) near += 1;
        if (turn == 0 && rise == 0 && near == 0) {
            return;
        }
        double fast = keys.keySprint.isDown() ? 4.0 : 1.0;
        Vec3 from = eyePoint(player);
        // the spot looked at: where the gaze meets the world (or far along it)
        Vec3 to = from.add(player.getLookAngle().scale(400.0));
        Vec3 spot = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)).getLocation();
        bearing += Math.toRadians(1.5) * turn * fast;
        elevation = Mth.clamp(elevation + Math.toRadians(1.0) * rise * fast, MIN_ELEVATION, MAX_ELEVATION);
        distance = Mth.clamp(distance + 2.0 * near * fast, NEAREST, FARTHEST);
        lookAt(player, eyePoint(player), spot);
    }

    /** The wheel zooms the eye's lens while looking through it (instead of turning the hotbar). */
    @SubscribeEvent
    public static void onScroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent event) {
        if (seeing()) {
            zoom = Mth.clamp(zoom * (event.getScrollDelta() > 0 ? 1.25 : 0.8), 1.0, MAX_ZOOM);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onFov(net.minecraftforge.client.event.ViewportEvent.ComputeFov event) {
        if (seeing() && zoom > 1.0) {
            event.setFOV(event.getFOV() / zoom);
        }
    }

    /** Zoomed in, the gaze turns finer: the more zoomed, the slower (see MouseHandlerMixin). */
    public static double turnScale() {
        return seeing() && zoom > 1.0 ? 1.0 / zoom : 1.0;
    }

    /** While looking through the eye, the body does not walk. */
    @SubscribeEvent
    public static void onMovement(MovementInputUpdateEvent event) {
        if (seeing()) {
            var input = event.getInput();
            input.forwardImpulse = 0;
            input.leftImpulse = 0;
            input.up = input.down = input.left = input.right = false;
            input.jumping = false;
            input.shiftKeyDown = false;
        }
    }
}
