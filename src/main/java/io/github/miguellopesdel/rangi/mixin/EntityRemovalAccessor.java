package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An entity's removal and its way out of the world, to finish a removal as the game's own setRemoved does. */
@Mixin(Entity.class)
public interface EntityRemovalAccessor {
    @Accessor("removalReason")
    Entity.RemovalReason rangi$removalReason();

    @Accessor("removalReason")
    void rangi$setRemovalReason(Entity.RemovalReason reason);

    @Accessor("levelCallback")
    EntityInLevelCallback rangi$levelCallback();
}
