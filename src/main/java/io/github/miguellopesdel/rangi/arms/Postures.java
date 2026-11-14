package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.PosturePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The postures that are only kept on or off (beside the legion, parrying and lifting, which are their own
 * things): kept with the player, and told to their client for the postures' wheel. What some of them do
 * goes on here: the magnet drawing in what lies about, the platform (a hand under one's feet in the air).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Postures {
    /** A held creature swung into the way of a blow; what lies about drawn in; a hand to stand on in the air. */
    public static final int SHIELD = 1, MAGNET = 2, PLATFORM = 3;
    /** Bits of the postures' state as the client is told it (parrying first). */
    public static final int PARRY_BIT = 1, SHIELD_BIT = 2, MAGNET_BIT = 4, PLATFORM_BIT = 8;
    private static final String[] KEYS = {null, "rangiShield", "rangiMagnet", "rangiPlatform"};
    private static final String[] NAMES = {null, "rangi.posture.shield", "rangi.posture.magnet", "rangi.posture.platform"};
    /** Flight the platform allowed (so as not to be taken for flying), to be taken back when it goes. */
    private static final String PLATFORM_FLIGHT = "rangiPlatformFlight";
    /** How far the magnet draws from; how fast. */
    private static final double PULL_RANGE = 14, PULL_SPEED = 0.6;
    private static final Set<UUID> STANDING = new HashSet<>();

    private Postures() {
    }

    public static boolean on(ServerPlayer player, int posture) {
        return player.getPersistentData().getBoolean(KEYS[posture]);
    }

    public static void toggle(ServerPlayer player, int posture) {
        boolean on = !on(player, posture);
        player.getPersistentData().putBoolean(KEYS[posture], on);
        if (!on && posture == PLATFORM) letDown(player);
        tell(player);
        player.displayClientMessage(Component.translatable(on ? "rangi.posture.on" : "rangi.posture.off", Component.translatable(NAMES[posture]))
                .withStyle(ChatFormatting.DARK_PURPLE), true);
        player.serverLevel().playSound(null, player.blockPosition(), on ? SoundEvents.ARMOR_EQUIP_NETHERITE : SoundEvents.ARMOR_EQUIP_LEATHER,
                SoundSource.PLAYERS, 1.0F, 0.9F);
    }

    /** Its owner's client told which postures are on. */
    public static void tell(ServerPlayer player) {
        int flags = (Parry.on(player) ? PARRY_BIT : 0) | (on(player, SHIELD) ? SHIELD_BIT : 0)
                | (on(player, MAGNET) ? MAGNET_BIT : 0) | (on(player, PLATFORM) ? PLATFORM_BIT : 0);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PosturePacket(flags));
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.PLATFORM);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        boolean arms = player.isAlive() && !player.isSpectator() && RangiPowers.can(player, RangiAbility.ARMS);
        if (arms && on(player, MAGNET) && player.tickCount % 2 == 0) draw(player);
        platform(player, arms && on(player, PLATFORM));
    }

    /** What lies about (items, experience) drawn in to its owner; nothing just dropped (let lie a moment first). */
    private static void draw(ServerPlayer player) {
        Vec3 to = player.position().add(0, player.getBbHeight() * 0.4, 0);
        AABB box = player.getBoundingBox().inflate(PULL_RANGE);
        for (Entity e : player.level().getEntities(player, box, e -> e instanceof ItemEntity i && !i.hasPickUpDelay() || e instanceof ExperienceOrb)) {
            Vec3 way = to.subtract(e.position());
            double d = way.length();
            if (d > PULL_RANGE || d < 0.8) continue;
            e.setDeltaMovement(way.scale(Math.min(PULL_SPEED, d * 0.3) / d));
            e.hurtMarked = true;
        }
    }

    /**
     * The platform: allowed to stand on air (the client holds itself up on the hand; here it must not be taken
     * for flying, so flight is allowed but never started), and a hand drawn under its feet while it does.
     */
    private static void platform(ServerPlayer player, boolean on) {
        if (!on) {
            if (player.getPersistentData().getBoolean(PLATFORM_FLIGHT)) letDown(player);
            hide(player);
            return;
        }
        var a = player.getAbilities();
        if (!a.mayfly && !player.isCreative()) {
            a.mayfly = true;
            player.getPersistentData().putBoolean(PLATFORM_FLIGHT, true);
            player.onUpdateAbilities();
        }
        if (player.getPersistentData().getBoolean(PLATFORM_FLIGHT) && a.flying) {
            a.flying = false;
            player.onUpdateAbilities();
        }
        player.fallDistance = 0;
        BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
        boolean air = player.level().getBlockState(below).getCollisionShape(player.level(), below).isEmpty()
                && !player.isInWater() && !player.isPassenger();
        if (air) show(player);
        else hide(player);
    }

    /** The flight the platform allowed taken back (unless something else allows it now). */
    private static void letDown(ServerPlayer player) {
        if (!player.getPersistentData().getBoolean(PLATFORM_FLIGHT)) return;
        player.getPersistentData().remove(PLATFORM_FLIGHT);
        if (!player.isCreative() && !player.isSpectator() && !RangiPowers.timeFlight(player)) {
            player.getAbilities().mayfly = false;
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
    }

    /** A hand under its owner's feet, palm up, as big as one standing on it needs. */
    private static void show(ServerPlayer player) {
        STANDING.add(player.getUUID());
        Vec3 anchor = player.position();
        float[] arm = new float[Legion.STRIDE];
        // (out of the air a little behind and below, the palm right under the feet)
        Vec3 back = Vec3.directionFromRotation(0, player.yBodyRot).scale(-1.6);
        arm[0] = (float) back.x;
        arm[1] = -2.6F;
        arm[2] = (float) back.z;
        arm[3] = 0;
        arm[4] = -0.35F;
        arm[5] = 0;
        arm[6] = Legion.Grip.OPEN.ordinal();
        arm[7] = 1.4F;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, 1.0F, anchor, arm, new int[]{-1}));
    }

    private static void hide(ServerPlayer player) {
        if (STANDING.remove(player.getUUID()))
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    /**
     * Death does not undo what its owner set up: the postures turned on (parrying with them) and the arms kept
     * hidden are kept by the one who comes back (kept outside what the game itself carries over a death).
     */
    @SubscribeEvent
    public static void clone(PlayerEvent.Clone event) {
        var from = event.getOriginal().getPersistentData();
        var to = event.getEntity().getPersistentData();
        for (String key : new String[]{"rangiParry", KEYS[SHIELD], KEYS[MAGNET], KEYS[PLATFORM], "rangiArmsHidden"})
            if (from.contains(key)) to.putBoolean(key, from.getBoolean(key));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        STANDING.remove(event.getEntity().getUUID());
    }
}
