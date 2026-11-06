package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, Rangi.MOD_ID);

    public static final RegistryObject<SimpleParticleType> GREEN_FLAME =
            PARTICLES.register("green_flame", () -> new SimpleParticleType(true));
    public static final RegistryObject<SimpleParticleType> GREEN_EMBER =
            PARTICLES.register("green_ember", () -> new SimpleParticleType(true));

    private ModParticles() {
    }
}
