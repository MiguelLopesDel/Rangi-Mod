package io.github.miguellopesdel.rangi.firmament;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.Limbo;
import io.github.miguellopesdel.rangi.network.FirmamentPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The hyperversal space beyond the rifts: a dimension of nothing, outside ordinary space, where
 * nothing falls. Whatever crosses a rift's tear (it hangs twenty thousand blocks up) comes out
 * there at once, still moving as it moved; under the arrival hangs the way back, a tear showing
 * the world's sky, and whatever crosses it falls back out of that sky unhurt by the landing.
 * Diving far down out there also brings one back, should every rift have closed.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Hyperspace {
    public static final ResourceKey<Level> SPACE = ResourceKey.create(Registries.DIMENSION, Rangi.id("hyperspace"));
    /** The rift hangs this high over the world, and is this large (half lengths, blocks). */
    public static final double RIFT_HEIGHT = 20000, HALF_LENGTH = 9000, HALF_WIDTH = 3000;
    /** Out there, the way back lies at this height; arrivals come out a little above it. */
    public static final double RETURN_Y = 0, ARRIVE_ABOVE = 6, LOST_BELOW = -1000;
    /** Coming back, one falls out of the sky this far above the top of the world. */
    private static final double FALL_FROM = 96;
    private static final String ZERO_G = "rangi:zeroG", SKYFALL = "rangi:skyfall", SPACE_FLIGHT = "rangi:spaceFlight";
    private static final int BEAST_EVERY = 80, BEASTS_NEAR = 3, BEASTS_MAX = 24;

    private Hyperspace() {
    }

    public static boolean isSpace(Level level) {
        return level.dimension() == SPACE;
    }

    /** Whether (x, z) lies within a tear centred there along that heading (the tear's lens shape). */
    static boolean inside(Vec3 centre, long seed, double x, double z) {
        float heading = (seed & 0xFFFF) / 65535F * Mth.TWO_PI;
        double dx = x - centre.x, dz = z - centre.z;
        double u = (dx * Mth.cos(heading) + dz * Mth.sin(heading)) / HALF_LENGTH;
        double v = (-dx * Mth.sin(heading) + dz * Mth.cos(heading)) / HALF_WIDTH;
        return Math.abs(u) < 1 && Math.abs(v) <= Math.pow(1 - u * u, 0.7);
    }

    /**
     * Whether it went through that height since last tick. A player's yo cannot tell: every
     * movement packet snaps it to the new position, so a player's last height is kept by hand
     * (at the end of each server tick, see onServerTick).
     */
    private static boolean crossed(Entity e, double plane) {
        double before = e.yo;
        if (e instanceof ServerPlayer) {
            before = e.getPersistentData().contains("rangi:lastY") ? e.getPersistentData().getDouble("rangi:lastY") : e.getY();
        }
        return (before < plane && e.getY() >= plane) || (before > plane && e.getY() <= plane);
    }

    // ------------------------------------------------------------------ crossing

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        MinecraftServer server = event.getServer();
        ServerLevel space = server.getLevel(SPACE);
        if (space == null) return;
        Map<java.util.UUID, Firmament.Rift> rifts = Firmament.rifts();
        // into the space, through a rift's tear
        for (Firmament.Rift rift : rifts.values()) {
            ServerLevel from = server.getLevel(rift.dimension());
            if (from == null || from == space) continue;
            List<Entity> going = new ArrayList<>();
            for (Entity e : from.getAllEntities()) {
                if (Math.max(e.yo, e.getY()) < rift.pos().y - 64 || e.isPassenger() || e.isRemoved()) continue;
                if (crossed(e, rift.pos().y) && inside(rift.pos(), rift.seed(), e.getX(), e.getZ())) going.add(e);
            }
            for (Entity e : going) carry(e, space, new Vec3(e.getX(), RETURN_Y + ARRIVE_ABOVE, e.getZ()), false);
        }
        // and back out, through the way back, or diving too deep
        List<Entity> returning = new ArrayList<>();
        List<ServerLevel> to = new ArrayList<>();
        List<Vec3> at = new ArrayList<>();
        for (Entity e : space.getAllEntities()) {
            if (e.isPassenger() || e.isRemoved()) continue;
            if (crossed(e, RETURN_Y)) {
                for (Firmament.Rift rift : rifts.values()) {
                    ServerLevel home = server.getLevel(rift.dimension());
                    if (home == null || !inside(rift.pos(), rift.seed(), e.getX(), e.getZ())) continue;
                    returning.add(e);
                    to.add(home);
                    // out of the sky over the same place, a little above the world's top: a fall of
                    // seconds, not of the whole twenty thousand blocks
                    at.add(new Vec3(e.getX(), home.getMaxBuildHeight() + FALL_FROM, e.getZ()));
                    break;
                }
            } else if (e.getY() < LOST_BELOW) {
                ServerLevel overworld = server.overworld();
                returning.add(e);
                to.add(overworld);
                at.add(new Vec3(e.getX(), overworld.getMaxBuildHeight() + FALL_FROM, e.getZ()));
            }
        }
        for (int i = 0; i < returning.size(); i++) carry(returning.get(i), to.get(i), at.get(i), true);
        // each player's height now, to compare against next tick (after a crossing too: the new
        // height, far from the plane just passed, keeps it from counting twice)
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.getPersistentData().putDouble("rangi:lastY", player.getY());
        }
        if (server.getTickCount() % BEAST_EVERY == 0) spawnBeasts(space);
    }

    /** Takes a body across at once: still moving as it moved, no loading screen for a player. */
    public static void carry(Entity e, ServerLevel to, Vec3 at, boolean skyfall) {
        Vec3 velocity = e.getDeltaMovement();
        if (e instanceof ServerPlayer player) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), FirmamentPacket.seamless());
        }
        e.ejectPassengers();
        Entity arrived = Limbo.carry(e, to, at, e.getYRot(), e.getXRot());
        if (arrived == null) return;
        arrived.setDeltaMovement(velocity);
        arrived.hurtMarked = true;
        arrived.fallDistance = 0;
        if (skyfall) arrived.getPersistentData().putBoolean(SKYFALL, true);
    }

    // ------------------------------------------------------------------ nothing falls

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity e = event.getEntity();
        if (isSpace(event.getLevel())) {
            if (!e.isNoGravity()) {
                e.setNoGravity(true);
                e.getPersistentData().putBoolean(ZERO_G, true);
            }
        } else if (e.getPersistentData().getBoolean(ZERO_G)) {
            e.setNoGravity(false);
            e.getPersistentData().remove(ZERO_G);
        }
    }

    /** Out there a player floats free, flying any way; the flight is taken back on leaving. */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !isSpace(player.level())) return;
        var abilities = player.getAbilities();
        if (!abilities.mayfly || !abilities.flying) {
            if (!abilities.mayfly) player.getPersistentData().putBoolean(SPACE_FLIGHT, true);
            abilities.mayfly = true;
            abilities.flying = true;
            player.onUpdateAbilities();
        }
        player.fallDistance = 0;
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getFrom() == SPACE && player.getPersistentData().getBoolean(SPACE_FLIGHT)) {
            player.getPersistentData().remove(SPACE_FLIGHT);
            if (!player.isCreative() && !player.isSpectator() && !RangiPowers.timeFlight(player)) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
        if (event.getTo() == SPACE) Firmament.syncReturns(player);
    }

    /** Falling back out of the sky from the space does not hurt on landing. */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (event.getEntity().getPersistentData().getBoolean(SKYFALL)) {
            event.getEntity().getPersistentData().remove(SKYFALL);
            event.setCanceled(true);
        }
    }

    // ------------------------------------------------------------------ the beasts

    /** The beasts of the end roam around whoever is out there. */
    private static void spawnBeasts(ServerLevel space) {
        List<EndBeast> all = new ArrayList<>(space.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(EndBeast.class), Entity::isAlive));
        if (all.size() >= BEASTS_MAX) return;
        for (Player player : space.players()) {
            long near = all.stream().filter(b -> b.distanceToSqr(player) < 300 * 300).count();
            if (near >= BEASTS_NEAR) continue;
            EndBeast beast = ModEntities.END_BEAST.get().create(space);
            if (beast == null) continue;
            double a = space.random.nextDouble() * Mth.TWO_PI, d = 140 + space.random.nextDouble() * 60;
            beast.moveTo(player.getX() + Math.cos(a) * d, player.getY() + space.random.nextGaussian() * 30, player.getZ() + Math.sin(a) * d,
                    space.random.nextFloat() * 360, 0);
            space.addFreshEntity(beast);
            all.add(beast);
        }
    }
}
