package io.github.miguellopesdel.rangi.shrine;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * A shard of a black soul, left by a black-hearted creature. It still yearns for its heart:
 * used, it draws a trail toward the nearest shrine and tells how far it lies.
 */
public final class BlackSoulFragmentItem extends Item {
    private static final Vector3f PURPLE = new Vector3f(0.55F, 0.1F, 0.9F);

    public BlackSoulFragmentItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
            point(server, sp);
            player.getCooldowns().addCooldown(this, 40);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    private static void point(ServerLevel level, ServerPlayer player) {
        var target = Shrines.nearest(level, player.blockPosition());
        if (target.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.fragment_silent").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockPos shrine = target.get();
        Vec3 eye = player.getEyePosition();
        Vec3 dir = new Vec3(shrine.getX() + 0.5 - eye.x, 0, shrine.getZ() + 0.5 - eye.z);
        double distance = dir.length();
        dir = dir.normalize();
        // a trail of the soul's light along the way (only this player sees it)
        for (int i = 2; i < 40; i++) {
            Vec3 p = eye.add(dir.scale(i * 0.35)).add(0, -0.3 + Math.sin(i * 0.4) * 0.08, 0);
            level.sendParticles(player, new DustParticleOptions(PURPLE, 0.9F), true, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.8F, 1.3F);
        player.displayClientMessage(Component.translatable("rangi.message.fragment_points",
                Math.round(distance / 10) * 10, Component.translatable("rangi.direction." + direction(dir))).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** Eight compass points: 0 = north, clockwise. */
    static int direction(Vec3 dir) {
        double angle = Math.toDegrees(Math.atan2(dir.x, -dir.z)); // 0 = north (-z), 90 = east (+x)
        return Math.floorMod((int) Math.round(angle / 45.0), 8);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.rangi.black_soul_fragment.desc").withStyle(ChatFormatting.DARK_PURPLE));
    }
}
