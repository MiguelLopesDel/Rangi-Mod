package io.github.miguellopesdel.rangi.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.ManifestArms;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Tells a player whose touchpad stops while a key is held how to keep it going (and that two taps of V sweep
 * without holding): once ever, the first time they are in a world; and again, once a session, when it is seen
 * happening (V held a while to take creatures, and the view not turned at all meanwhile).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class TouchpadNotice {
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("rangi-notices.json");
    private static final String SHOWN = "touchpadShown";
    /** How long V is held, the view still, before it is taken for a touchpad that stopped (ticks). */
    private static final int STILL = 15;

    private static volatile TouchpadProbe.Result result;
    private static boolean asked, firstDone, seenThisSession;
    private static int held;
    private static float yaw, pitch;

    private TouchpadNotice() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!asked) {
            asked = true;
            Thread t = new Thread(() -> result = TouchpadProbe.probe(), "rangi-touchpad-probe");
            t.setDaemon(true);
            t.start();
        }
        Minecraft mc = Minecraft.getInstance();
        TouchpadProbe.Result r = result;
        if (mc.player == null || r == null || !r.atRisk()) return;
        if (!firstDone) {
            firstDone = true;
            if (!shownBefore()) {
                tell(mc, r, "rangi.touchpad.first");
                markShown();
            }
        }
        // seen happening: V held to take creatures, and the view not turned at all
        boolean grasping = ClientAbilityState.selected() == RangiAbility.ARMS
                && (Math.floorMod(ClientAbilityState.mode(RangiAbility.ARMS), ManifestArms.MODES) == 4 || ClientGrasp.ownBusy());
        if (!seenThisSession && grasping && RangiKeys.USE_ABILITY.isDown() && mc.screen == null) {
            if (held == 0 || mc.player.getYRot() != yaw || mc.player.getXRot() != pitch) { // (turned: counted again from here)
                held = 1;
                yaw = mc.player.getYRot();
                pitch = mc.player.getXRot();
            } else if (++held >= STILL) {
                seenThisSession = true;
                tell(mc, r, "rangi.touchpad.seen");
            }
        } else {
            held = 0;
        }
    }

    private static void tell(Minecraft mc, TouchpadProbe.Result r, String why) {
        mc.player.displayClientMessage(Component.translatable(why).withStyle(ChatFormatting.GOLD), false);
        String how = switch (r.desktop()) {
            case HYPRLAND -> "rangi.touchpad.fix.hyprland";
            case GNOME -> "rangi.touchpad.fix.gnome";
            case KDE -> "rangi.touchpad.fix.kde";
            case OTHER -> "rangi.touchpad.fix.other";
        };
        mc.player.displayClientMessage(Component.translatable(how).withStyle(ChatFormatting.GRAY), false);
        mc.player.displayClientMessage(Component.translatable("rangi.touchpad.double").withStyle(ChatFormatting.GRAY), false);
    }

    private static boolean shownBefore() {
        try {
            if (!Files.exists(FILE)) return false;
            JsonObject o = new Gson().fromJson(Files.readString(FILE), JsonObject.class);
            return o != null && o.has(SHOWN) && o.get(SHOWN).getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private static void markShown() {
        try {
            JsonObject o = Files.exists(FILE) ? new Gson().fromJson(Files.readString(FILE), JsonObject.class) : null;
            if (o == null) o = new JsonObject();
            o.addProperty(SHOWN, true);
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, new Gson().toJson(o));
        } catch (Exception e) {
            Rangi.LOGGER.warn("Notices could not be saved");
        }
    }
}
