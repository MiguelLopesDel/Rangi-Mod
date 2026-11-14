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

    /**
     * The arms, beyond the technique: what it is set to (how much tearing up takes, what shape digging or
     * building takes, what the hand does with what it holds); the legion's order while it stands; the postures
     * kept up; and whether the arms are seen.
     */
    private static void arms(List<Line> lines, Minecraft mc) {
        int color = RangiAbility.ARMS.color, dim = 0xA898B8;
        int technique = Math.floorMod(ClientAbilityState.mode(RangiAbility.ARMS), io.github.miguellopesdel.rangi.arms.ManifestArms.MODES);
        Component variant = switch (technique) {
            case 4 -> ClientGrasp.ownBusy()
                    ? Component.translatable("rangi.hud.arms_grasp", Component.translatable("rangi.grasp."
                            + io.github.miguellopesdel.rangi.arms.Grasp.Fate.values()[Math.floorMod(ClientGrasp.fate(), io.github.miguellopesdel.rangi.arms.Grasp.Fate.values().length)]
                            .name().toLowerCase(java.util.Locale.ROOT)), ClientGrasp.ownCount())
                    : null;
            case 7 -> Component.translatable("rangi.hud.arms_variant", Component.translatable("rangi.uproot.scope."
                    + io.github.miguellopesdel.rangi.arms.Uproot.Scope.values()[ClientUproot.scope()].name().toLowerCase(java.util.Locale.ROOT)));
            case io.github.miguellopesdel.rangi.arms.ManifestArms.EXCAVATE ->
                    Component.translatable("rangi.hud.arms_variant", io.github.miguellopesdel.rangi.arms.Excavate.name(ClientExcavate.shape()));
            case io.github.miguellopesdel.rangi.arms.ManifestArms.BUILD ->
                    Component.translatable("rangi.hud.arms_variant", io.github.miguellopesdel.rangi.arms.Build.name(ClientBuild.shape()));
            default -> null;
        };
        if (variant != null) lines.add(new Line(variant, color));
        if (ClientLegion.ownActive())
            lines.add(new Line(Component.translatable("rangi.hud.arms_legion", Component.translatable("rangi.legion."
                    + io.github.miguellopesdel.rangi.arms.Legion.Behavior.values()[ClientLegion.ownBehavior()].name().toLowerCase(java.util.Locale.ROOT))), color));
        // the postures kept up, side by side
        net.minecraft.network.chat.MutableComponent up = Component.empty();
        int n = 0;
        int[] postures = {PostureWheelScreen.PARRY, PostureWheelScreen.SHIELD, PostureWheelScreen.LIFT, PostureWheelScreen.PLATFORM, PostureWheelScreen.MAGNET};
        String[] names = {"rangi.arms.8", "rangi.posture.shield", "rangi.arms.5", "rangi.posture.platform", "rangi.posture.magnet"};
        for (int i = 0; i < postures.length; i++) {
            if (!PostureWheelScreen.on(postures[i])) continue;
            if (n++ > 0) up.append(" · ");
            up.append(Component.translatable(names[i]));
        }
        if (n > 0) lines.add(new Line(Component.translatable("rangi.hud.arms_postures", up), dim));
        boolean hidden = ClientArms.hidden(mc.player.getId());
        lines.add(new Line(Component.translatable(hidden ? "rangi.hud.arms_hidden" : "rangi.hud.arms_shown"), hidden ? 0x7A6A8A : dim));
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
        if (ability == RangiAbility.ARMS && mc.player != null) arms(lines, mc);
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
