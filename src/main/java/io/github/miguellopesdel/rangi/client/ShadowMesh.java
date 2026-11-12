package io.github.miguellopesdel.rangi.client;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/** One indexed surface upload, reused by both haze layers and the opaque shadow core. */
final class ShadowMesh {
    // UV0 carries the exact displacement of the old expanded surface, not texture coordinates.
    static final VertexFormat FORMAT = new VertexFormat(ImmutableMap.<String, VertexFormatElement>builder()
            .put("Position", DefaultVertexFormat.ELEMENT_POSITION)
            .put("Color", DefaultVertexFormat.ELEMENT_COLOR)
            .put("UV0", new VertexFormatElement(0, VertexFormatElement.Type.FLOAT, VertexFormatElement.Usage.UV, 3))
            .put("Normal", DefaultVertexFormat.ELEMENT_NORMAL)
            .put("Padding", DefaultVertexFormat.ELEMENT_PADDING).build());
    static { if (FORMAT.getVertexSize() != 32) throw new IllegalStateException("Unexpected shadow vertex layout"); }
    private static final Map<Integer, double[]> CIRCLES = new HashMap<>();
    private static ShadowMesh shared;
    private static ShaderInstance shader;
    private static boolean lazyShader;
    private ByteBuffer vertices = MemoryUtil.memAlloc(1 << 20).order(ByteOrder.nativeOrder());
    private ByteBuffer indices = MemoryUtil.memAlloc(1 << 19).order(ByteOrder.nativeOrder());
    private int vertexCount, vao, vbo, ibo, uploadedIndexCount = -1;
    private boolean indicesDirty, verticesUploaded;
    private long vertexAddress;
    private long[] indexLayouts = new long[256];
    private int[] indexOffsets = new int[256];
    private int layoutCount;
    /**
     * How many of the remembered index layouts still hold: once one is written again, those after it were
     * (or may have been) written over, whatever they say.
     */
    private int layoutsKnown;
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    // the palm's shape is the one hands have everywhere (drawn, touched, measured)
    private static final double[] PALM_SHAPE = io.github.miguellopesdel.rangi.arms.HandShape.palmShape(false);
    private static final double[] ROUND_PALM_SHAPE = io.github.miguellopesdel.rangi.arms.HandShape.palmShape(true);

    static ShadowMesh begin() {
        if (shared == null) shared = new ShadowMesh();
        shared.vertices.clear();
        shared.indices.clear();
        shared.vertexCount = 0;
        shared.layoutCount = 0;
        shared.vertexAddress = MemoryUtil.memAddress(shared.vertices, 0);
        shared.indicesDirty = false;
        shared.verticesUploaded = false;
        return shared;
    }

