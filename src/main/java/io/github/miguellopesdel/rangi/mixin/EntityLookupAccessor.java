package io.github.miguellopesdel.rangi.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.level.entity.EntityLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

/** The world's index of entities, read by the keep (see keep.Keep#adjust). */
@Mixin(EntityLookup.class)
public interface EntityLookupAccessor {
    @Accessor("byId")
    Int2ObjectMap<?> rangi$byId();

    @Accessor("byUuid")
    Map<UUID, ?> rangi$byUuid();
}
