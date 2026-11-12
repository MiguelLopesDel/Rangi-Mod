package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Whether a creature stands up on two legs or goes on all fours, as its own model has it: what a hand
 * takes hold of it by depends on it (round the middle, standing; across the back, lying), and its box
 * alone cannot tell a broad giant from a beast. The vanilla models say so by what they are; any other
 * (whatever draws it: its parts are fields of its model, whatever kind of part they are) by the names of
 * its limbs: arms and a left and a right leg (thigh, calf, foot) stand; hind and front legs, or four
 * numbered ones, go on all fours. Worked out once a kind of creature. Null where nothing tells.
 */
final class BodyPlan {
    private static final Map<EntityType<?>, Boolean> UPRIGHT = new HashMap<>();

    private BodyPlan() {
    }

    /** Whether it lies (goes on all fours): by its model if that tells, else by its box. */
    static boolean lying(Entity creature) {
        Boolean upright = upright(creature);
        return upright != null ? !upright : FistGrip.lies(creature.getBbWidth(), creature.getBbHeight());
    }

    static Boolean upright(Entity creature) {
        EntityType<?> type = creature.getType();
        if (UPRIGHT.containsKey(type)) return UPRIGHT.get(type);
        Boolean found = null;
        try {
            var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(creature);
            if (renderer instanceof LivingEntityRenderer<?, ?> living) found = upright(living.getModel());
        } catch (RuntimeException | LinkageError unknown) {
            // (a model that cannot be looked into: its box decides)
        }
        UPRIGHT.put(type, found);
        return found;
    }

    /** By what a model is, or else the names of its parts. */
    static Boolean upright(Object model) {
        if (model instanceof HumanoidModel<?>) return true;
        if (model instanceof QuadrupedModel<?>) return false;
        Set<String> parts = new HashSet<>();
        for (Class<?> c = model.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                String kind = t.getSimpleName();
                if (ModelPart.class.isAssignableFrom(t) || kind.contains("ModelRenderer") || kind.contains("ModelPart") || kind.contains("Bone"))
                    parts.add(f.getName().toLowerCase(Locale.ROOT));
            }
        return byNames(parts);
    }

    /** From the names of a body's parts (lower case). */
    static Boolean byNames(Set<String> parts) {
        boolean arms = false, left = false, right = false, fours = false;
        Set<Character> numbered = new HashSet<>();
        for (String n : parts) {
            boolean leg = n.contains("leg") || n.contains("thigh") || n.contains("calf") || n.contains("shin") || n.contains("foot");
            if (n.contains("arm") || n.contains("hand")) arms = true;
            if (!leg) continue;
            if (n.contains("hind") || n.contains("front") || n.contains("back") && !n.contains("backpack")) fours = true;
            if (n.contains("left")) left = true;
            if (n.contains("right")) right = true;
            char last = n.charAt(n.length() - 1);
            if (Character.isDigit(last) && n.startsWith("leg")) numbered.add(last);
        }
        if (fours || numbered.size() >= 4) return false;
        if (arms && left && right) return true;
        return null;
    }
}
