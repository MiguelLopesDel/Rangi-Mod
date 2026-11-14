package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.arms.Uproot;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.UprootBoxPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Marking a whole stretch of the world to tear out, before the hands take it: two small hands come out of the
 * air about where one looks, and one sees from behind one of them and flies it (as one flies watching: the keys
 * to go, jumping and crouching up and down, running faster; the mouse to turn). A click sets that hand where it
 * is (one corner of the box), and the other is flown next; the right button takes the last back. V tears out
 * the box between the two corners; leaving (the pause key) gives it up. Meanwhile one's own body stands still.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientMountainPick {
    /** How fast a hand flies (blocks a tick), running faster; how far behind and over it one sees from. */
    private static final double SPEED = 0.7, FAST = 2.4, BEHIND = 4.0, ABOVE = 1.2;
    /** How big the small hands are drawn (as long as a hand that size is). */
    private static final float SIZE = 1.1F;

    private static boolean active;
    private static final Vec3[] HAND = new Vec3[2];
    private static final BlockPos[] SET = new BlockPos[2];
    private static int current;
    private static Marker eye;
    private static long told;

    private ClientMountainPick() {
    }

    public static boolean active() {
        return active;
    }

    private static int key(Minecraft mc) {
        return -mc.player.getId() - 90_000_000;
    }

    /** V pressed: marking starts (the arms set to tear up a mountain, nothing held), or what is marked is torn out. True if it was this. */
    public static boolean press(Minecraft mc) {
        if (active) {
            confirm(mc);
            return true;
        }
        if (mc.player == null || mc.level == null || mc.screen != null || !ClientUproot.mountainChosen()
                || ClientUproot.ownHolding() || ClientUproot.ownBusy()) return false;
        start(mc);
        return true;
    }

    private static void start(Minecraft mc) {
        var p = mc.player;
        HitResult hit = p.pick(128, 1.0F, false);
        Vec3 look = p.getLookAngle();
        Vec3 at = hit.getType() == HitResult.Type.MISS ? p.getEyePosition().add(look.scale(32)) : hit.getLocation();
        Vec3 side = look.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : side.normalize();
        HAND[0] = at.add(side.scale(-5)).add(0, 3, 0);
        HAND[1] = at.add(side.scale(5)).add(0, 3, 0);
        SET[0] = SET[1] = null;
        current = 0;
        eye = new Marker(EntityType.MARKER, mc.level);
        Vec3 cam = camera(p.getLookAngle());
        eye.setPos(cam.x, cam.y, cam.z);
        eye.setOldPosAndRot();
        mc.setCameraEntity(eye);
        active = true;
        mc.player.displayClientMessage(Component.translatable("rangi.uproot.pick.start").withStyle(ChatFormatting.GOLD), false);
    }

    private static void stop(Minecraft mc) {
        if (!active) return;
        active = false;
        if (mc.player != null) {
            mc.setCameraEntity(mc.player);
            ClientLegion.accept(LegionPacket.gone(key(mc)));
        }
        eye = null;
    }

    /** V: the box between the two corners torn out (both must be set). */
    private static void confirm(Minecraft mc) {
        if (SET[0] == null || SET[1] == null) {
            mc.player.displayClientMessage(Component.translatable("rangi.uproot.pick.need").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        RangiNetwork.CHANNEL.sendToServer(new UprootBoxPacket(SET[0], SET[1]));
        stop(mc);
    }

    /** A click: the hand flown set where it is; the other flown next. */
    private static void set(Minecraft mc) {
        SET[current] = BlockPos.containing(HAND[current]);
        if (SET[1 - current] == null) current = 1 - current;
        else mc.player.displayClientMessage(Component.translatable("rangi.uproot.pick.ready").withStyle(ChatFormatting.GOLD), true);
        mc.player.playSound(net.minecraft.sounds.SoundEvents.WOOL_PLACE, 0.8F, 0.7F);
    }

    /** The right button: the last corner set taken back, its hand flown again. */
    private static void undo() {
        if (SET[current] != null) SET[current] = null;
        else if (SET[1 - current] != null) {
            current = 1 - current;
            SET[current] = null;
        }
    }

    /** Where one sees from: behind the hand flown, a little over it, the way one looks. */
    private static Vec3 camera(Vec3 look) {
        return HAND[current].subtract(look.scale(BEHIND)).add(0, ABOVE, 0);
    }

    /** The corners of the box as it stands: those set, and where the other hand is if it is not. */
    private static BlockPos corner(int k) {
        return SET[k] != null ? SET[k] : BlockPos.containing(HAND[k]);
    }

    // ------------------------------------------------------------------ the keys and the mouse

    /** The keys move the hand flown, not one's own body. */
    @SubscribeEvent
    public static void move(MovementInputUpdateEvent event) {
        if (!active) return;
        var in = event.getInput();
        Minecraft mc = Minecraft.getInstance();
        if (SET[current] == null && mc.player != null) {
            Vec3 look = mc.player.getLookAngle();
            Vec3 flat = new Vec3(look.x, 0, look.z);
            flat = flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : flat.normalize();
            Vec3 left = new Vec3(flat.z, 0, -flat.x);
            Vec3 way = look.scale(in.forwardImpulse).add(left.scale(in.leftImpulse))
                    .add(0, (in.jumping ? 1 : 0) - (in.shiftKeyDown ? 1 : 0), 0);
            if (way.lengthSqr() > 1e-6) {
                double speed = mc.options.keySprint.isDown() ? FAST : SPEED;
                Vec3 next = HAND[current].add(way.normalize().scale(speed));
                // (never farther from its owner than a box may be taken)
                if (next.distanceTo(mc.player.position()) <= Uproot.BOX_REACH) HAND[current] = next;
            }
        }
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        in.jumping = false;
        in.shiftKeyDown = false;
        in.up = in.down = in.left = in.right = false;
    }

    /** Clicks set and take back corners (nothing is struck or used meanwhile). */
    @SubscribeEvent
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack()) set(mc);
        else if (event.isUseItem()) undo();
    }

    /** The pause key gives the marking up (and does not pause). */
    @SubscribeEvent
    public static void pause(ScreenEvent.Opening event) {
        if (!active || !(event.getNewScreen() instanceof PauseScreen)) return;
        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.translatable("rangi.uproot.pick.cancel").withStyle(ChatFormatting.GRAY), true);
        stop(mc);
    }

    /** One's own hand and what it holds are not drawn before the eyes, looking from the small hand. */
    @SubscribeEvent
    public static void hand(RenderHandEvent event) {
        if (active) event.setCanceled(true);
    }

    /** Looking from behind the hand, turned as one turns (every frame, not only every tick). */
    @SubscribeEvent
    public static void angles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.player == null) return;
        float partial = (float) event.getPartialTick();
        event.setYaw(mc.player.getViewYRot(partial));
        event.setPitch(mc.player.getViewXRot(partial));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || eye == null || eye.level() != mc.level || !ClientUproot.mountainChosen()) {
            stop(mc);
            return;
        }
        // where one sees from
        Vec3 cam = camera(mc.player.getLookAngle());
        eye.setOldPosAndRot();
        eye.setPos(cam.x, cam.y, cam.z);
        eye.setYRot(mc.player.getYRot());
        eye.setXRot(mc.player.getXRot());
        // the two small hands, drawn as the arms are (only here, on this client)
        Vec3 anchor = mc.player.position();
        int s = Legion.STRIDE;
        float[] arms = new float[2 * s];
        for (int k = 0; k < 2; k++) {
            Vec3 tip = HAND[k];
            Vec3 root = tip.add(0, 3.0, 0).subtract(mc.player.getLookAngle().multiply(1, 0, 1).scale(1.5));
            int o = k * s;
            arms[o] = (float) (root.x - anchor.x);
            arms[o + 1] = (float) (root.y - anchor.y);
            arms[o + 2] = (float) (root.z - anchor.z);
            arms[o + 3] = (float) (tip.x - anchor.x);
            arms[o + 4] = (float) (tip.y - anchor.y);
            arms[o + 5] = (float) (tip.z - anchor.z);
            arms[o + 6] = (SET[k] != null ? Legion.Grip.FIST : k == current ? Legion.Grip.OPEN : Legion.Grip.REACH).ordinal();
            arms[o + 7] = SIZE;
        }
        ClientLegion.accept(new LegionPacket(key(mc), true, 0, 1.0F, anchor, arms, new int[]{-1, -1}));
        // how big the box is, now and then
        long now = mc.level.getGameTime();
        if (now - told >= 5) {
            told = now;
            BlockPos a = corner(0), b = corner(1);
            int w = Math.abs(a.getX() - b.getX()) + 1, h = Math.abs(a.getY() - b.getY()) + 1, d = Math.abs(a.getZ() - b.getZ()) + 1;
            mc.player.displayClientMessage(Component.translatable("rangi.uproot.pick.size", current + 1, w, h, d)
                    .withStyle(w > Uproot.BOX_SPAN || d > Uproot.BOX_SPAN ? ChatFormatting.RED : ChatFormatting.GOLD), true);
        }
    }

    // ------------------------------------------------------------------ what is drawn

    /** The box between the corners, and each corner's block: seen through the world faintly, and bright where in sight. */
    static void outline(PoseStack pose, Vec3 cam, Minecraft mc) {
        BlockPos a = corner(0), b = corner(1);
        float[] box = box(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
        boolean ready = SET[0] != null && SET[1] != null;
        float r = ready ? 1.0F : 0.95F, g = ready ? 0.8F : 0.62F, bl = ready ? 0.2F : 0.2F;
        ClientUproot.drawEdges(pose, cam, mc, box, r, g, bl, RevelationRenderTypes.EDGES, 0.6F);
        ClientUproot.drawEdges(pose, cam, mc, box, r, g, bl);
        float[] corners = new float[0];
        for (int k = 0; k < 2; k++) {
            BlockPos c = corner(k);
            float[] one = box(c.getX(), c.getY(), c.getZ(), c.getX() + 1, c.getY() + 1, c.getZ() + 1);
            float[] all = new float[corners.length + one.length];
            System.arraycopy(corners, 0, all, 0, corners.length);
            System.arraycopy(one, 0, all, corners.length, one.length);
            corners = all;
        }
        ClientUproot.drawEdges(pose, cam, mc, corners, 0.4F, 0.9F, 1.0F, RevelationRenderTypes.EDGES, 0.9F);
    }

    /** The twelve edges of a box, as lines. */
    static float[] box(double x0, double y0, double z0, double x1, double y1, double z1) {
        double[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] e = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        float[] out = new float[12 * 6];
        int k = 0;
        for (int[] pair : e)
            for (int end : pair)
                for (int i = 0; i < 3; i++) out[k++] = (float) c[end][i];
        return out;
    }
}
