package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The platform, on its owner's own client (which moves them): stepping off an edge, or falling, they stop at
 * the height they were and stand there on the hand as on ground (walking, jumping off it); crouching lets them
 * down slowly. Back on real ground it forgets the height.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientPlatform {
    /** How fast crouching lets one down (blocks a tick). */
    private static final double DOWN = 0.25;
    private static double height = Double.NaN;

    private ClientPlatform() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        Player p = event.player;
        if (event.phase != TickEvent.Phase.END || !p.level().isClientSide || p != Minecraft.getInstance().player) return;
        boolean on = PostureWheelScreen.on(PostureWheelScreen.PLATFORM) && ClientAbilityState.has(RangiAbility.ARMS);
        if (!on || p.onGround() || p.getAbilities().flying || p.isInWater() || p.isInLava() || p.isPassenger() || p.isFallFlying()) {
            height = Double.NaN;
            return;
        }
        double vy = p.getDeltaMovement().y;
        if (Double.isNaN(height)) {
            if (vy > 0) return; // (going up: a jump, not a fall yet)
            height = p.getY();
        }
        if (p.isShiftKeyDown()) height -= DOWN;
        if (p.getY() <= height) {
            p.setPos(p.getX(), height, p.getZ());
            p.setDeltaMovement(p.getDeltaMovement().x, 0, p.getDeltaMovement().z);
            p.setOnGround(true);
            p.fallDistance = 0;
            ClientDomeStill.mine(p);
        }
    }
}
