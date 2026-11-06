package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.launch.LaunchedObjectEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Left of the hotbar: selected ability and mode, plus context lines (Launch momentum, heart
 * bearers). Lines are stacked bottom-up, right-aligned, so they never overlap.
 */
public final class AbilityHud {
    private static final int LINE = 10;

    private AbilityHud() {
    }

    private record Line(Component text, int color) {
    }

    public static void render(GuiGraphics graphics, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientAbilityState.hasPower() || mc.options.hideGui || mc.screen instanceof AbilityWheelScreen) {
            return;
        }
        RangiAbility ability = ClientAbilityState.selected();
        Component mode = switch (ability) {
            case COSMIC_EYE -> ClientAbilityState.eyeMode().displayName();
            case HEART -> Component.translatable("rangi.heart_variant." + VariantWheelScreen.currentOf(ability));
            case LAUNCH -> ClientAbilityState.launchMode().displayName();
            case PETRIFY -> ClientAbilityState.petrifyMode().displayName();
            case POCKET -> Component.translatable("rangi.pocket_mode." + io.github.miguellopesdel.rangi.pocket.PocketPowers.name(ClientAbilityState.mode(ability)));
            case LAW -> ClientAbilityState.lawRule().displayName();
            case WEIGHT -> Component.translatable("rangi.weight_mode." + ClientAbilityState.mode(ability));
            case SUPREMACY -> Component.translatable("rangi.supremacy." + ClientAbilityState.mode(ability));
            case PATH -> Component.translatable(mc.player != null && ClientPath.feet(mc.player) != null ? "rangi.path.on" : "rangi.path.off");
            case DIVISION -> Component.translatable("rangi.division." + ClientAbilityState.mode(ability));
            case APPROACH -> Component.translatable("rangi.approach." + ClientAbilityState.mode(ability));
            case GERMINATION -> Component.translatable("rangi.germination." + ClientAbilityState.mode(ability));
            case REVELATION -> Component.translatable("rangi.revelation." + ClientAbilityState.mode(ability));
            case FIRMAMENT -> Component.translatable("rangi.firmament." + ClientAbilityState.mode(ability));
            case ARMS -> Component.translatable("rangi.arms." + ClientAbilityState.mode(ability));
            case BLACK_HOLE -> Component.translatable("rangi.black_hole_mode." + io.github.miguellopesdel.rangi.authority.BlackHoles.name(ClientAbilityState.mode(ability)));
            case PRISON, PASSAGE, SENTENCE, EXCLUSION, HIERARCHY, PERSISTENCE -> Component.translatable("rangi.hud." + ability.id());
            case LIMBO -> Component.translatable("rangi.hud.limbo",
                    Component.translatable("rangi.limbo_mode." + io.github.miguellopesdel.rangi.ability.LimboMode.byId(ClientAbilityState.mode(ability)).name().toLowerCase()),
                    Component.translatable(mc.level != null && mc.level.dimension() == io.github.miguellopesdel.rangi.registry.ModWorldgen.LIMBO
                            ? "rangi.limbo_state.inside" : "rangi.limbo_state.outside"));
        };
        // bottom line first
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(Component.translatable("rangi.hud.mode", mode), 0xD0D0D0));
        lines.add(new Line(Component.literal("◆ ").append(ability.displayName()), ability.color));
        var group = io.github.miguellopesdel.rangi.ability.AbilityGroup.of(ability);
        if (group.combined() && ability != RangiAbility.LAUNCH) lines.add(new Line(group.displayName(), group.color()));
        if (ability == RangiAbility.LAUNCH && mc.level != null && mc.player != null) {
            LaunchedObjectEntity body = LaunchedObjectEntity.heldBy(mc.level, mc.player);
            if (body != null) {
                lines.add(new Line(Component.translatable("rangi.hud.launch_energy",
                        String.format("%.1f", body.momentumNow()), String.format("%,.0f", body.energyNow())), RangiAbility.LAUNCH.color));
                lines.add(new Line(Component.translatable("rangi.hud.launch_held",
                        String.format("%.1f", body.heldTicks() / 20.0)), RangiAbility.LAUNCH.color));
            }
        }
        if (ability == RangiAbility.LAUNCH && ClientAbilityState.launchMode() == io.github.miguellopesdel.rangi.ability.LaunchMode.ATTACK) {
            int t = ClientStrikes.charge();
            lines.add(new Line(Component.translatable("rangi.hud.launch_energy",
                    String.format("%.1f", io.github.miguellopesdel.rangi.launch.Launch.strikeMomentum(t)),
                    String.format("%,.0f", io.github.miguellopesdel.rangi.launch.Launch.strikeEnergy(t))), RangiAbility.LAUNCH.color));
            lines.add(new Line(Component.translatable("rangi.hud.launch_frozen", String.format("%.1f", t / 20.0)), RangiAbility.LAUNCH.color));
        }
        if (ability == RangiAbility.LAUNCH && ClientAbilityState.launchMode() == io.github.miguellopesdel.rangi.ability.LaunchMode.FROZEN_AIR) {
            int c = ClientStrikes.airCharge(), t = ClientStrikes.gather();
            lines.add(new Line(Component.translatable("rangi.hud.launch_energy",
                    String.format("%.1f", io.github.miguellopesdel.rangi.launch.AirCuts.momentum(c, t)),
                    String.format("%,.0f", io.github.miguellopesdel.rangi.launch.AirCuts.energy(c, t))), RangiAbility.LAUNCH.color));
            lines.add(new Line(Component.translatable("rangi.hud.launch_air",
                    String.format("%.1f", io.github.miguellopesdel.rangi.launch.AirCuts.volume(c, t)),
                    String.format("%.3f", io.github.miguellopesdel.rangi.launch.AirCuts.mass(c, t)),
                    String.format("%.1f", io.github.miguellopesdel.rangi.launch.AirCuts.width(c, t)),
                    String.format("%.1f", io.github.miguellopesdel.rangi.launch.AirCuts.thickness(c, t))), RangiAbility.LAUNCH.color));
        }
        if (ClientAbilityState.bearers() > 0) {
            lines.add(new Line(Component.translatable("rangi.hud.hearts", ClientAbilityState.bearers(),
                    ClientAbilityState.ownedBearers()), RangiAbility.HEART.color));
        }
        int right = width / 2 - 98;
        int y = height - 20;
        for (Line line : lines) {
            graphics.drawString(mc.font, line.text(), right - mc.font.width(line.text()), y, line.color(), true);
            y -= LINE;
        }
    }
}
