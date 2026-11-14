package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.network.LimboRiftPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * A tear in the world into the Limbo, open for a while where its owner aims. Whatever passes
 * through it falls in: shots vanish into the void, creatures, players and dropped things land on
 * the exile ground. Its owner passes through untouched.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LimboRift {
    public static final int TICKS = 200;
    public static final float WIDTH = 2.6F, HEIGHT = 3.6F;
    private static final List<Rift> OPEN = new ArrayList<>();
    private static int ids;

    private record Rift(int id, ResourceKey<Level> dimension, ServerPlayer opener, Vec3 centre, Vec3 normal, Vec3 side, int[] left) {
        UUID owner() {
            return opener.getUUID();
        }
    }

    private LimboRift() {
    }

    /** V in rift mode: a tear where you aim (a few blocks ahead), facing you. */
    public static void open(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 aim = Targeting.point(player, 24.0);
        Vec3 flat = player.getLookAngle().multiply(1, 0, 1);
        flat = flat.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : flat.normalize();
        double reach = Math.min(eye.distanceTo(aim) - 0.8, 24.0);
        Vec3 centre = eye.add(player.getLookAngle().scale(Math.max(2.5, reach))).add(0, -0.2, 0);
        open(player.serverLevel(), player, centre, flat, TICKS);
        player.serverLevel().playSound(null, centre.x, centre.y, centre.z, SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.6F, 1.6F);
    }

    /** Opens a tear at a place, facing along {@code normal} (tests call it directly). */
    public static void open(ServerLevel level, ServerPlayer owner, Vec3 centre, Vec3 normal, int ticks) {
        Vec3 side = normal.cross(new Vec3(0, 1, 0)).normalize();
        Rift rift = new Rift(++ids, level.dimension(), owner, centre, normal, side, new int[]{ticks});
        OPEN.add(rift);
        float yaw = (float) Math.toDegrees(Math.atan2(-normal.x, normal.z));
        RangiNetwork.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(centre.x, centre.y, centre.z, 160, level.dimension())),
                new LimboRiftPacket(rift.id(), centre, yaw, WIDTH, HEIGHT, ticks));
    }

    /** Just the sight of a tear, briefly (a portal stepped through). */
    public static void flash(ServerLevel level, Vec3 centre, float yaw, int ticks) {
        RangiNetwork.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(centre.x, centre.y, centre.z, 160, level.dimension())),
                new LimboRiftPacket(++ids, centre, yaw, WIDTH, HEIGHT, ticks));
    }

    /** Whether a point lies in the tear (its almond shape, a little thickness either side). */
    private static boolean inside(Rift r, Vec3 p) {
        Vec3 d = p.subtract(r.centre());
        if (Math.abs(d.dot(r.normal())) > 0.7) {
            return false;
        }
        double v = d.y / (HEIGHT / 2);
        if (Math.abs(v) > 1) {
            return false;
        }
        double halfWidth = WIDTH / 2 * Math.sqrt(1 - v * v);
        return Math.abs(d.dot(r.side())) <= halfWidth + 0.3;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !OPEN.isEmpty()) {
            tick(event.getServer());
        }
    }

    /** Every open tear swallows what passes through it (tests call it directly). */
    public static void tick(MinecraftServer server) {
        for (Iterator<Rift> it = OPEN.iterator(); it.hasNext(); ) {
            Rift r = it.next();
            ServerLevel level = server.getLevel(r.dimension());
            if (level == null || --r.left()[0] < 0) {
                it.remove();
                continue;
            }
            // its opener as they are now (a relog makes a new player object), or as they were
            ServerPlayer online = server.getPlayerList().getPlayer(r.owner());
            ServerPlayer owner = online != null ? online : r.opener().isRemoved() ? null : r.opener();
            AABB box = new AABB(r.centre(), r.centre()).inflate(WIDTH / 2 + 1, HEIGHT / 2 + 1, WIDTH / 2 + 1);
            for (Entity e : level.getEntities((Entity) null, box, Entity::isAlive)) {
                if (e.getUUID().equals(r.owner()) || e.isPassenger() || !inside(r, e.getBoundingBox().getCenter())) {
                    continue;
                }
                Vec3 c = e.getBoundingBox().getCenter();
                if (e instanceof Projectile) {
                    e.discard(); // into the void it goes
                } else if (owner != null) {
                    LimboPowers.exile(owner, e, false);
                } else {
                    continue;
                }
                level.sendParticles(ParticleTypes.REVERSE_PORTAL, c.x, c.y, c.z, 16, 0.2, 0.2, 0.2, 0.15);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.6F, 0.5F);
            }
        }
    }

    public static int open() {
        return OPEN.size();
    }

    /** The world closing: nothing of this one carries into the next opened (open rifts close with the world). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        OPEN.clear();
    }
}
