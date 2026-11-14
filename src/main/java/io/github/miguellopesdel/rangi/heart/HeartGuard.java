package io.github.miguellopesdel.rangi.heart;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * The heart's protection below the attack event. Some mods hurt players without it: a boss
 * attack may lower health with setHealth and then call die() itself.
 * Any health loss that does not come through actuallyHurt (which only runs after the attack
 * event, where the heart already had its say) is treated as damage the heart must take.
 */
public final class HeartGuard {
    /** actuallyHurt depth and absolute-damage depth, per thread. */
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[2]);

    private HeartGuard() {
    }

    public static boolean hasHeart(ServerPlayer player) {
        return io.github.miguellopesdel.rangi.ability.RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.HEART);
    }

    public static void enterHurt() {
        DEPTH.get()[0]++;
    }

    public static void exitHurt() {
        int[] d = DEPTH.get();
        if (d[0] > 0) {
            d[0]--;
        }
    }

    /** A player made anew taking the old one's state: its health set then is not damage (the same as within a hurt). */
    public static void enterRestore() {
        enterHurt();
    }

    public static void exitRestore() {
        exitHurt();
    }

    /** Runs Rangi's own absolute damage (the Cosmic Eye), which no protection may stop. */
    public static void absolute(Runnable action) {
        int[] d = DEPTH.get();
        d[1]++;
        try {
            action.run();
        } finally {
            d[1]--;
        }
    }

    public static boolean inAbsolute() {
        return DEPTH.get()[1] > 0;
    }

    /** setHealth hook: true when the heart took this loss instead and the write must not happen. */
    public static boolean intercept(LivingEntity entity, float health) {
        if (!(entity instanceof ServerPlayer player) || entity.level().isClientSide()) {
            return false;
        }
        if (player.connection == null) {
            return false; // still being loaded: its saved health being restored is not damage
        }
        int[] d = DEPTH.get();
        if (d[0] > 0 || d[1] > 0 || player.isDeadOrDying()) {
            return false;
        }
        // Only a real loss: clamping down to a lowered max health is not damage.
        float amount = Math.min(player.getHealth(), player.getMaxHealth()) - health;
        // (the arms first: shut about them, or a hand in the way of the blow it came with)
        if ((amount > 0.0F || !Float.isFinite(health)) && io.github.miguellopesdel.rangi.arms.LastBlow.keptOff(player, Float.isFinite(amount) ? amount : Float.MAX_VALUE)) {
            return true;
        }
        if (amount > 0.0F && io.github.miguellopesdel.rangi.law.LawEvents.healsInstead(player, amount)) {
            return true; // a Domain of Laws turns the loss into healing
        }
        if (!(amount > 0.0F) || !Float.isFinite(health)) {
            return !Float.isFinite(health) && HeartEvents.absorbDirect(player, player.getHealth());
        }
        return HeartEvents.absorbDirect(player, amount);
    }
}
