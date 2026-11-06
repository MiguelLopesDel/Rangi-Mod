package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.RegisterShadersEvent;

import java.io.IOException;

/** Rangi's own shaders (assets/rangi/shaders/core): the petrifying ray, stone, and the law domes. */
public final class PetrifyRenderTypes extends RenderType {
    public static final ResourceLocation STONE = Rangi.id("textures/entity/petrified_stone.png");
    private static ShaderInstance beamShader;
    private static ShaderInstance stoneShader;
    private static ShaderInstance domeShader;
    private static ShaderInstance holeShader;
    private static ShaderInstance lensShader;

    public static ShaderInstance lensShader() {
        return lensShader;
    }

    /** The black hole billboard: alpha-blended, so its shadow is truly black. */
    public static final RenderType BLACK_HOLE = create("rangi_black_hole", DefaultVertexFormat.POSITION_COLOR_TEX,
            VertexFormat.Mode.QUADS, 256, false, true,
            CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> holeShader))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    /** The Domain of Laws bubble: additive, seen from inside and out, never hides what is behind. */
    public static final RenderType LAW_DOME = create("rangi_law_dome", DefaultVertexFormat.POSITION_COLOR_TEX,
            VertexFormat.Mode.QUADS, 1 << 18, false, false,
            CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> domeShader))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    /** Additive, camera-facing ribbons: POSITION_COLOR_TEX, uv = (blocks along, -1..1 across). */
    public static final RenderType BEAM = create("rangi_petrify_beam", DefaultVertexFormat.POSITION_COLOR_TEX,
            VertexFormat.Mode.QUADS, 1024, false, true,
            CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> beamShader))
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    /** The stone layer, drawn over the body's own geometry (equal depth) with coverage in alpha. */
    public static final RenderType PETRIFIED = create("rangi_petrified", DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS, 256, true, true,
            CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> stoneShader))
                    .setTextureState(new TextureStateShard(STONE, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    private PetrifyRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                               boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, bufferSize, crumbling, sort, setup, clear);
    }

    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("petrify_beam"),
                DefaultVertexFormat.POSITION_COLOR_TEX), s -> beamShader = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("petrified"),
                DefaultVertexFormat.NEW_ENTITY), s -> stoneShader = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("law_dome"),
                DefaultVertexFormat.POSITION_COLOR_TEX), s -> domeShader = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("black_hole"),
                DefaultVertexFormat.POSITION_COLOR_TEX), s -> holeShader = s);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("black_hole_lens"),
                DefaultVertexFormat.POSITION_TEX), s -> lensShader = s);
    }
}
