package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.PetrifyMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.PetrifyBeamPacket;
import io.github.miguellopesdel.rangi.network.PetrifyFirePacket;
import io.github.miguellopesdel.rangi.network.PetrifySyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.petrify.Petrification;
import io.github.miguellopesdel.rangi.petrify.Petrify;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/** Client side of the petrifying ray: synced stone, the ray itself, and a statue's helplessness. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientPetrify {
    private static final Map<Integer, Petrification> STONE = new HashMap<>();
    private static final Map<Integer, PetrifyMode> BEAMS = new HashMap<>();
    private static Object world;
    private static boolean firing;
    private static float lockYaw, lockPitch;
    private static boolean locked;

    private ClientPetrify() {
    }

    public static void install() {
        Petrify.clientFull = ClientPetrify::isFull;
        Petrify.clientHelpless = ClientPetrify::isHelpless;
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            STONE.clear();
            BEAMS.clear();
            firing = false;
            locked = false;
        }
    }

    public static void sync(PetrifySyncPacket packet) {
        sync();
        if (packet.seeds().length == 0) {
            STONE.remove(packet.entityId());
        } else {
            STONE.put(packet.entityId(), Petrification.unpack(packet.seeds()));
        }
    }

    public static void beam(PetrifyBeamPacket packet) {
        sync();
        if (packet.on()) {
            BEAMS.put(packet.shooterId(), PetrifyMode.byId(packet.mode()));
        } else {
            BEAMS.remove(packet.shooterId());
        }
    }

    public static Petrification of(Entity e) {
        sync();
        return STONE.get(e.getId());
    }

    public static boolean isFull(LivingEntity e) {
        Petrification p = of(e);
        return p != null && p.full(e);
    }

    public static boolean isHelpless(LivingEntity e) {
        Petrification p = of(e);
        return p != null && p.helpless(e);
    }

    private static boolean armBlocked(LivingEntity e, boolean mainHand) {
        Petrification p = of(e);
        return p != null && (p.helpless(e) || p.arm(e, mainHand));
    }

    /**
     * The stone spheres of a body in the space its vertices are written in: the render pose
     * (which already holds the camera rotation) translated to the body. Null when it has none.
     */
    public static float[] spheres(Entity entity, double x, double y, double z, float partialTick, Matrix4f pose) {
        if (!(entity instanceof LivingEntity living)) {
            return null;
        }
        Petrification p = of(living);
        if (p == null || p.isEmpty()) {
            return null;
        }
        float yaw = Petrification.bodyYaw(living, partialTick);
        float[] out = new float[p.seeds.size() * 4];
        for (int i = 0; i < p.seeds.size(); i++) {
            var s = p.seeds.get(i);
            Vec3 o = Petrification.toWorldOffset(yaw, s.x, s.y, s.z);
            Vector3f v = pose.transformPosition((float) (x + o.x), (float) (y + o.y), (float) (z + o.z), new Vector3f());
            out[i * 4] = v.x;
            out[i * 4 + 1] = v.y;
            out[i * 4 + 2] = v.z;
            out[i * 4 + 3] = s.r;
        }
        return out;
    }

    // ------------------------------------------------------------------ input

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        sync();
        boolean want = mc.screen == null && ClientAbilityState.hasPower() && ClientAbilityState.selected() == RangiAbility.PETRIFY
                && RangiKeys.USE_ABILITY.isDown() && !armBlocked(player, true);
        if (want != firing) {
            firing = want;
            RangiNetwork.CHANNEL.sendToServer(new PetrifyFirePacket(want));
        }
        boolean full = isHelpless(player);
        if (full && !locked) {
            lockYaw = player.getYRot();
            lockPitch = player.getXRot();
        }
        locked = full;
        STONE.keySet().removeIf(id -> mc.level.getEntity(id) == null);
    }

    /** A statue cannot even turn its head. */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (locked && player != null) {
            player.setYRot(lockYaw);
            player.setXRot(lockPitch);
            player.yRotO = lockYaw;
            player.xRotO = lockPitch;
            player.setYHeadRot(lockYaw);
        }
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (event.getEntity() instanceof LocalPlayer player && isHelpless(player)) {
            var input = event.getInput();
            input.forwardImpulse = 0;
            input.leftImpulse = 0;
            input.up = input.down = input.left = input.right = false;
            input.jumping = false;
            input.shiftKeyDown = false;
        }
    }

    /** A stone arm does not swing, use or pick: stop it before even the animation plays. */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && armBlocked(player, event.getHand() == InteractionHand.MAIN_HAND)) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && isHelpless(player)
                && (event.getNewScreen() instanceof InventoryScreen || event.getNewScreen() instanceof CreativeModeInventoryScreen)) {
            event.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ the ray

    /** Where a shooter's ray ends, measured the same way as the server does. */
    private static Vec3 end(ClientLevel level, Player shooter, float partialTick) {
        Vec3 from = shooter.getEyePosition(partialTick);
        Vec3 to = from.add(shooter.getViewVector(partialTick).scale(Petrify.RANGE));
        HitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter));
        if (block.getType() != HitResult.Type.MISS) {
            to = block.getLocation();
        }
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, shooter, from, to, new AABB(from, to).inflate(1.0),
                e -> e.isAlive() && !e.isSpectator() && e != shooter);
        if (hit != null) {
            to = hit.getEntity().getBoundingBox().clip(from, to).orElse(hit.getLocation());
        }
        return to;
    }

    /** The hand the ray leaves from: right side, a little below the eyes, out in front. */
    private static Vec3 hand(Player shooter, float partialTick, boolean firstPerson) {
        Vec3 eye = shooter.getEyePosition(partialTick);
        Vec3 look = shooter.getViewVector(partialTick);
        float yaw = (float) Math.toRadians(Mth.lerp(partialTick, shooter.yRotO, shooter.getYRot()));
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        return firstPerson
                ? eye.add(look.scale(0.55)).add(right.scale(0.28)).add(0, -0.22, 0)
                : eye.add(look.scale(0.4)).add(right.scale(0.38)).add(0, -0.45, 0);
    }

    public static void render(PoseStack poseStack, Camera camera, float partialTick) {
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (BEAMS.isEmpty() || level == null) {
            return;
        }
        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(PetrifyRenderTypes.BEAM);
        Vec3 cam = camera.getPosition();
        Matrix4f m = poseStack.last().pose();
        for (Map.Entry<Integer, PetrifyMode> entry : BEAMS.entrySet()) {
            if (!(level.getEntity(entry.getKey()) instanceof Player shooter)) {
                continue;
            }
            boolean firstPerson = shooter == mc.player && mc.options.getCameraType().isFirstPerson();
            Vec3 a = hand(shooter, partialTick, firstPerson);
            Vec3 b = end(level, shooter, partialTick);
            boolean restore = entry.getValue() == PetrifyMode.RESTORE;
            // restoring is drawn paler and greener: life going back in
            int r = restore ? 150 : 255, g = restore ? 255 : 255, bl = restore ? 200 : 255;
            ribbon(vc, m, cam, a, b, 0.32F, r, g, bl, 255);
            ribbon(vc, m, cam, a, b, 0.9F, r, g, bl, 90); // soft outer glow
        }
        buffers.endBatch(PetrifyRenderTypes.BEAM);
    }

    /** A camera-facing strip from a to b: u = blocks from a, v = -1..1 across. */
    private static void ribbon(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, float width,
                               int r, int g, int bl, int alpha) {
        Vec3 axis = b.subtract(a);
        double length = axis.length();
        if (length < 1e-3) {
            return;
        }
        Vec3 dir = axis.scale(1 / length);
        Vec3 mid = a.add(b).scale(0.5).subtract(cam);
        Vec3 side = dir.cross(mid).normalize().scale(width / 2);
        if (!Double.isFinite(side.x)) {
            return;
        }
        Vec3 pa = a.subtract(cam), pb = b.subtract(cam);
        float len = (float) length;
        vertex(vc, m, pa.add(side), r, g, bl, alpha, 0, -1);
        vertex(vc, m, pa.subtract(side), r, g, bl, alpha, 0, 1);
        vertex(vc, m, pb.subtract(side), r, g, bl, alpha, len, 1);
        vertex(vc, m, pb.add(side), r, g, bl, alpha, len, -1);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Vec3 p, int r, int g, int b, int a, float u, float v) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).uv(u, v).endVertex();
    }
}
