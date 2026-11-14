package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gestures: a giant hand over its owner's shoulder, a few seconds, for others to see: waving, pointing at
 * what they look at, or a fist raised.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Gestures {
    public enum Kind { WAVE, POINT, FIST }

    private static final int LAST = 60, GROW = 8;

    private record Gesture(Kind kind, long born) { }

    private static final Map<UUID, Gesture> GESTURES = new HashMap<>();

    private Gestures() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.GESTURES);
    }

    public static void play(ServerPlayer player, int kind) {
        if (kind < 0 || kind >= Kind.values().length) return;
        GESTURES.put(player.getUUID(), new Gesture(Kind.values()[kind], player.level().getGameTime()));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.5F, 1.8F);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Gesture g = GESTURES.get(player.getUUID());
        if (g == null) return;
        long k = player.level().getGameTime() - g.born();
        if (k > LAST || !player.isAlive()) {
            GESTURES.remove(player.getUUID());
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
            return;
        }
        Vec3 anchor = player.position();
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot), right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 shoulder = anchor.add(0, 4.5, 0).subtract(fwd.scale(2.5)).add(right.scale(2.2));
        Vec3 root, tip;
        Legion.Grip grip;
        switch (g.kind()) {
            case WAVE -> { // the arm up beside them, the hand high and upright, waving from the wrist
                root = shoulder;
                tip = anchor.add(0, 7.5, 0).add(fwd.scale(1.5)).add(right.scale(3.0 + Math.sin(k * 0.25) * 0.6));
                grip = Legion.Grip.WAVE;
            }
            case POINT -> { // out ahead, the finger at what they look at
                root = shoulder;
                tip = player.getEyePosition().add(0, 0.8, 0).add(player.getLookAngle().scale(7)).add(right.scale(1.5));
                grip = Legion.Grip.AIM;
            }
            default -> { // straight up from beside them, the fist at the top, pumped
                root = anchor.add(0, 1.2, 0).add(right.scale(2.6)).subtract(fwd.scale(0.6));
                tip = anchor.add(0, 8.5 + Math.abs(Math.sin(k * 0.3)) * 0.8, 0).add(right.scale(2.6)).subtract(fwd.scale(0.3));
                grip = Legion.Grip.FIST;
            }
        }
        float grow = (float) Math.min(Mth.clamp(k / (double) GROW, 0, 1), Mth.clamp((LAST - k) / (double) GROW, 0, 1));
        float[] arm = new float[Legion.STRIDE];
        arm[0] = (float) (root.x - anchor.x);
        arm[1] = (float) (root.y - anchor.y);
        arm[2] = (float) (root.z - anchor.z);
        arm[3] = (float) (tip.x - anchor.x);
        arm[4] = (float) (tip.y - anchor.y);
        arm[5] = (float) (tip.z - anchor.z);
        arm[6] = grip.ordinal();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arm, new int[]{-1}));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        GESTURES.remove(event.getEntity().getUUID());
    }
}
