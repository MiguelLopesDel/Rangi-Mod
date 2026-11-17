package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.entity.AbsoluteKill;
import io.github.miguellopesdel.rangi.network.BlackHolePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Black Hole: a point of collapsed spacetime. Everything around falls in (inverse square
 * gravity); what crosses the event horizon is stretched into a thread (spaghettified, drawn on
 * the client) and then dies, whatever it is: absolute damage. The caster does not fall in.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class BlackHoles {
    public static final int LIFE = 15 * 20;
    public static final double PULL_RADIUS = 56.0, HORIZON = 2.4;
    /** Ticks a body spends being stretched at the horizon before it is gone. */
    public static final int SPAGHETTI_TICKS = 20;
    private static final double G = 34.0, MAX_PULL = 1.6;

    /** The variants: a black hole, a white hole, a thrown one, the horizon over you, a lens alone. */
    public static final int BLACK = 0, WHITE = 1, PROJECTILE = 2, SHIELD = 3, LENS = 4, VARIANTS = 5;
    private static final String[] NAMES = {"black", "white", "projectile", "horizon", "lens"};
    /** A thrown hole: how fast it flies (blocks/tick) and how long it lasts. */
    public static final double PROJECTILE_SPEED = 1.5;
    public static final int PROJECTILE_LIFE = 6 * 20;
    /** The horizon over you swallows shots that come this close. */
    public static final double SHIELD_RADIUS = 4.0;

    public static String name(int kind) {
        return NAMES[Math.floorMod(kind, VARIANTS)];
    }

    public static final class Hole {
        public final int id;
        public final UUID owner;
        public final ResourceKey<Level> dimension;
        public Vec3 pos;
        public int age;
        public int kind = BLACK;
        /** Flying (a thrown hole), until it meets a block. */
        public Vec3 velocity = Vec3.ZERO;
        /** Its size, against an ordinary hole's. */
        public float size = 1.0F;
        /** Ticks it lasts (0: as long as it is kept, like the horizon over you). */
        public int life = LIFE;
        /** A white hole's: the blocks it tore loose and threw, and how everything it drives was moving. */
        final List<net.minecraft.world.entity.item.FallingBlockEntity> debris = new java.util.ArrayList<>();
        final Map<Integer, Vec3> motion = new HashMap<>();
        /** Made permanent (Persistence): it never evaporates. */
        boolean permanent;
        final Map<UUID, Integer> stretching = new HashMap<>();

        Hole(int id, UUID owner, ResourceKey<Level> dimension, Vec3 pos) {
            this.id = id;
            this.owner = owner;
            this.dimension = dimension;
            this.pos = pos;
        }
    }

    private static final List<Hole> HOLES = new CopyOnWriteArrayList<>();
    private static int nextId = 1;

    private BlackHoles() {
    }

    public static List<Hole> holes() {
        return HOLES;
    }

    public static int mode(net.minecraft.world.entity.player.Player player) {
        return Math.floorMod(io.github.miguellopesdel.rangi.ability.RangiPowers.mode(player, io.github.miguellopesdel.rangi.ability.RangiAbility.BLACK_HOLE), VARIANTS);
    }

    public static void cycleMode(ServerPlayer player) {
        int next = (mode(player) + 1) % VARIANTS;
        io.github.miguellopesdel.rangi.ability.RangiPowers.setMode(player, io.github.miguellopesdel.rangi.ability.RangiAbility.BLACK_HOLE, next);
        player.displayClientMessage(Component.translatable("rangi.message.black_hole_mode",
                Component.translatable("rangi.black_hole_mode." + name(next))).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** V, by variant. */
    public static void use(ServerPlayer player) {
        switch (mode(player)) {
            case WHITE -> place(player, WHITE);
            case PROJECTILE -> shoot(player);
            case SHIELD -> toggleShield(player);
            case LENS -> place(player, LENS);
            default -> place(player, BLACK);
        }
    }

    /** One of each kind per caster: a new one replaces the last (the horizon over you stays). */
    private static void replace(ServerPlayer player, int kind) {
        for (Hole h : HOLES) {
            if (h.owner.equals(player.getUUID()) && h.kind == kind) {
                end(player.server.getLevel(h.dimension), h);
            }
        }
    }

    /** A hole thrown down the crosshair: small, flying until it meets a block, then it stays a while. */
    static void shoot(ServerPlayer player) {
        replace(player, PROJECTILE);
        Vec3 dir = player.getLookAngle();
        Hole h = new Hole(nextId++, player.getUUID(), player.serverLevel().dimension(), player.getEyePosition().add(dir.scale(2.0)));
        h.kind = PROJECTILE;
        h.size = 0.35F;
        h.life = PROJECTILE_LIFE;
        h.velocity = dir.scale(PROJECTILE_SPEED);
        h.age = 20; // already formed: it leaves the hand whole
        HOLES.add(h);
        broadcast(player.serverLevel(), h, true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.PLAYERS, 1.5F, 1.6F);
    }

    /** The horizon over you: on, or off again. */
    static void toggleShield(ServerPlayer player) {
        for (Hole h : HOLES) {
            if (h.owner.equals(player.getUUID()) && h.kind == SHIELD) {
                end(player.server.getLevel(h.dimension), h);
                player.displayClientMessage(Component.translatable("rangi.message.black_hole_shield_off").withStyle(ChatFormatting.GRAY), true);
                return;
            }
        }
        Hole h = new Hole(nextId++, player.getUUID(), player.serverLevel().dimension(), shieldPoint(player));
        h.kind = SHIELD;
        h.size = 0.2F;
        h.life = 0;
        HOLES.add(h);
        broadcast(player.serverLevel(), h, true);
        player.displayClientMessage(Component.translatable("rangi.message.black_hole_shield_on").withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    private static Vec3 shieldPoint(Entity owner) {
        return owner.position().add(0, owner.getBbHeight() + 0.9, 0);
    }

    /** V (black, white, lens): at the crosshair point. */
    static void place(ServerPlayer player, int kind) {
        replace(player, kind);
        // Right where the crosshair lands; on a block, drawn back a little toward the caster so
        // the hole sits in front of the surface instead of buried in it.
        var hit = Targeting.pick(player, 64, true);
        Vec3 at = hit.getLocation();
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            Vec3 back = player.getEyePosition().subtract(at);
            double room = back.length();
            at = at.add(back.normalize().scale(Math.min(HORIZON + 0.5, room * 0.5)));
        }
        Hole hole = new Hole(nextId++, player.getUUID(), player.serverLevel().dimension(), at);
        hole.kind = kind;
        HOLES.add(hole);
        broadcast(player.serverLevel(), hole, true);
        player.serverLevel().playSound(null, at.x, at.y, at.z, kind == LENS ? SoundEvents.AMETHYST_BLOCK_RESONATE : SoundEvents.WARDEN_SONIC_BOOM,
                SoundSource.PLAYERS, 3.0F, kind == WHITE ? 1.4F : 0.4F);
        player.displayClientMessage(Component.translatable("rangi.message.black_hole_on_" + name(kind)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** Places a hole of a kind at a point (tests call it directly). */
    public static Hole spawn(UUID owner, ServerLevel level, Vec3 at, int kind) {
        Hole hole = spawn(owner, level, at);
        hole.kind = kind;
        broadcast(level, hole, true);
        return hole;
    }

    static Hole spawn(UUID owner, ServerLevel level, Vec3 at) {
        Hole hole = new Hole(nextId++, owner, level.dimension(), at);
        HOLES.add(hole);
        broadcast(level, hole, true);
        return hole;
    }

    /** Persistence: holes near this point never evaporate (or evaporate normally again). */
    static boolean prolong(ServerLevel level, Vec3 aim, boolean forever) {
        boolean any = false;
        for (Hole h : HOLES) {
            if (h.dimension.equals(level.dimension()) && h.pos.distanceToSqr(aim) < 16 * 16) {
                h.permanent = forever;
                if (!forever) {
                    h.age = 60;
                }
                broadcast(level, h, true);
                any = true;
            }
        }
        return any;
    }

    static void clear(ServerLevel level) {
        for (Hole h : HOLES) {
            end(level, h);
        }
    }

    /** R: let your black hole evaporate now. */
    public static void collapse(ServerPlayer player, boolean tell) {
        for (Hole h : HOLES) {
            if (h.owner.equals(player.getUUID())) {
                end(player.server.getLevel(h.dimension), h);
                if (tell) {
                    player.displayClientMessage(Component.translatable("rangi.message.black_hole_off").withStyle(ChatFormatting.GRAY), true);
                }
            }
        }
    }

    private static void end(ServerLevel level, Hole h) {
        HOLES.remove(h);
        if (level != null) {
            broadcast(level, h, false);
            level.playSound(null, h.pos.x, h.pos.y, h.pos.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 3.0F, 0.3F);
        }
    }

    private static void broadcast(ServerLevel level, Hole h, boolean on) {
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), packet(level, h, on));
    }

    private static BlackHolePacket packet(ServerLevel level, Hole h, boolean on) {
        int follow = -1;
        if (h.kind == SHIELD) {
            Entity owner = level.getServer().getPlayerList().getPlayer(h.owner);
            follow = owner == null ? -1 : owner.getId();
        }
        return new BlackHolePacket(h.id, on, h.pos.x, h.pos.y, h.pos.z, h.age, h.kind, h.velocity.x, h.velocity.y, h.velocity.z,
                h.size, h.permanent ? 0 : h.life, follow);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (Hole h : HOLES) {
            if (!h.dimension.equals(level.dimension())) {
                continue;
            }
            if (h.permanent || h.life <= 0) {
                h.age = Math.min(h.age + 1, 60);
                if (level.getGameTime() % 100 == 0) {
                    broadcast(level, h, true); // keeps every client's copy from fading out
                }
            } else if (++h.age >= h.life) {
                end(level, h);
                continue;
            }
            if (h.age % 40 == 0 && h.kind != LENS) {
                level.playSound(null, h.pos.x, h.pos.y, h.pos.z, SoundEvents.PORTAL_AMBIENT, SoundSource.PLAYERS, 2.5F * h.size, h.kind == WHITE ? 1.2F : 0.3F);
            }
            switch (h.kind) {
                case SHIELD -> shield(level, h);
                case LENS -> {
                }
                case WHITE -> WhiteHole.tick(level, h, level.getServer().getPlayerList().getPlayer(h.owner));
                case PROJECTILE -> {
                    fly(level, h);
                    pull(level, h);
                }
                default -> pull(level, h);
            }
        }
    }

    /** A thrown hole flies straight on until it meets a block; there it stays for the rest of its life. */
    private static void fly(ServerLevel level, Hole h) {
        if (h.velocity.lengthSqr() < 1e-6) {
            return;
        }
        Vec3 next = h.pos.add(h.velocity);
        var hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new net.minecraft.world.level.ClipContext(h.pos, next, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, (Entity) null));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS
                || hit.getLocation().distanceToSqr(next) > 1e-8
                || !level.isLoaded(net.minecraft.core.BlockPos.containing(next))) {
            h.pos = hit.getLocation().subtract(h.velocity.normalize().scale(HORIZON * h.size + 0.3));
            h.velocity = Vec3.ZERO;
            broadcast(level, h, true); // where it stopped
            level.playSound(null, h.pos.x, h.pos.y, h.pos.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.5F, 0.8F);
            return;
        }
        h.pos = next;
    }

    /** The horizon over you: it rides above your head and swallows the shots that come near you. */
    private static void shield(ServerLevel level, Hole h) {
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(h.owner);
        if (owner == null || owner.level() != level || !owner.isAlive()
                || !io.github.miguellopesdel.rangi.ability.RangiPowers.can(owner, io.github.miguellopesdel.rangi.ability.RangiAbility.BLACK_HOLE)) {
            end(level, h);
            return;
        }
        h.pos = shieldPoint(owner);
        swallowShots(level, owner);
    }

    /** Shots that come near the owner vanish into the horizon (the owner's own leave freely). Returns how many. */
    public static int swallowShots(ServerLevel level, Entity owner) {
        int n = 0;
        AABB near = owner.getBoundingBox().inflate(SHIELD_RADIUS);
        for (Entity e : level.getEntities(owner, near, e -> e instanceof net.minecraft.world.entity.projectile.Projectile && e.isAlive())) {
            if (((net.minecraft.world.entity.projectile.Projectile) e).getOwner() == owner) {
                continue;
            }
            Vec3 c = e.position();
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL, c.x, c.y, c.z, 12, 0.1, 0.1, 0.1, 0.1);
            e.discard();
            n++;
        }
        return n;
    }

    /** One tick of a hole's doing (tests call it directly). */
    public static void act(ServerLevel level, Hole h) {
        switch (h.kind) {
            case SHIELD -> shield(level, h);
            case LENS -> {
            }
            case WHITE -> WhiteHole.tick(level, h, level.getServer().getPlayerList().getPlayer(h.owner));
            case PROJECTILE -> {
                fly(level, h);
                pull(level, h);
            }
            default -> pull(level, h);
        }
    }

    private static void pull(ServerLevel level, Hole h) {
        double radius = PULL_RADIUS * Math.max(h.size, 0.35), horizon = HORIZON * h.size, g = G * h.size;
        AABB area = new AABB(h.pos, h.pos).inflate(radius);
        for (Entity e : level.getEntities((Entity) null, area, e -> e.isAlive() && !e.isSpectator() && !e.getUUID().equals(h.owner))) {
            if (e instanceof Player p && p.isCreative()) {
                continue;
            }
            Vec3 to = h.pos.subtract(e.getBoundingBox().getCenter());
            double d = to.length();
            if (d > radius || d < 1.0E-3) {
                continue;
            }
            if (d < horizon) {
                int t = h.stretching.merge(e.getUUID(), 1, Integer::sum);
                // held at the horizon while it is stretched
                e.setDeltaMovement(to.scale(0.3));
                e.hurtMarked = true;
                e.fallDistance = 0.0F;
                if (t >= SPAGHETTI_TICKS) {
                    h.stretching.remove(e.getUUID());
                    if (e instanceof LivingEntity living) {
                        Entity owner = level.getServer().getPlayerList().getPlayer(h.owner);
                        AbsoluteKill.kill(living, ModDamageTypes.BLACK_HOLE, null, owner);
                    } else {
                        e.discard();
                    }
                }
                continue;
            }
            double a = Math.min(MAX_PULL, g / (d * d));
            e.setDeltaMovement(e.getDeltaMovement().scale(0.98).add(to.scale(a / d)));
            e.hurtMarked = true;
            e.fallDistance = 0.0F;
            if (e instanceof LivingEntity living) {
                living.setOnGround(false);
            }
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            for (Hole h : HOLES) {
                if (h.dimension.equals(p.level().dimension())) {
                    RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), packet(p.serverLevel(), h, true));
                }
            }
        }
    }

    /** The world closing: nothing of this one carries into the next opened (what is open now closes with the world (nothing of it is kept)). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        HOLES.clear();
    }
}
