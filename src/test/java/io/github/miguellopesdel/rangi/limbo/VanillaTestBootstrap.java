package io.github.miguellopesdel.rangi.limbo;

/**
 * Unit tests need the game's registries only (any test touching them, in any package, starts
 * here first). Forge network/event transformation is verified in GameTests.
 */
public final class VanillaTestBootstrap {
    private static boolean initialized;
    public static synchronized void initialize() {
        if(initialized)return;
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            var flag=net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");flag.setAccessible(true);flag.setBoolean(null,true);
            net.minecraft.core.registries.BuiltInRegistries.bootStrap();initialized=true;
        }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
}
