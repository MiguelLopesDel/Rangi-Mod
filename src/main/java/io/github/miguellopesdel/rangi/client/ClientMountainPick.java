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
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Marking a whole stretch of the world to tear out, as one of the arms' own hands: two small hands leave one's
 * shoulder and fly out to where one looks, and one sees as the hand flown sees, from just behind its open palm,
 * its arm coming from behind one as one's own does. It flies as a thing with weight (gathering speed, slowing,
 * leaning into its turns); a click closes it hard where it is (one corner of the box), and one glides over to
 * the other; the right button opens the last one again. V tears out the box between them; leaving (the pause
 * key) gives it up. Meanwhile one's own body stands still.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientMountainPick {
    /** How quickly a hand gathers speed, running more so; how much it keeps of its speed each tick. */
    private static final double PUSH = 0.11, RUN = 0.32, KEEP = 0.86;
    /** Ticks the hands take out from the shoulder; ticks the view takes gliding from one hand to the other. */
    private static final int OUT = 18, GLIDE = 12, CLENCH = 6;
    /** How big the small hands are drawn (as long as a hand that size is). */
    private static final float SIZE = 0.9F;

    private enum Phase { OUT, FLY, GLIDE }

    private static boolean active;
    private static Phase phase;
    private static final Vec3[] HAND = new Vec3[2], VEL = new Vec3[2], TARGET = new Vec3[2];
    private static final BlockPos[] SET = new BlockPos[2];
    private static final int[] CLENCHED = new int[2];
    private static Vec3 from, glideFrom;
    private static int current, timer;
    private static Marker eye;
    private static float roll, rollO, fov = 1, fovO = 1;
    private static boolean fast;

    private ClientMountainPick() {
    }

    public static boolean active() {
        return active;
    }

    private static int key(Minecraft mc) {
        return io.github.miguellopesdel.rangi.arms.HandKeys.of(mc.player.getId(), io.github.miguellopesdel.rangi.arms.HandKeys.MOUNTAIN_PICK);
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
        Vec3 side = side(look);
        TARGET[0] = at.add(side.scale(-5)).add(0, 3, 0);
        TARGET[1] = at.add(side.scale(5)).add(0, 3, 0);
        // out of one's own shoulder
        from = p.getEyePosition().add(side.scale(0.5)).add(0, -0.3, 0);
        for (int k = 0; k < 2; k++) {
            HAND[k] = from;
            VEL[k] = Vec3.ZERO;
            SET[k] = null;
            CLENCHED[k] = 0;
        }
        current = 0;
        phase = Phase.OUT;
        timer = 0;
        roll = rollO = 0;
        fov = fovO = 1;
        eye = new Marker(EntityType.MARKER, mc.level);
        Vec3 cam = camera(0, look);
        eye.setPos(cam.x, cam.y, cam.z);
        eye.setOldPosAndRot();
        mc.setCameraEntity(eye);
        active = true;
        mc.level.playLocalSound(from.x, from.y, from.z, SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.5F, 1.7F, false);
    }

    private static Vec3 side(Vec3 look) {
        Vec3 s = look.cross(new Vec3(0, 1, 0));
        return s.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : s.normalize();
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

    /** A click: the hand flown closes hard where it is; the view glides to the other. */
    private static void set(Minecraft mc) {
        if (phase != Phase.FLY) return;
        SET[current] = BlockPos.containing(HAND[current]);
        VEL[current] = Vec3.ZERO;
        CLENCHED[current] = CLENCH;
        Vec3 h = HAND[current];
        mc.level.playLocalSound(h.x, h.y, h.z, SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 0.6F, 1.4F, false);
        mc.level.playLocalSound(h.x, h.y, h.z, SoundEvents.STONE_HIT, SoundSource.PLAYERS, 1.0F, 0.6F, false);
        for (int i = 0; i < 14; i++)
            mc.level.addParticle(ParticleTypes.REVERSE_PORTAL, h.x, h.y, h.z, (Math.random() - 0.5) * 0.4, (Math.random() - 0.5) * 0.4, (Math.random() - 0.5) * 0.4);
        ClientShake.tremble(0.18F);
        if (SET[1 - current] == null) glideTo(1 - current);
    }

    /** The right button: the last corner set opened again, flown from there. */
    private static void undo(Minecraft mc) {
        if (phase != Phase.FLY) return;
        int k = SET[current] != null ? current : SET[1 - current] != null ? 1 - current : -1;
        if (k < 0) return;
        SET[k] = null;
        Vec3 h = HAND[k];
        mc.level.playLocalSound(h.x, h.y, h.z, SoundEvents.WOOL_BREAK, SoundSource.PLAYERS, 0.8F, 0.6F, false);
        if (k != current) glideTo(k);
    }

    private static void glideTo(int k) {
        glideFrom = eye == null ? HAND[current] : eye.position();
        current = k;
        phase = Phase.GLIDE;
        timer = 0;
    }

    /** Where one sees from, as hand k: just behind its palm, a little over it, the way one looks. */
    private static Vec3 camera(int k, Vec3 look) {
        return HAND[k].subtract(look.scale(1.3)).add(0, 0.35, 0);
    }

    /** The corners of the box as it stands: those set, and where the other hand is if it is not. */
    private static BlockPos corner(int k) {
        return SET[k] != null ? SET[k] : BlockPos.containing(HAND[k]);
    }

    private static double smooth(double t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    // ------------------------------------------------------------------ the keys and the mouse

    /** The keys fly the hand, not one's own body. */
    @SubscribeEvent
    public static void move(MovementInputUpdateEvent event) {
        if (!active) return;
        var in = event.getInput();
        Minecraft mc = Minecraft.getInstance();
        if (phase == Phase.FLY && SET[current] == null && mc.player != null) {
            Vec3 look = mc.player.getLookAngle();
            Vec3 flat = new Vec3(look.x, 0, look.z);
            flat = flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : flat.normalize();
            Vec3 left = new Vec3(flat.z, 0, -flat.x);
            Vec3 way = look.scale(in.forwardImpulse).add(left.scale(in.leftImpulse))
                    .add(0, (in.jumping ? 1 : 0) - (in.shiftKeyDown ? 1 : 0), 0);
            fast = mc.options.keySprint.isDown();
            Vec3 v = VEL[current].scale(KEEP);
            if (way.lengthSqr() > 1e-6) v = v.add(way.normalize().scale(fast ? RUN : PUSH));
            Vec3 next = HAND[current].add(v);
            // (never farther from its owner than a box may be taken)
            if (next.distanceTo(mc.player.position()) > Uproot.BOX_REACH) v = Vec3.ZERO;
            else HAND[current] = next;
            // (a whoosh as it gets going fast)
            if (VEL[current].length() < 0.7 && v.length() >= 0.7)
                mc.level.playLocalSound(HAND[current].x, HAND[current].y, HAND[current].z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.5F, 0.5F, false);
            VEL[current] = v;
        }
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        in.jumping = false;
        in.shiftKeyDown = false;
        in.up = in.down = in.left = in.right = false;
    }

    /** Clicks close a hand and open it again (nothing is struck or used meanwhile). */
    @SubscribeEvent
    public static void click(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack()) set(mc);
        else if (event.isUseItem()) undo(mc);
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

    /** One's own hand and what it holds are not drawn before the eyes: one is the small hand. */
    @SubscribeEvent
    public static void hand(RenderHandEvent event) {
        if (active) event.setCanceled(true);
    }

    /** Looking as one turns (every frame), leaning into the turns the hand makes. */
    @SubscribeEvent
    public static void angles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.player == null) return;
        float partial = (float) event.getPartialTick();
        event.setYaw(mc.player.getViewYRot(partial));
        event.setPitch(mc.player.getViewXRot(partial));
        event.setRoll(Mth.lerp(partial, rollO, roll));
    }

    /** The view widening with speed. */
    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov event) {
        if (active) event.setFOV(event.getFOV() * Mth.lerp(event.getPartialTick(), fovO, fov));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.player.isAlive() || eye == null || eye.level() != mc.level || !ClientUproot.mountainChosen()) {
            stop(mc);
            return;
        }
        Vec3 look = mc.player.getLookAngle();
        timer++;
        for (int k = 0; k < 2; k++) if (CLENCHED[k] > 0) CLENCHED[k]--;
        if (phase == Phase.OUT) { // both out from the shoulder, the view with the first
            double t = smooth(timer / (double) OUT);
            for (int k = 0; k < 2; k++) {
                Vec3 arc = from.lerp(TARGET[k], t).add(0, Math.sin(t * Math.PI) * 3, 0);
                HAND[k] = arc;
            }
            if (timer >= OUT) phase = Phase.FLY;
        }
        Vec3 cam = camera(current, look);
        if (phase == Phase.GLIDE) {
            double t = smooth(timer / (double) GLIDE);
            cam = glideFrom.lerp(cam, t).add(0, Math.sin(t * Math.PI) * 1.5, 0);
            if (timer >= GLIDE) phase = Phase.FLY;
        }
        eye.setOldPosAndRot();
        eye.setPos(cam.x, cam.y, cam.z);
        eye.setYRot(mc.player.getYRot());
        eye.setXRot(mc.player.getXRot());
        // leaning into its turns, the view wider the faster it goes
        Vec3 v = VEL[current];
        Vec3 right = side(look);
        rollO = roll;
        fovO = fov;
        roll += ((float) (-v.dot(right) * 18) - roll) * 0.25F;
        fov += ((float) (1 + Math.min(0.25, v.length() * 0.22)) - fov) * 0.2F;
        sync(mc, look);
    }

    /** The two small hands, drawn as the arms are (only here, on this client): each one's arm from behind it. */
    private static void sync(Minecraft mc, Vec3 look) {
        Vec3 anchor = mc.player.position();
        int s = Legion.STRIDE;
        float[] arms = new float[2 * s];
        Vec3 right = side(look);
        for (int k = 0; k < 2; k++) {
            Vec3 tip = HAND[k];
            // a set hand gives a little as it closes, then holds
            if (CLENCHED[k] > 0) tip = tip.add(0, -0.25 * Math.sin(Math.PI * CLENCHED[k] / CLENCH), 0);
            Vec3 root = tip.subtract(look.multiply(1, 0, 1).scale(7)).add(0, 2.8, 0).add(right.scale(k == 0 ? -0.8 : 0.8));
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
    }

    // ------------------------------------------------------------------ what is drawn

    /** A faint shadow at the edges of the view, and a quiet line of what can be done, with how big the box is. */
    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        var g = event.getGuiGraphics();
        int w = event.getWindow().getGuiScaledWidth(), h = event.getWindow().getGuiScaledHeight();
        int edge = Math.max(12, h / 10);
        g.fillGradient(0, 0, w, edge, 0x50301040, 0x00301040);
        g.fillGradient(0, h - edge, w, h, 0x00301040, 0x50301040);
        BlockPos a = corner(0), b = corner(1);
        int bw = Math.abs(a.getX() - b.getX()) + 1, bh = Math.abs(a.getY() - b.getY()) + 1, bd = Math.abs(a.getZ() - b.getZ()) + 1;
        boolean big = bw > Uproot.BOX_SPAN || bd > Uproot.BOX_SPAN;
        Component size = Component.translatable("rangi.uproot.pick.size", current + 1, bw, bh, bd);
        Component hint = Component.translatable(SET[0] != null && SET[1] != null ? "rangi.uproot.pick.ready" : "rangi.uproot.pick.hint");
        g.drawCenteredString(mc.font, size, w / 2, h - 34, big ? 0xFF6060 : 0xE8C878);
        g.drawCenteredString(mc.font, hint, w / 2, h - 22, 0xA898B8);
    }

    /** The box between the corners, and each corner's block: seen through the world faintly, and bright where in sight. */
    static void outline(PoseStack pose, Vec3 cam, Minecraft mc) {
        BlockPos a = corner(0), b = corner(1);
        float[] box = box(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
        boolean ready = SET[0] != null && SET[1] != null;
        float r = 1.0F, g = ready ? 0.8F : 0.62F, bl = 0.2F;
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
