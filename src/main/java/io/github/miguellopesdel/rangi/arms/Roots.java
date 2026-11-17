package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rooting, a technique of the arms: hands burst out of the ground all about where its owner looks and seize
 * every creature there by the feet, holding them where they stand (and pulling down to the ground what flies)
 * for a while, or until V again.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Roots {
    /** How far about the place looked at; the most held at once; how long they hold (ticks); ticks to grow and to sink. */
    static final double RADIUS = 10, REACH = 48;
    static final int MOST = 32, HOLD = 20 * 12, GROW = 6;
    /** How fast what flies is drawn down (blocks a tick). */
    private static final double PULL = 0.8;

    private static final class Grip {
        final LivingEntity e;
        final Vec3 anchor;
        /** Where the arm comes up out of the ground (a little to one side of the feet). */
        final Vec3 hole;
        final double size;

        Grip(LivingEntity e, Vec3 anchor, Vec3 hole) {
            this.e = e;
            this.anchor = anchor;
            this.hole = hole;
            this.size = Math.max(0.5, Math.min(4.0, e.getBbWidth() * 0.7 + 0.2));
        }
    }

    private static final class Rooting {
        final List<Grip> grips = new ArrayList<>();
        final long born;
        long fading = -1;

        Rooting(long born) {
            this.born = born;
        }
    }

    private static final Map<UUID, Rooting> ROOTS = new HashMap<>();
    private static boolean listening;

    private Roots() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.ROOTS);
    }

    /** Whether a creature is held by the feet by someone's hands now. */
    public static boolean rooted(LivingEntity e) {
        for (Rooting r : ROOTS.values())
            if (r.fading < 0) for (Grip g : r.grips) if (g.e == e) return true;
        return false;
    }

    /** V: hands out of the ground about where its owner looks (or, holding already, let go). */
    public static void use(ServerPlayer player) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.register(Roots.class);
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        Rooting old = ROOTS.get(player.getUUID());
        if (old != null && old.fading < 0) {
            old.fading = now;
            return;
        }
        Vec3 eye = player.getEyePosition();
        HitResult hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == HitResult.Type.MISS ? player.position() : hit.getLocation();
        List<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(RADIUS, RADIUS * 0.6, RADIUS),
                e -> Legion.isPrey(player, e) && e.position().distanceTo(at) <= RADIUS);
        found.sort(java.util.Comparator.comparingDouble(e -> e.position().distanceToSqr(at)));
        if (found.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.roots.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Rooting r = new Rooting(now);
        for (LivingEntity e : found) {
            if (r.grips.size() >= MOST) break;
            Vec3 anchor = ground(level, e.position());
            double a = level.random.nextDouble() * Math.PI * 2, off = e.getBbWidth() * 0.5 + 0.6;
            Vec3 hole = new Vec3(anchor.x + Math.cos(a) * off, anchor.y - 0.6, anchor.z + Math.sin(a) * off);
            r.grips.add(new Grip(e, anchor, hole));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(BlockPos.containing(anchor).below())),
                    hole.x, anchor.y + 0.1, hole.z, 12, 0.3, 0.1, 0.3, 0.15);
        }
        ROOTS.put(player.getUUID(), r);
        level.playSound(null, BlockPos.containing(at), SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 2.0F, 0.5F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.0F, 1.2F);
        player.displayClientMessage(Component.translatable("rangi.roots.held", r.grips.size()).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** The ground under a point (the point itself if there is none near below). */
    private static Vec3 ground(ServerLevel level, Vec3 at) {
        BlockPos.MutableBlockPos p = BlockPos.containing(at).mutable();
        for (int i = 0; i < 64 && p.getY() > level.getMinBuildHeight(); i++) {
            BlockPos below = p.below();
            if (!level.isLoaded(below)) break;
            if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) return new Vec3(at.x, p.getY(), at.z);
            p.move(0, -1, 0);
        }
        return at;
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Rooting r = ROOTS.get(player.getUUID());
        if (r == null) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (!player.isAlive() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            gone(player);
            return;
        }
        if (r.fading < 0 && now - r.born > HOLD) r.fading = now;
        if (r.fading >= 0 && now - r.fading > GROW) {
            gone(player);
            return;
        }
        for (Iterator<Grip> it = r.grips.iterator(); it.hasNext(); ) {
            Grip g = it.next();
            LivingEntity e = g.e;
            if (!e.isAlive() || e.isRemoved() || e.level() != level) {
                it.remove();
                continue;
            }
            if (r.fading >= 0) continue;
            // drawn down to the ground (what flies), then held there by the feet
            Vec3 pos = e.position(), to = g.anchor.subtract(pos);
            Vec3 next = to.length() <= PULL ? g.anchor : pos.add(to.normalize().scale(PULL));
            if (pos.distanceToSqr(next) > 0.0025) e.teleportTo(next.x, next.y, next.z);
            e.setDeltaMovement(Vec3.ZERO);
            e.fallDistance = 0;
            e.hurtMarked = true;
            Restless.put(e, next);
        }
        sync(player, r, now);
    }

    private static void sync(ServerPlayer player, Rooting r, long now) {
        float grow = (float) (r.fading >= 0 ? Mth.clamp(1 - (now - r.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - r.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        int s = Legion.STRIDE;
        float[] arms = new float[r.grips.size() * s];
        int[] none = new int[r.grips.size()];
        for (int i = 0; i < r.grips.size(); i++) {
            Grip g = r.grips.get(i);
            int o = i * s;
            Vec3 feet = g.e.position().add(0, Math.min(0.4, g.e.getBbHeight() * 0.15), 0);
            arms[o] = (float) (g.hole.x - anchor.x);
            arms[o + 1] = (float) (g.hole.y - anchor.y);
            arms[o + 2] = (float) (g.hole.z - anchor.z);
            arms[o + 3] = (float) (feet.x - anchor.x);
            arms[o + 4] = (float) (feet.y - anchor.y);
            arms[o + 5] = (float) (feet.z - anchor.z);
            arms[o + 6] = Legion.Grip.FIST.ordinal();
            // (a hand only as big as the feet it holds)
            arms[o + 7] = (float) g.size;
            none[i] = -1;
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arms, none));
    }

    private static void gone(ServerPlayer player) {
        if (ROOTS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) ROOTS.remove(p.getUUID());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) gone(p);
    }

    /** Sent away (crouch and V, or every hand of the arms let go): stopped where it is. */
    public static void dismiss(ServerPlayer player) {
        gone(player);
    }
}
