package io.github.miguellopesdel.rangi.registry;

import com.mojang.serialization.Codec;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.limbo.LimboChunkGenerator;
import io.github.miguellopesdel.rangi.worldheart.WorldHeartGenerator;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.registries.DeferredRegister;

public final class ModWorldgen {
    public static final DeferredRegister<Codec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, Rangi.MOD_ID);

    static {
        CHUNK_GENERATORS.register("world_heart", () -> WorldHeartGenerator.CODEC);
        CHUNK_GENERATORS.register("limbo", () -> LimboChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("beyond", () -> io.github.miguellopesdel.rangi.beyond.BeyondChunkGenerator.CODEC);
        CHUNK_GENERATORS.register("beyond_realm", () -> io.github.miguellopesdel.rangi.beyond.BeyondRealmGenerator.CODEC);
    }

    /** The Limbo dimension (data/rangi/dimension/limbo.json). */
    public static final ResourceKey<Level> LIMBO = ResourceKey.create(Registries.DIMENSION, Rangi.id("limbo"));

    private ModWorldgen() {
    }
}
