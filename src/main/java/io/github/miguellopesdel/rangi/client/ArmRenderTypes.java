package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.client.event.RegisterShadersEvent;
import java.io.IOException;

/** Shadow silhouettes composite over the world without writing into its depth buffer. */
public final class ArmRenderTypes extends RenderType {
    private static RenderType solidShadow;
    private static RenderType haloShadow;
    private static ShaderInstance shadowShader;
    private static boolean lazyShader;

    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        if (lazyShader && shadowShader != null) shadowShader.close();
        lazyShader = false;
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("manifest_shadow"),
                DefaultVertexFormat.POSITION_COLOR_NORMAL), shader -> shadowShader = shader);
    }

    public static RenderType body() {
        // A new shader may arrive with a live class replacement, before a resource reload.
        if (shadowShader == null) {
            try {
                shadowShader = new ShaderInstance(Minecraft.getInstance().getResourceManager(),
                        Rangi.id("manifest_shadow"), DefaultVertexFormat.POSITION_COLOR_NORMAL);
                lazyShader = true;
            } catch (IOException e) {
                throw new IllegalStateException("Unable to load the manifested shadow shader", e);
            }
        }
        if (solidShadow == null) solidShadow = create("rangi_manifest_shadow_attached", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.QUADS, 65536, false, false, CompositeState.builder()
                        .setShaderState(new ShaderStateShard(() -> shadowShader))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                        .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false));
        return solidShadow;
    }

    public static RenderType halo() {
        if (haloShadow == null) haloShadow = create("rangi_manifest_shadow_halo", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.QUADS, 65536, false, false, CompositeState.builder()
                        .setShaderState(new ShaderStateShard(() -> shadowShader))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                        .setDepthTestState(NO_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));
        return haloShadow;
    }

    private ArmRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size,
                           boolean crumbling, boolean sorted, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sorted, setup, clear);
    }
}
