package io.github.miguellopesdel.rangi.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The world's list of what ticks, read by the keep (see keep.Keep#adjust). */
@Mixin(EntityTickList.class)
public interface EntityTickListAccessor {
    @Accessor("active")
    Int2ObjectMap<Entity> rangi$active();

    @Accessor("passive")
    Int2ObjectMap<Entity> rangi$passive();
}
