package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fetching, a technique of the arms: one long hand goes out to what its owner looks at, however far (an item
 * lying there, a creature, a stray pet, or a chest, whose contents it empties), takes it and brings it back:
 * what lies about into their hands, a creature set down before them.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Fetch {
    static final double REACH = 128;
    private static final int GROW = 8, OUT = 20 * 8;
    private static final double SPEED = 4.5;

    private static final class Trip {
        Vec3 root, tip, goal;
        final long born;
        long fading = -1;
        Entity carried;
        int targetId = -1;
        BlockPos chest;
        boolean back;
        int timer = OUT;

        Trip(ServerPlayer player) {
            root = shoulder(player);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    private static final Map<UUID, Trip> TRIPS = new HashMap<>();
    private static boolean listening;

    private Fetch() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.FETCH);
    }

    /** V: the hand goes for what is looked at (or, out already, comes back). */
    public static void use(ServerPlayer player) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.register(Fetch.class);
        }
        Trip old = TRIPS.get(player.getUUID());
        if (old != null && old.fading < 0) {
            old.back = true;
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle(), end = eye.add(look.scale(REACH));
        BlockHitResult block = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        Vec3 stop = block.getLocation();
        AABB box = player.getBoundingBox().expandTowards(stop.subtract(eye)).inflate(1.5);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, player, eye, stop, box,
                e -> e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof LivingEntity l && Grasp.seizable(player, l));
        Trip t = new Trip(player);
        if (hit != null) t.targetId = hit.getEntity().getId();
        else if (block.getType() == HitResult.Type.BLOCK && level.getBlockEntity(block.getBlockPos()) instanceof Container) t.chest = block.getBlockPos();
        else {
            player.displayClientMessage(Component.translatable("rangi.fetch.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        TRIPS.put(player.getUUID(), t);
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.8F, 1.5F);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Trip t = TRIPS.get(player.getUUID());
        if (t == null) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (!player.isAlive() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            gone(player);
            return;
        }
        t.root = t.root.lerp(shoulder(player), 0.3);
        Vec3 home = player.getEyePosition().add(player.getLookAngle().multiply(1, 0, 1).normalize().scale(2.5));
        if (t.fading >= 0) {
            t.goal = t.root;
            if (now - t.fading > GROW) {
                gone(player);
                return;
            }
        } else if (!t.back) {
            // out to it
            if (--t.timer <= 0) t.back = true;
            if (t.chest != null) {
                t.goal = Vec3.atCenterOf(t.chest).add(0, 0.6, 0);
                if (t.tip.distanceTo(t.goal) < 1.5) {
                    empty(level, player, t);
                    t.back = true;
                }
            } else {
                Entity e = level.getEntity(t.targetId);
                if (e == null || !e.isAlive()) t.back = true;
                else {
                    t.goal = e.getBoundingBox().getCenter();
                    if (t.tip.distanceTo(t.goal) < 1.5 + e.getBbWidth()) {
                        t.carried = e;
                        t.back = true;
                        level.playSound(null, e.blockPosition(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.PLAYERS, 0.8F, 1.2F);
                    }
                }
            }
        } else {
            // and back with it
            t.goal = home;
            if (t.tip.distanceTo(home) < 1.0) {
                bring(player, t);
                t.fading = now;
            }
        }
        double speed = t.back ? SPEED * 0.8 : SPEED;
        Vec3 to = t.goal.subtract(t.tip);
        double d = to.length();
        t.tip = d <= speed ? t.goal : t.tip.add(to.scale(speed / d));
        Entity c = t.carried;
        if (c != null && c.isAlive() && t.fading < 0) {
            Vec3 at = t.tip.subtract(0, c.getBbHeight() * 0.5, 0);
            c.teleportTo(at.x, at.y, at.z);
            c.setDeltaMovement(Vec3.ZERO);
            c.fallDistance = 0;
            c.hurtMarked = true;
            Restless.put(c, at);
        }
        sync(player, t, now);
    }

    /** What a chest holds, all of it, taken out and brought to its owner. */
    private static void empty(ServerLevel level, ServerPlayer player, Trip t) {
        if (!level.mayInteract(player, t.chest) || !LimboProtection.allowed(level, t.chest, player)) return;
        if (!(level.getBlockEntity(t.chest) instanceof Container c)) return;
        List<ItemStack> taken = new ArrayList<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.removeItemNoUpdate(i);
            if (!s.isEmpty()) taken.add(s);
        }
        c.setChanged();
        for (ItemStack s : taken) {
            ItemEntity item = new ItemEntity(level, t.tip.x, t.tip.y, t.tip.z, s);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        level.playSound(null, t.chest, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 1.0F, 0.8F);
        player.displayClientMessage(Component.translatable("rangi.fetch.emptied", taken.size()).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** Back: an item or experience into its owner's hands, a creature set down before them. */
    private static void bring(ServerPlayer player, Trip t) {
        Entity e = t.carried;
        t.carried = null;
        if (e == null || !e.isAlive()) return;
        if (e instanceof ItemEntity item) {
            item.setNoPickUpDelay();
            item.playerTouch(player);
        } else if (e instanceof ExperienceOrb orb) {
            orb.playerTouch(player);
        } else {
            Vec3 at = player.position().add(player.getLookAngle().multiply(1, 0, 1).normalize().scale(2 + e.getBbWidth()));
            e.teleportTo(at.x, player.getY(), at.z);
            e.setDeltaMovement(Vec3.ZERO);
            e.fallDistance = 0;
        }
    }

    private static Vec3 shoulder(ServerPlayer player) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        return player.position().add(0, 3.8, 0).subtract(fwd.scale(2.2)).add(right.scale(1.8));
    }

    private static void sync(ServerPlayer player, Trip t, long now) {
        float grow = (float) (t.fading >= 0 ? Mth.clamp(1 - (now - t.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - t.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        float[] arm = new float[Legion.STRIDE];
        arm[0] = (float) (t.root.x - anchor.x);
        arm[1] = (float) (t.root.y - anchor.y);
        arm[2] = (float) (t.root.z - anchor.z);
        arm[3] = (float) (t.tip.x - anchor.x);
        arm[4] = (float) (t.tip.y - anchor.y);
        arm[5] = (float) (t.tip.z - anchor.z);
        boolean holds = t.carried != null && t.carried.isAlive() && t.fading < 0;
        arm[6] = (holds ? Legion.Grip.HOLD : t.back ? Legion.Grip.FIST : Legion.Grip.REACH).ordinal();
        // (a creature carried is drawn in the hand; an item or an orb only follows it)
        int captive = holds && t.carried instanceof LivingEntity ? t.carried.getId() : -1;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arm, new int[]{captive}));
    }

    private static void gone(ServerPlayer player) {
        if (TRIPS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        TRIPS.remove(event.getEntity().getUUID());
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
