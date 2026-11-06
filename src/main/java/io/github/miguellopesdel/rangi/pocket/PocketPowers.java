package io.github.miguellopesdel.rangi.pocket;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.IItemHandler;

/**
 * The pocket's variants: open it (as always), draw the things lying around into it, empty a
 * container into it, or throw what it holds.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class PocketPowers {
    public static final int OPEN = 0, VACUUM = 1, EMPTY_CHEST = 2, THROW = 3, VARIANTS = 4;
    private static final String[] NAMES = {"open", "vacuum", "empty_chest", "throw"};
    /** How far the vacuum reaches, and the most it throws at once. */
    public static final double VACUUM_RADIUS = 8.0;
    private static final int VOLLEY = 8;
    private static final String VACUUM_ON = "rangi:pocket_vacuum";

    private PocketPowers() {
    }

    public static String name(int variant) {
        return NAMES[Math.floorMod(variant, VARIANTS)];
    }

    public static int mode(Player player) {
        return Math.floorMod(RangiPowers.mode(player, RangiAbility.POCKET), VARIANTS);
    }

    public static void cycleMode(ServerPlayer player) {
        int next = (mode(player) + 1) % VARIANTS;
        RangiPowers.setMode(player, RangiAbility.POCKET, next);
        player.displayClientMessage(Component.translatable("rangi.message.pocket_mode",
                Component.translatable("rangi.pocket_mode." + name(next))).withStyle(ChatFormatting.BLUE), true);
    }

    /** V. */
    public static void use(ServerPlayer player) {
        switch (mode(player)) {
            case VACUUM -> toggleVacuum(player);
            case EMPTY_CHEST -> emptyAimed(player);
            case THROW -> throwFrom(player);
            default -> Pocket.open(player);
        }
    }

    private static PocketStorage storage(ServerPlayer player) {
        return PocketData.of(player.server, player.getUUID());
    }

    // ------------------------------------------------------------------ vacuum

    public static boolean vacuum(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getBoolean(VACUUM_ON);
    }

    static void setVacuum(Player player, boolean on) {
        CompoundTag kept = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        kept.putBoolean(VACUUM_ON, on);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, kept);
    }

    static void toggleVacuum(ServerPlayer player) {
        boolean on = !vacuum(player);
        setVacuum(player, on);
        player.displayClientMessage(Component.translatable(on ? "rangi.message.pocket_vacuum_on" : "rangi.message.pocket_vacuum_off")
                .withStyle(on ? ChatFormatting.BLUE : ChatFormatting.GRAY), true);
        if (on) {
            sweep(player);
        }
    }

    /** Draws every item lying around (not just thrown: those wait their pickup delay) into the pocket. Returns how many. */
    public static long sweep(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        PocketStorage storage = storage(player);
        long taken = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(VACUUM_RADIUS),
                i -> i.isAlive() && !i.hasPickUpDelay())) {
            ItemStack stack = item.getItem();
            long in = storage.insert(stack, stack.getCount());
            if (in <= 0) {
                continue;
            }
            taken += in;
            Vec3 at = item.position();
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 0.2, at.z, 4, 0.1, 0.1, 0.1, 0.05);
            if (in >= stack.getCount()) {
                item.discard();
            } else {
                stack.shrink((int) in);
                item.setItem(stack);
            }
        }
        if (taken > 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 0.6F);
        }
        return taken;
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player && player.tickCount % 4 == 0
                && vacuum(player)) {
            if (!RangiPowers.can(player, RangiAbility.POCKET)) {
                setVacuum(player, false); // it goes with the power
                return;
            }
            sweep(player);
        }
    }

    // ------------------------------------------------------------------ emptying a container

    static void emptyAimed(ServerPlayer player) {
        BlockHitResult hit = Targeting.block(player, 5.0);
        if (hit == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        long moved = empty(player, hit.getBlockPos());
        player.displayClientMessage(Component.translatable(moved < 0 ? "rangi.message.pocket_not_container" : "rangi.message.pocket_emptied", Math.max(0, moved))
                .withStyle(moved < 0 ? ChatFormatting.GRAY : ChatFormatting.BLUE), true);
    }

    /** Moves everything a container holds into the pocket. Returns how many items, or -1 when it holds none. */
    public static long empty(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, player) || !level.mayInteract(player, pos)) {
            return -1;
        }
        IItemHandler items = be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).orElse(null);
        if (items == null) {
            return -1;
        }
        PocketStorage storage = storage(player);
        long moved = 0;
        for (int slot = 0; slot < items.getSlots(); slot++) {
            ItemStack inSlot = items.getStackInSlot(slot);
            if (inSlot.isEmpty()) {
                continue;
            }
            ItemStack out = items.extractItem(slot, inSlot.getCount(), false);
            long in = storage.insert(out, out.getCount());
            moved += in;
            if (in < out.getCount()) {
                items.insertItem(slot, out.copyWithCount((int) (out.getCount() - in)), false); // no room: back it goes
            }
        }
        be.setChanged();
        if (moved > 0) {
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 20, 0.3, 0.3, 0.3, 0.1);
            level.playSound(null, pos, SoundEvents.ENDER_CHEST_CLOSE, SoundSource.PLAYERS, 0.8F, 1.4F);
        }
        return moved;
    }

    // ------------------------------------------------------------------ throwing

    /** The kind thrown: the one in your hand, or (empty-handed) the one the pocket holds most of. */
    static PocketStorage.Entry chosen(ServerPlayer player, PocketStorage storage) {
        ItemStack hand = player.getMainHandItem();
        PocketStorage.Entry best = null;
        for (PocketStorage.Entry e : storage.entries()) {
            if (!hand.isEmpty()) {
                if (ItemStack.isSameItemSameTags(hand, e.proto)) {
                    return e;
                }
            } else if (best == null || e.count > best.count) {
                best = e;
            }
        }
        return best;
    }

    /** Throws from the pocket. Returns how many it threw. */
    public static int throwFrom(ServerPlayer player) {
        PocketStorage storage = storage(player);
        PocketStorage.Entry entry = chosen(player, storage);
        if (entry == null) {
            player.displayClientMessage(Component.translatable("rangi.message.pocket_nothing").withStyle(ChatFormatting.GRAY), true);
            return 0;
        }
        ServerLevel level = player.serverLevel();
        ItemStack kind = entry.proto;
        boolean projectile = kind.is(Items.ARROW) || kind.is(Items.SPECTRAL_ARROW) || kind.is(Items.SNOWBALL) || kind.is(Items.EGG)
                || kind.is(Items.FIRE_CHARGE) || kind.is(Items.TNT);
        ItemStack taken = storage.extract(entry.id, projectile ? VOLLEY : kind.getMaxStackSize());
        int n = taken.getCount();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        for (int i = 0; i < (projectile ? n : 1); i++) {
            float spread = projectile && n > 1 ? 6.0F : 0.0F;
            Entity shot = projectile(level, player, kind);
            if (shot == null) {
                // anything else: tossed out of the rift, hard
                ItemEntity item = new ItemEntity(level, eye.x, eye.y - 0.2, eye.z, taken.copy());
                item.setDeltaMovement(look.scale(1.4));
                item.setPickUpDelay(40);
                level.addFreshEntity(item);
                break;
            }
            shot.setPos(eye.x, eye.y - 0.1, eye.z);
            if (shot instanceof net.minecraft.world.entity.projectile.Projectile p) {
                p.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 3.0F, spread);
            } else {
                shot.setDeltaMovement(look.add(level.random.nextGaussian() * 0.05, level.random.nextGaussian() * 0.05, level.random.nextGaussian() * 0.05).scale(1.2));
            }
            level.addFreshEntity(shot);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_EYE_LAUNCH, SoundSource.PLAYERS, 1.0F, 1.2F);
        return n;
    }

    /** What a kind becomes when thrown out of the pocket (null: an item, simply tossed). */
    private static Entity projectile(ServerLevel level, ServerPlayer player, ItemStack kind) {
        if (kind.is(Items.ARROW)) {
            Arrow arrow = new Arrow(level, player);
            arrow.pickup = AbstractArrow.Pickup.ALLOWED;
            return arrow;
        }
        if (kind.is(Items.SPECTRAL_ARROW)) {
            SpectralArrow arrow = new SpectralArrow(level, player);
            arrow.pickup = AbstractArrow.Pickup.ALLOWED;
            return arrow;
        }
        if (kind.is(Items.SNOWBALL)) {
            return new Snowball(level, player);
        }
        if (kind.is(Items.EGG)) {
            return new ThrownEgg(level, player);
        }
        if (kind.is(Items.FIRE_CHARGE)) {
            Vec3 look = player.getLookAngle();
            return new SmallFireball(level, player, look.x, look.y, look.z);
        }
        if (kind.is(Items.TNT)) {
            PrimedTnt tnt = new PrimedTnt(level, player.getX(), player.getEyeY(), player.getZ(), player);
            tnt.setFuse(40);
            return tnt;
        }
        return null;
    }
}
