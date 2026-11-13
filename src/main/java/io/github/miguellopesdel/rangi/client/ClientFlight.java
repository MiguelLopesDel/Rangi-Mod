package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.launch.TimeFlight;
import io.github.miguellopesdel.rangi.network.FlightStatePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.TransitPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Set;

/**
 * The local player's time-flight: it goes exactly where the crosshair points, the speed building
 * while keys are held and kept between presses; let go and it slides quickly to a stop, like creative
 * flight (and with sprint past {@link #HYPER}, a transit that moves a virtual position instead of
 * the body, so the route never loads a chunk).
 * Nothing slows it down: no friction from blocks, liquids or air.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientFlight {
    /** Cruise thrust stops adding speed here (blocks/tick; 1.6 = 32 blocks/s). */
    public static final double CRUISE = 1.6;
    /** Sprint thrust reaches this, and holding it on past it starts the transit (160 blocks/s). */
    public static final double HYPER = 8.0;
    /** Transit ceiling: 2,000 blocks/tick = 40,000 blocks/s. */
    public static final double MAX = 2000.0;
    private static final double THRUST = 0.05;
    private static final double BOOST_THRUST = 0.12;
    /** Keys let go: speed kept per tick (a quick slide to a stop, like creative flight). */
    private static final double STOP = 0.72;
    /** Past cruise without sprint: per-tick easing back down to cruise. */
    private static final double EASE_TO_CRUISE = 0.985;
    /** Transit with forward let go: per-tick slowdown until it arrives (40,000 b/s -> 160 in ~1.5 s). */
    private static final double TRANSIT_SLOW = 0.82;
    /** Per-tick growth of the transit speed while sprinting: 160 -> 40,000 blocks/s in ~6 s. */
    private static final double HYPER_GROWTH = 1.05;

    private static final Set<Integer> flagged = new HashSet<>();
    private static Object world;
    private static Vec3 velocity = Vec3.ZERO;
    private static boolean thrusting;
    private static boolean transit;
    private static Vec3 virtual = Vec3.ZERO;
    private static float warp, previousWarp;
    /** Ticks of a short warp flash (Approach), independent of flying. */
    private static int pulse;

    public static void pulse(int ticks) {
        pulse = Math.max(pulse, ticks);
    }

    private ClientFlight() {
    }

    public static void install() {
        TimeFlight.clientPhasing = ClientFlight::phasing;
    }

    public static void accept(FlightStatePacket packet) {
        sync();
        if (packet.on()) {
            flagged.add(packet.entityId());
        } else {
            flagged.remove(packet.entityId());
            LocalPlayer self = Minecraft.getInstance().player;
            if (self != null && self.getId() == packet.entityId()) {
                stop(self);
            }
        }
    }

    /** Entity ids are per world: forget everything when the world changes. */
    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            flagged.clear();
            velocity = Vec3.ZERO;
            transit = false;
        }
    }

    public static boolean flagged(Player player) {
        sync();
        return flagged.contains(player.getId());
    }

    /** No collision while airborne in time-flight (the local player also needs to be flying). */
    public static boolean phasing(Player player) {
        if (!flagged(player) || player.isSpectator()) {
            return false;
        }
        return !(player instanceof LocalPlayer local) || local.getAbilities().flying;
    }

    public static boolean controls(LocalPlayer player) {
        return phasing(player) && !player.isPassenger();
    }

    public static boolean inTransit() {
        return transit;
    }

    public static double speed() {
        return velocity.length();
    }

    public static Vec3 velocity() {
        return velocity;
    }

    public static boolean thrusting() {
        return thrusting;
    }

    // ------------------------------------------------------------------ movement

    /** Replaces Player.travel for the local player while it flies. */
    public static void travel(LocalPlayer player) {
        var mc = Minecraft.getInstance();
        int f = 0, s = 0, v = 0;
        boolean boost = false;
        if (mc.screen == null) {
            f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            s = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            v = (mc.options.keyJump.isDown() ? 1 : 0) - (mc.options.keyShift.isDown() ? 1 : 0);
            boost = mc.options.keySprint.isDown();
        }
        Vec3 look = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        double yaw = Math.toRadians(player.getYRot());
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        // Exactly where you aim (forward is the crosshair, back is straight away from it), and the
        // speed builds up while a key is held; let go and the flight stops dead.
        Vec3 wish = look.scale(f).add(right.scale(s)).add(0, v, 0);
        double speed = velocity.length();

        if (transit) {
            if (f > 0) {
                speed = boost ? Math.min(MAX, speed * HYPER_GROWTH) : speed;
                thrusting = true;
            } else {
                speed *= TRANSIT_SLOW; // let go: it slows down quickly and arrives
                thrusting = false;
            }
            velocity = look.scale(speed); // always where you aim
            virtual = virtual.add(velocity);
            player.setDeltaMovement(Vec3.ZERO);
            ClientDomeStill.mine(player);
            player.fallDistance = 0.0F;
            if (speed < HYPER) {
                leaveTransit();
            }
            return;
        }

        thrusting = wish.lengthSqr() > 1e-6;
        if (thrusting) {
            // Where you aim, at the speed you already have: let go a moment and press again, and
            // you are still fast. Past cruise without sprint the speed eases back down to it.
            double limit = boost && f > 0 ? HYPER : CRUISE;
            speed = speed < limit ? Math.min(limit, speed + (boost ? BOOST_THRUST : THRUST)) : Math.max(limit, speed * EASE_TO_CRUISE);
            velocity = wish.normalize().scale(speed);
        } else {
            // like creative flight: a short, quick slide to a stop
            velocity = velocity.scale(STOP);
            if (velocity.lengthSqr() < 1.0E-5) {
                velocity = Vec3.ZERO;
            }
        }
        if (boost && f > 0 && velocity.length() >= HYPER - 1e-6) {
            enterTransit(player);
        }
        player.setDeltaMovement(velocity);
        ClientDomeStill.mine(player);
        player.move(MoverType.SELF, velocity);
        player.fallDistance = 0.0F;
    }


    private static void enterTransit(LocalPlayer player) {
        transit = true;
        virtual = player.position();
        RangiNetwork.CHANNEL.sendToServer(TransitPacket.start());
    }

    private static void leaveTransit() {
        transit = false;
        // Arrive at a speed the terrain can keep up with.
        if (velocity.length() > HYPER * 0.9) {
            velocity = velocity.normalize().scale(HYPER * 0.9);
        }
        if (velocity.lengthSqr() < 1.0E-8) {
            velocity = Vec3.ZERO;
        }
        RangiNetwork.CHANNEL.sendToServer(TransitPacket.end(virtual));
    }

    private static void stop(LocalPlayer player) {
        if (transit) {
            leaveTransit();
        }
        velocity = Vec3.ZERO;
        thrusting = false;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        sync();
        if (!controls(player) && (transit || velocity.lengthSqr() > 0)) {
            stop(player); // landed, double-tapped jump, or flight switched off
        }
        previousWarp = warp;
        if (pulse > 0) {
            pulse--;
        }
        float target = pulse > 0 ? 0.8F : transit ? (float) Mth.clamp(0.35 + Math.log(speed() / HYPER) / Math.log(MAX / HYPER) * 0.65, 0.35, 1.0)
                : (float) Mth.clamp((speed() - 3.0) / (HYPER - 3.0), 0.0, 1.0) * 0.25F;
        warp += (target - warp) * 0.2F;
        FlightPose.tickAll(player.clientLevel);
    }

    // ------------------------------------------------------------------ view

    @SubscribeEvent
    public static void onFov(ComputeFovModifierEvent event) {
        if (event.getPlayer() == Minecraft.getInstance().player && controls((LocalPlayer) event.getPlayer())) {
            double s = transit ? HYPER + Math.log(speed() / HYPER + 1) * 4 : speed();
            event.setNewFovModifier((float) (event.getFovModifier() * (1.0 + Mth.clamp(s / HYPER, 0, 3) * 0.12)));
        }
    }

    /** Star tunnel while the speed outruns the terrain, and the transit read-out. */
    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        float w = Mth.lerp(event.getPartialTick(), previousWarp, warp);
        if (w < 0.01F || mc.player == null) {
            return;
        }
        var g = event.getGuiGraphics();
        int width = g.guiWidth(), height = g.guiHeight();
        float time = (mc.player.tickCount + event.getPartialTick());
        // The world behind is the stale start point during transit: darken it into deep space.
        int veil = (int) (Mth.clamp((w - 0.3F) / 0.5F, 0, 1) * 225) << 24 | 0x05010C;
        if ((veil >>> 24) > 0) {
            g.fill(0, 0, width, height, veil);
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        var matrix = g.pose().last().pose();
        float cx = width / 2.0F, cy = height / 2.0F;
        float reach = (float) Math.hypot(cx, cy);
        int count = 60 + (int) (w * 180);
        float rate = 0.02F + w * 0.08F;
        for (int i = 0; i < count; i++) {
            // Stable per-streak randomness; each streak flies outward and loops.
            float a = (float) (((i * 2654435761L) & 0xFFFFL) / 65536.0 * Math.PI * 2);
            float phase = (((i * 40503L + 977) & 0xFFFFL) / 65536.0F + time * rate) % 1.0F;
            float r0 = phase * phase * reach * 1.2F;
            float r1 = r0 + (8 + w * 90) * phase;
            float dx = Mth.cos(a), dy = Mth.sin(a);
            float thick = 0.4F + phase * 1.6F * (0.5F + w);
            float px = -dy * thick, py = dx * thick;
            int alpha = (int) (Mth.clamp(phase * 1.6F, 0, 1) * w * 255);
            boolean violet = (i & 3) == 0;
            int r = violet ? 200 : 210, gr = violet ? 130 : 255, b = violet ? 255 : 240;
            buf.vertex(matrix, cx + dx * r0 - px, cy + dy * r0 - py, 0).color(r, gr, b, 0).endVertex();
            buf.vertex(matrix, cx + dx * r0 + px, cy + dy * r0 + py, 0).color(r, gr, b, 0).endVertex();
            buf.vertex(matrix, cx + dx * r1 + px, cy + dy * r1 + py, 0).color(r, gr, b, alpha).endVertex();
            buf.vertex(matrix, cx + dx * r1 - px, cy + dy * r1 - py, 0).color(r, gr, b, alpha).endVertex();
        }
        Tesselator.getInstance().end();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        if (transit) {
            String speedText = String.format("%,.0f", speed() * 20);
            g.drawCenteredString(mc.font, Component.translatable("rangi.hud.transit", speedText), (int) cx, height - 72, 0xD8B8FF);
            g.drawCenteredString(mc.font, Component.translatable("rangi.hud.transit_pos",
                    String.format("%,.0f", virtual.x), String.format("%,.0f", virtual.y), String.format("%,.0f", virtual.z)),
                    (int) cx, height - 60, 0xA0FFE0);
        }
    }
}
