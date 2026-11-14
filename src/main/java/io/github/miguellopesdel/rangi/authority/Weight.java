package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Authority over Weight. Weight is applied through attributes (Forge's entity gravity among
 * them), which are saved on the entity and synced, so a player's own client predicts it exactly.
 * Weight never touches health or armour.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Weight {
    public static final int HEAVY = 0, LIGHT = 1, SELF = 2, RESET = 3, MODES = 4;
    public static final float HEAVY_FACTOR = 8.0F, LIGHT_FACTOR = 0.05F, SELF_FACTOR = 0.12F;
    private static final double RANGE = 64.0;
    private static final UUID GRAVITY_ID = UUID.fromString("2f4c8e1a-6b0d-4f7e-9a51-3c7d2e90b104");
    private static final UUID SPEED_ID = UUID.fromString("2f4c8e1a-6b0d-4f7e-9a51-3c7d2e90b105");
    private static final UUID KNOCKBACK_ID = UUID.fromString("2f4c8e1a-6b0d-4f7e-9a51-3c7d2e90b106");
    /** Blocks made heavy (sinking) or light (rising), by entity. */
    private static final Map<FallingBlockEntity, Float> BLOCKS = new WeakHashMap<>();

    private Weight() {
    }

    /** The weight factor an entity carries (1 = untouched), read from its gravity modifier. */
    public static float factor(LivingEntity e) {
        AttributeInstance g = e.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        AttributeModifier m = g == null ? null : g.getModifier(GRAVITY_ID);
        return m == null ? 1.0F : (float) (1.0 + m.getAmount());
    }

    public static void set(LivingEntity e, float factor) {
        replace(e, ForgeMod.ENTITY_GRAVITY.get(), GRAVITY_ID, factor == 1.0F ? 0 : factor - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL);
        boolean heavy = factor > 1.0F;
        replace(e, Attributes.MOVEMENT_SPEED, SPEED_ID, heavy ? -0.6 : 0, AttributeModifier.Operation.MULTIPLY_TOTAL);
        replace(e, Attributes.KNOCKBACK_RESISTANCE, KNOCKBACK_ID, heavy ? 1.0 : 0, AttributeModifier.Operation.ADDITION);
    }

    private static void replace(LivingEntity e, Attribute attribute, UUID id, double amount, AttributeModifier.Operation op) {
        AttributeInstance inst = e.getAttribute(attribute);
        if (inst == null) {
            return;
        }
        inst.removeModifier(id);
        if (amount != 0) {
            // Permanent: saved with the entity, so weight survives a reload.
            inst.addPermanentModifier(new AttributeModifier(id, "rangi weight", amount, op));
        }
    }

    // ------------------------------------------------------------------ casting

    public static void cycleMode(ServerPlayer player) {
        int mode = (RangiPowers.mode(player, RangiAbility.WEIGHT) + 1) % MODES;
        RangiPowers.setMode(player, RangiAbility.WEIGHT, mode);
        player.displayClientMessage(Component.translatable("rangi.message.weight_mode",
                Component.translatable("rangi.weight_mode." + mode)).withStyle(ChatFormatting.GOLD), true);
    }

    /** V: weigh what you aim at (a creature, else a block), or yourself in "self" mode. */
    public static void use(ServerPlayer player) {
        int mode = RangiPowers.mode(player, RangiAbility.WEIGHT);
        if (mode == SELF) {
            boolean light = factor(player) < 1.0F;
            set(player, light ? 1.0F : SELF_FACTOR);
            player.displayClientMessage(Component.translatable(light ? "rangi.message.weight_self_off" : "rangi.message.weight_self_on")
                    .withStyle(ChatFormatting.GOLD), true);
            return;
        }
        float factor = mode == HEAVY ? HEAVY_FACTOR : mode == LIGHT ? LIGHT_FACTOR : 1.0F;
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target != null) {
            set(target, factor);
            player.serverLevel().playSound(null, target.getX(), target.getY(), target.getZ(),
                    mode == HEAVY ? SoundEvents.ANVIL_LAND : SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, mode == HEAVY ? 0.5F : 1.6F);
            player.displayClientMessage(Component.translatable("rangi.message.weight_set", target.getDisplayName(),
                    Component.translatable("rangi.weight_mode." + mode)).withStyle(ChatFormatting.GOLD), true);
            return;
        }
        BlockHitResult hit = Targeting.block(player, RANGE);
        if (hit != null && mode != RESET) {
            weighBlock(player, hit.getBlockPos(), mode == HEAVY ? HEAVY_FACTOR : LIGHT_FACTOR);
        }
    }

    /** A block made heavy sinks through the ground; made light, it floats up. */
    private static void weighBlock(ServerPlayer player, BlockPos pos, float factor) {
        ServerLevel level = player.serverLevel();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0
                || net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.level.BlockEvent.BreakEvent(level, pos, state, player))) {
            return;
        }
        FallingBlockEntity falling = FallingBlockEntity.fall(level, pos, state);
        falling.dropItem = false;
        if (factor < 1.0F) {
            falling.setNoGravity(true);
            falling.setDeltaMovement(0, 0.06, 0);
        }
        BLOCKS.put(falling, factor);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (var entry : Map.copyOf(BLOCKS).entrySet()) {
            FallingBlockEntity b = entry.getKey();
            if (b.isRemoved()) {
                BLOCKS.remove(b);
                continue;
            }
            if (b.level() != level) continue; // (another world's: dealt with when that world ticks)
            if (entry.getValue() < 1.0F) {
                b.time = 1; // never times out into an item while it floats
                b.setDeltaMovement(0, 0.06, 0);
                if (b.getY() > level.getMaxBuildHeight() + 16) {
                    b.discard();
                }
            } else if (b.onGround() || b.getDeltaMovement().y > -0.05) {
                // so heavy the ground gives way beneath it
                BlockPos below = b.blockPosition().below();
                BlockState s = level.getBlockState(below);
                if (b.getY() < level.getMinBuildHeight() + 2 || s.getDestroySpeed(level, below) < 0 || s.hasBlockEntity()) {
                    BLOCKS.remove(b);
                } else {
                    level.destroyBlock(below, false);
                    b.setDeltaMovement(0, -0.5, 0);
                }
            }
        }
        // Heavy creatures standing on the ground sink into it.
        if (level.getGameTime() % 15 == 0) {
            for (var any : level.getAllEntities()) {
                if (!(any instanceof LivingEntity e) || !heavyOnGround(e)) {
                    continue;
                }
                BlockPos below = e.blockPosition().below();
                BlockState s = level.getBlockState(below);
                if (!s.isAir() && !s.hasBlockEntity() && s.getDestroySpeed(level, below) >= 0 && s.getDestroySpeed(level, below) < 50) {
                    level.destroyBlock(below, false, e);
                }
            }
        }
    }

    private static boolean heavyOnGround(LivingEntity e) {
        return e.onGround() && factor(e) > 1.5F;
    }

    // ------------------------------------------------------------------ physics

    /** Light bodies fly from any impact; heavy ones barely move. */
    @SubscribeEvent
    public static void onKnockback(LivingKnockBackEvent event) {
        float w = factor(event.getEntity());
        if (w != 1.0F) {
            event.setStrength((float) Math.min(40.0, event.getStrength() / w));
        }
    }

    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        float w = factor(event.getEntity());
        if (w < 1.0F) {
            event.setDamageMultiplier(event.getDamageMultiplier() * w);
        } else if (w > 1.0F) {
            event.setDamageMultiplier(event.getDamageMultiplier() * Math.min(4.0F, w * 0.5F));
        }
    }

    /** A light body jumps far: runs on both sides, so the player's own jump is predicted. */
    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        LivingEntity e = event.getEntity();
        float w = factor(e);
        if (w < 1.0F) {
            Vec3 m = e.getDeltaMovement();
            double boost = Math.min(3.0, 1.0 / Math.sqrt(w));
            e.setDeltaMovement(m.x * Math.min(3.0, boost), m.y * boost, m.z * Math.min(3.0, boost));
        } else if (w > 1.0F) {
            Vec3 m = e.getDeltaMovement();
            e.setDeltaMovement(m.x, m.y * 0.5, m.z);
        }
    }
}
