package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public final class RangiKeys {
    private static final String CATEGORY = "key.categories.rangi";

    /** Hold to open the ability wheel, release to pick. */
    public static final KeyMapping ABILITY_WHEEL = new KeyMapping("key.rangi.ability_wheel",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY);
    /** Uses the selected ability (Cosmic Eye: open/close; Heart: place it in the target). */
    public static final KeyMapping USE_ABILITY = new KeyMapping("key.rangi.use_ability",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY);
    /** Switches the selected ability's mode. */
    public static final KeyMapping CYCLE_MODE = new KeyMapping("key.rangi.cycle_mode",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY);
    public static final KeyMapping FIRE_COSMIC_EYE = new KeyMapping("key.rangi.cosmic_eye_fire",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);

    /** The arms' postures: a tap turns the last one on or off again; held, their wheel. */
    public static final KeyMapping POSTURES = new KeyMapping("key.rangi.postures",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY);

    /** The guide: every ability explained in full (U: K is the voice's settings). */
    public static final KeyMapping GUIDE = new KeyMapping("key.rangi.guide",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, CATEGORY);

    public static final KeyMapping MANAGE_LIMBO = new KeyMapping("key.rangi.manage_limbo",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY);

    private RangiKeys() {
    }
}
