package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.PathPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Impossible Path: walking on any surface (walls, ceilings, water, lava, the air itself). It is
 * not flight: the walker keeps walking, only the surface it walks on turns. The client drives the
 * movement (ClientPath); the server keeps the walker from being kicked as "flying", and tells
 * everyone which way the walker's feet point, so they see it standing on the wall.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class ImpossiblePath {
    /** Feet direction of each walker (DOWN = normal ground). */
    private static final Map<UUID, Direction> WALKERS = new ConcurrentHashMap<>();

    private ImpossiblePath() {
    }

    /** Client side answer (synced feet direction), installed by the client setup. */
    public static volatile java.util.function.Predicate<Player> clientActive = p -> false;

    public static boolean active(Player p) {
        return p.level().isClientSide() ? clientActive.test(p) : RangiPowers.mode(p, RangiAbility.PATH) == 1;
    }

    /** V: start or stop walking on everything. */
    public static void toggle(ServerPlayer player) {
        boolean on = !active(player);
        RangiPowers.setMode(player, RangiAbility.PATH, on ? 1 : 0);
        if (on) {
            WALKERS.put(player.getUUID(), Direction.DOWN);
        } else {
            WALKERS.remove(player.getUUID());
            if (!player.isCreative() && !player.isSpectator() && !RangiPowers.timeFlight(player)) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
        broadcast(player, on ? Direction.DOWN : null);
        player.displayClientMessage(Component.translatable(on ? "rangi.message.path_on" : "rangi.message.path_off")
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** From the walker's client: its feet now point another way. */
    public static void turn(ServerPlayer player, Direction feet) {
        if (active(player)) {
            WALKERS.put(player.getUUID(), feet);
            player.setPos(player.getX(), player.getY(), player.getZ()); // the server's copy of the hitbox turns too
            broadcast(player, feet);
        }
    }

    /** Client side feet direction (synced), installed by the client setup. */
    public static volatile java.util.function.Function<Player, Direction> clientFeet = p -> null;

    /** Where a walker's feet point (both sides), or null for anyone not walking the path. */
    public static Direction feet(Player p) {
        return p.level().isClientSide() ? clientFeet.apply(p) : WALKERS.get(p.getUUID());
    }

    /** Off the ground the normal way: the hitbox, the eyes and the camera are turned. */
    public static boolean turned(net.minecraft.world.entity.Entity e) {
        if (!(e instanceof Player p)) {
            return false;
        }
        Direction d = feet(p);
        return d != null && d != Direction.DOWN;
    }

    /**
     * A walker's body turned with its surface: from the feet (on the surface) it reaches the body's
     * height straight out from the surface, and is as wide as usual across.
     */
    public static net.minecraft.world.phys.AABB body(Player p, net.minecraft.world.phys.Vec3 feet, Direction g) {
        double h = p.getBbHeight(), r = p.getBbWidth() / 2;
        net.minecraft.world.phys.Vec3 up = net.minecraft.world.phys.Vec3.atLowerCornerOf(g.getOpposite().getNormal());
        net.minecraft.world.phys.Vec3 far = feet.add(up.scale(h));
        double minX = Math.min(feet.x, far.x), maxX = Math.max(feet.x, far.x);
        double minY = Math.min(feet.y, far.y), maxY = Math.max(feet.y, far.y);
        double minZ = Math.min(feet.z, far.z), maxZ = Math.max(feet.z, far.z);
        if (g.getAxis() != Direction.Axis.X) { minX -= r; maxX += r; }
        if (g.getAxis() != Direction.Axis.Y) { minY -= r; maxY += r; }
        if (g.getAxis() != Direction.Axis.Z) { minZ -= r; maxZ += r; }
        return new net.minecraft.world.phys.AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** A walker's eyes: the usual eye height, straight out from its surface. */
    public static net.minecraft.world.phys.Vec3 eyes(Player p, net.minecraft.world.phys.Vec3 feet, Direction g) {
        return feet.add(net.minecraft.world.phys.Vec3.atLowerCornerOf(g.getOpposite().getNormal()).scale(p.getEyeHeight()));
    }

    private static void broadcast(ServerPlayer player, Direction feet) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new PathPacket(player.getId(), feet == null ? -1 : feet.ordinal()));
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !active(player)) {
            return;
        }
        WALKERS.putIfAbsent(player.getUUID(), Direction.DOWN);
        // Standing on air must not read as flying: allow it, but never let real flight start.
        if (!player.getAbilities().mayfly || player.getAbilities().flying && !RangiPowers.timeFlight(player)) {
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
        player.fallDistance = 0.0F;
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer walker && event.getEntity() instanceof ServerPlayer viewer) {
            Direction d = WALKERS.get(walker.getUUID());
            if (d != null) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new PathPacket(walker.getId(), d.ordinal()));
            }
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && active(p)) {
            WALKERS.put(p.getUUID(), Direction.DOWN);
            broadcast(p, Direction.DOWN);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && active(p)) {
            WALKERS.put(p.getUUID(), Direction.DOWN);
            broadcast(p, Direction.DOWN);
        }
    }
}
