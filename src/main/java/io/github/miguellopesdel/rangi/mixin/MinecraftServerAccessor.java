package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.Executor;

/** What a world made while the server runs needs from the server, the same as its first worlds. */
@Mixin(MinecraftServer.class)
public interface MinecraftServerAccessor {
    @Accessor("executor")
    Executor rangi$executor();

    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess rangi$storageSource();
}
