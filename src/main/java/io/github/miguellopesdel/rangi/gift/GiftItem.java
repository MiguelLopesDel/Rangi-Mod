package io.github.miguellopesdel.rangi.gift;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** One of the odd things the hands bring now and then, each used up for what it is. */
public final class GiftItem extends Item {
    public enum Kind {
        /** A piece of cloud: one drifts down as lightly as it does. */
        CLOUD,
        /** A fallen star's shard: the dark is seen through. */
        STAR,
        /** A breeze kept in a bottle: let out, it lifts whoever opens it. */
        BREEZE,
        /** A sliver of a rainbow: luck. */
        RAINBOW,
        /** Dust from the moon: one leaps as on it. */
        MOON
    }

    private final Kind kind;

    public GiftItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return kind == Kind.STAR || kind == Kind.RAINBOW;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) {
            Vec3 at = player.position().add(0, player.getBbHeight() * 0.6, 0);
            ParticleOptions puff = ParticleTypes.CLOUD;
            SoundEvent sound = SoundEvents.AMETHYST_BLOCK_CHIME;
            switch (kind) {
                case CLOUD -> {
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20 * 120));
                    sound = SoundEvents.WOOL_PLACE;
                }
                case STAR -> {
                    player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 300));
                    puff = ParticleTypes.END_ROD;
                }
                case BREEZE -> {
                    Vec3 look = player.getLookAngle();
                    player.setDeltaMovement(player.getDeltaMovement().add(look.x * 0.8, 1.6, look.z * 0.8));
                    player.hurtMarked = true;
                    player.fallDistance = 0;
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20 * 6));
                    sound = SoundEvents.ELYTRA_FLYING;
                }
                case RAINBOW -> {
                    player.addEffect(new MobEffectInstance(MobEffects.LUCK, 20 * 1200));
                    puff = ParticleTypes.HAPPY_VILLAGER;
                }
                case MOON -> {
                    player.addEffect(new MobEffectInstance(MobEffects.JUMP, 20 * 120, 2));
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20 * 20));
                    puff = ParticleTypes.WHITE_ASH;
                    sound = SoundEvents.AMETHYST_CLUSTER_BREAK;
                }
            }
            server.sendParticles(puff, at.x, at.y, at.z, 30, 0.5, 0.6, 0.5, 0.05);
            server.playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 0.9F, 1.2F);
        }
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
            // (the bottle given back on the server only: the client would show one more for a moment)
            if (kind == Kind.BREEZE && !level.isClientSide && !player.getInventory().add(new ItemStack(Items.GLASS_BOTTLE)))
                player.drop(new ItemStack(Items.GLASS_BOTTLE), false);
        }
        player.getCooldowns().addCooldown(this, 20);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".desc").withStyle(ChatFormatting.GRAY));
    }
}
