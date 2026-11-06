package io.github.miguellopesdel.rangi.ability;

import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Server-side entry points for the Cosmic Eye (keybinds and commands both land here). */
public final class CosmicEyeAbility {
    private CosmicEyeAbility() {
    }

    /** Opens the eye in the given mode; if it is already open, just switches the mode. */
    public static boolean open(ServerPlayer player, EyeMode mode) {
        if (!checkPower(player)) {
            return false;
        }
        RangiPowers.setEyeMode(player, mode);
        if (CosmicEyeEntity.activeEye(player) != null) {
            notifyMode(player, mode);
            return true;
        }
        CosmicEyeEntity.summon(player, mode);
        player.displayClientMessage(Component.translatable("rangi.message.eye_cast", mode.displayName())
                .withStyle(ChatFormatting.GREEN), true);
        return true;
    }

    public static boolean close(ServerPlayer player) {
        CosmicEyeEntity eye = CosmicEyeEntity.activeEye(player);
        if (eye == null) {
            return false;
        }
        eye.close();
        player.displayClientMessage(Component.translatable("rangi.message.eye_closed").withStyle(ChatFormatting.GRAY), true);
        return true;
    }

    /** Keybind: opens the eye in the current mode, or closes it if open. */
    public static void toggle(ServerPlayer player) {
        if (!close(player)) {
            open(player, RangiPowers.eyeMode(player));
        }
    }

    /** Keybind: in single mode, fires one beam at the creature under the crosshair. */
    public static void fire(ServerPlayer player) {
        CosmicEyeEntity eye = CosmicEyeEntity.activeEye(player);
        if (eye == null) {
            return;
        }
        if (eye.getMode() != EyeMode.SINGLE) {
            return;
        }
        CosmicEyeEntity.FireResult result = eye.fireAtCrosshair(player);
        if (result == CosmicEyeEntity.FireResult.NO_TARGET) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
        }
    }

    /** Keybind: switches between single and range (applies live to an open eye). */
    public static void cycleMode(ServerPlayer player) {
        if (!checkPower(player)) {
            return;
        }
        EyeMode mode = RangiPowers.eyeMode(player).next();
        RangiPowers.setEyeMode(player, mode);
        notifyMode(player, mode);
        io.github.miguellopesdel.rangi.heart.Hearts.sendState(player);
    }

    private static boolean checkPower(ServerPlayer player) {
        if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.COSMIC_EYE)) {
            return true;
        }
        player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
        return false;
    }

    private static void notifyMode(ServerPlayer player, EyeMode mode) {
        player.displayClientMessage(Component.translatable("rangi.message.eye_mode", mode.displayName())
                .withStyle(ChatFormatting.AQUA), true);
    }
}