    static void registerShaders(RegisterShadersEvent event) throws IOException {
        if (lazyShader && shader != null) shader.close();
        lazyShader = false;
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Rangi.id("shadow_mesh"), FORMAT), s -> shader = s);
    }

    private static ShaderInstance shader() {
        if (shader == null) {
            try {
                shader = new ShaderInstance(Minecraft.getInstance().getResourceManager(), Rangi.id("shadow_mesh"), FORMAT);
                lazyShader = true;
            } catch (IOException e) {
                throw new IllegalStateException("Unable to load the shadow surface shader", e);
            }
        }
        return shader;
    }

    private static double[] circle(int sides) {
        return CIRCLES.computeIfAbsent(sides, n -> {
            double[] values = new double[n * 2];
            for (int i = 0; i < n; i++) {
                double angle = i * Math.PI * 2 / n;
                values[i * 2] = Math.cos(angle); values[i * 2 + 1] = Math.sin(angle);
            }
            return values;
        });
    }

    private void reserve(int vertexBytes, int indexBytes) {
        if (vertices.remaining() < vertexBytes)
            vertices = MemoryUtil.memRealloc(vertices, Math.max(vertices.capacity() * 2, vertices.position() + vertexBytes))
                    .order(ByteOrder.nativeOrder());
        vertexAddress = MemoryUtil.memAddress(vertices, 0);
        if (indices.remaining() < indexBytes)
            indices = MemoryUtil.memRealloc(indices, Math.max(indices.capacity() * 2, indices.position() + indexBytes))
                    .order(ByteOrder.nativeOrder());
    }

    private void vertex(double x, double y, double z, double dx, double dy, double dz,
                        double nx, double ny, double nz, float alpha) {
        long address = vertexAddress + (long) vertexCount * 32;
        MemoryUtil.memPutFloat(address, (float)x); MemoryUtil.memPutFloat(address+4, (float)y); MemoryUtil.memPutFloat(address+8, (float)z);
        int opacity = Math.max(0, Math.min(255, (int)(alpha*255)));
        MemoryUtil.memPutInt(address+12, LITTLE_ENDIAN ? 0xffffff | opacity<<24 : 0xffffff00 | opacity);
        MemoryUtil.memPutFloat(address+16, (float)dx); MemoryUtil.memPutFloat(address+20, (float)dy); MemoryUtil.memPutFloat(address+24, (float)dz);
        MemoryUtil.memPutByte(address+28, (byte)(nx*127));
        MemoryUtil.memPutByte(address+29, (byte)(ny*127));
        MemoryUtil.memPutByte(address+30, (byte)(nz*127));
        MemoryUtil.memPutByte(address+31, (byte)0);
        vertexCount++;
    }

    private void grid(int base, int rings, int sides) {
        int bytes = (rings-1)*sides*6*Integer.BYTES;
        if (layoutCount == indexLayouts.length) {
            indexLayouts = java.util.Arrays.copyOf(indexLayouts, layoutCount*2);
            indexOffsets = java.util.Arrays.copyOf(indexOffsets, layoutCount*2);
        }
        long layout = (long)base<<32 | (long)rings<<8 | sides;
        int offset = indices.position();
        if (layoutCount >= layoutsKnown || indexLayouts[layoutCount] != layout || indexOffsets[layoutCount] != offset) {
            indicesDirty = true;
            long cursor = MemoryUtil.memAddress(indices, 0) + offset;
            for (int ring=1;ring<rings;ring++) {
                int previous=base+(ring-1)*sides,current=previous+sides;
                for(int i=0;i<sides;i++) {
                    int next=(i+1)%sides;
                    MemoryUtil.memPutInt(cursor,previous+i); MemoryUtil.memPutInt(cursor+4,current+i);
                    MemoryUtil.memPutInt(cursor+8,current+next); MemoryUtil.memPutInt(cursor+12,current+next);
                    MemoryUtil.memPutInt(cursor+16,previous+next); MemoryUtil.memPutInt(cursor+20,previous+i);
                    cursor+=24;
                }
            }
            indexLayouts[layoutCount]=layout;indexOffsets[layoutCount]=offset;
            layoutsKnown=layoutCount+1;
        }
        layoutCount++;
        indices.position(offset+bytes);
        vertices.position(vertexCount*32);
    }

    void tube(ClientArms.SurfacePath tube) {
        double[] points = tube.coordinates();
        int rings = points.length / 3, sides = tube.sides();
        if (rings < 2) return;
        reserve(rings * sides * FORMAT.getVertexSize(), (rings - 1) * sides * 6 * Integer.BYTES);
        int base = vertexCount;
        double fx = points[3]-points[0], fy = points[4]-points[1], fz = points[5]-points[2];
        double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (length < 1e-12) { fx = 0; fy = 0; fz = 1; length = 1; }
        double refX = Math.abs(fy / length) < 0.9 ? 0 : 1;
        double refY = refX == 0 ? 1 : 0;
        double rx = -fz * refY, ry = fz * refX, rz = fx * refY - fy * refX;
        length = 1 / Math.sqrt(rx * rx + ry * ry + rz * rz);
        rx *= length; ry *= length; rz *= length;
        double[] circle = circle(sides);
        double expansion = tube.fine() ? 0.3 : 1;
        for (int i = 0; i < rings; i++) {
            int before = Math.max(0, i-1)*3, after = Math.min(rings-1, i+1)*3;
            double tx=points[after]-points[before], ty=points[after+1]-points[before+1], tz=points[after+2]-points[before+2];
            double t2 = tx * tx + ty * ty + tz * tz;
            if (t2 < 1e-12) { tx = fx; ty = fy; tz = fz; t2 = tx * tx + ty * ty + tz * tz; }
            length = 1 / Math.sqrt(t2); tx *= length; ty *= length; tz *= length;
            double dot = rx * tx + ry * ty + rz * tz;
            rx -= tx * dot; ry -= ty * dot; rz -= tz * dot;
            double r2 = rx * rx + ry * ry + rz * rz;
            if (r2 < 1e-10) {
                double ax = Math.abs(ty) < 0.9 ? 0 : 1, ay = ax == 0 ? 1 : 0;
                rx = -tz * ay; ry = tz * ax; rz = tx * ay - ty * ax;
                r2 = rx * rx + ry * ry + rz * rz;
            }
            length = 1 / Math.sqrt(r2); rx *= length; ry *= length; rz *= length;
            double ux = ry * tz - rz * ty, uy = rz * tx - rx * tz, uz = rx * ty - ry * tx;
            int point = i*3;
            double radius = tube.radius()[i];
            for (int k = 0; k < sides; k++) {
                double c = circle[k * 2], s = circle[k * 2 + 1];
                double nx = rx * c + ux * s, ny = ry * c + uy * s, nz = rz * c + uz * s;
                double ox = nx * radius, oy = ny * radius, oz = nz * radius;
                vertex(points[point]+ox, points[point+1]+oy, points[point+2]+oz, ox * expansion, oy * expansion, oz * expansion,
                        nx, ny, nz, tube.alpha()[i]);
            }
        }
        grid(base, rings, sides);
    }

    private static double[][] detailPalms;
    void palm(ClientArms.Palm palm) {
        final int sides = palm.rounded() ? 20 : palm.lod()==2?8:palm.lod()==1?10:14, rings = palm.rounded() ? 11 : palm.lod()==2?5:palm.lod()==1?7:9;
        reserve(rings * sides * FORMAT.getVertexSize(), (rings - 1) * sides * 6 * Integer.BYTES);
        int base = vertexCount;
        Vec3 centre = palm.centre(), x = palm.across(), y = palm.thick(), z = palm.along();
        double ix = inverseLength(x), iy = inverseLength(y), iz = inverseLength(z);
        if(detailPalms==null) detailPalms=new double[][]{PALM_SHAPE,io.github.miguellopesdel.rangi.arms.HandShape.palmShape(false,10,7),io.github.miguellopesdel.rangi.arms.HandShape.palmShape(false,8,5)};
        double[] palmShape = palm.rounded() ? ROUND_PALM_SHAPE : detailPalms[palm.lod()];
        for (int ring = 0; ring < rings; ring++) {
            for (int k = 0; k < sides; k++) {
                int shape=(ring*sides+k)*6;
                double px=palmShape[shape],py=palmShape[shape+1],pz=palmShape[shape+2];
                double cnx=palmShape[shape+3],cny=palmShape[shape+4],cnz=palmShape[shape+5];
                double ex = x.x * px + z.x * pz, ey = x.y * px + z.y * pz, ez = x.z * px + z.z * pz;
                double hx = y.x * py, hy = y.y * py, hz = y.z * py;
                // a surface's outward direction stretched with it goes the other way (the inverse of the stretch)
                double nx = x.x*ix*ix*cnx+y.x*iy*iy*cny+z.x*iz*iz*cnz;
                double ny = x.y*ix*ix*cnx+y.y*iy*iy*cny+z.y*iz*iz*cnz;
                double nz = x.z*ix*ix*cnx+y.z*iy*iy*cny+z.z*iz*iz*cnz;
                double length = 1 / Math.sqrt(nx * nx + ny * ny + nz * nz);
                vertex(centre.x + ex + hx, centre.y + ey + hy, centre.z + ez + hz,
                        ex * 0.3 + hx * 0.15, ey * 0.3 + hy * 0.15, ez * 0.3 + hz * 0.15,
                        nx * length, ny * length, nz * length, palm.alpha());
            }
        }
        grid(base, rings, sides);
    }

    private static double inverseLength(Vec3 p) {
        return 1 / Math.max(1e-15, Math.sqrt(p.x * p.x + p.y * p.y + p.z * p.z));
    }


    void draw(Matrix4f modelView, Matrix4f projection) {
        if (vertexCount == 0) return;
        ShaderInstance program = shader();
        ShaderInstance previous = RenderSystem.getShader();
        BufferUploader.invalidate();
        if (vao == 0) {
            vao = GL30.glGenVertexArrays(); vbo = GL15.glGenBuffers(); ibo = GL15.glGenBuffers();
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            FORMAT.setupBufferState();
        } else GL30.glBindVertexArray(vao);
        try {
            int count = verticesUploaded ? uploadedIndexCount : indices.position() / Integer.BYTES;
            if (!verticesUploaded) {
                vertices.flip();
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertices, GL15.GL_STREAM_DRAW);
                verticesUploaded = true;
            }
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, ibo);
            if (count != uploadedIndexCount || indicesDirty) {
                indices.flip();
                GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STATIC_DRAW);
                uploadedIndexCount = count;
                indicesDirty = false;
            }
            program.MODEL_VIEW_MATRIX.set(modelView);
            program.PROJECTION_MATRIX.set(projection);
            program.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
            for (int pass = 0; pass < 3; pass++) {
                boolean core = pass == 2;
                // a faint dark haze round the shadow (kept light: with the edges lit, more reads as a black outline)
                program.safeGetUniform("Widen").set(core ? 1F : pass == 0 ? 1.5F : 1.2F);
                program.safeGetUniform("Fade").set(core ? 1F : pass == 0 ? 0.05F : 0.12F);
                program.safeGetUniform("Core").set(core ? 1F : 0F);
                RenderSystem.depthMask(core);
                program.apply();
                GL11.glDrawElements(GL11.GL_TRIANGLES, count, GL11.GL_UNSIGNED_INT, 0L);
            }
        } finally {
            program.clear();
            GL30.glBindVertexArray(0);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            BufferUploader.invalidate();
            if (previous != null) RenderSystem.setShader(() -> previous);
        }
    }
}
