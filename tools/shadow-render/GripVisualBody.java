package io.github.miguellopesdel.rangi.client;

import org.joml.Matrix4f;
import org.lwjgl.opengl.*;
import java.nio.FloatBuffer;
import org.lwjgl.BufferUtils;

/** Coloured body proxy makes grip contact and occlusion visible in the actual shadow renderer. */
final class GripVisualBody {
    private int program, vao, count;
    Matrix4f model = new Matrix4f();
    GripVisualBody() { this(false); }
    GripVisualBody(boolean loot) {
        int vs = shader(GL20.GL_VERTEX_SHADER, "#version 150\nin vec3 Position;in vec3 Color;uniform mat4 Transform;out vec3 tint;void main(){gl_Position=Transform*vec4(Position,1);tint=Color;}");
        int fs = shader(GL20.GL_FRAGMENT_SHADER, "#version 150\nin vec3 tint;out vec4 fragColor;void main(){fragColor=vec4(tint,1);}");
        program=GL20.glCreateProgram();GL20.glAttachShader(program,vs);GL20.glAttachShader(program,fs);
        GL20.glBindAttribLocation(program,0,"Position");GL20.glBindAttribLocation(program,1,"Color");GL20.glLinkProgram(program);
        if(GL20.glGetProgrami(program,GL20.GL_LINK_STATUS)==0)throw new IllegalStateException(GL20.glGetProgramInfoLog(program));
        FloatBuffer data=BufferUtils.createFloatBuffer(36*6*8);
        if (loot) {
            box(data,-.09f,.18f,-.09f,.09f,.36f,.09f,.95f,.68f,.16f);
        } else {
        box(data,-.22f,-.42f,-.16f,.22f,.4f,.16f,.52f,.61f,.66f);
        box(data,-.21f,.4f,-.21f,.21f,.82f,.21f,.77f,.66f,.53f);
        box(data,-.3f,-.42f,-.16f,-.22f,.37f,.16f,.38f,.45f,.48f);
        box(data,.22f,-.42f,-.16f,.3f,.37f,.16f,.38f,.45f,.48f);
        box(data,-.22f,-1.05f,-.15f,-.015f,-.42f,.15f,.32f,.38f,.42f);
        box(data,.015f,-1.05f,-.15f,.22f,-.42f,.15f,.32f,.38f,.42f);
        // Eyes identify the front of the body.
        box(data,-.14f,.6f,-.222f,-.06f,.66f,-.211f,.12f,.16f,.19f);
        box(data,.06f,.6f,-.222f,.14f,.66f,-.211f,.12f,.16f,.19f);
        }
        count=data.position()/6;data.flip();vao=GL30.glGenVertexArrays();GL30.glBindVertexArray(vao);
        int vbo=GL15.glGenBuffers();GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,vbo);GL15.glBufferData(GL15.GL_ARRAY_BUFFER,data,GL15.GL_STATIC_DRAW);
        GL20.glEnableVertexAttribArray(0);GL20.glVertexAttribPointer(0,3,GL11.GL_FLOAT,false,24,0);
        GL20.glEnableVertexAttribArray(1);GL20.glVertexAttribPointer(1,3,GL11.GL_FLOAT,false,24,12);GL30.glBindVertexArray(0);
    }
    private static int shader(int type,String source){int shader=GL20.glCreateShader(type);GL20.glShaderSource(shader,source);GL20.glCompileShader(shader);if(GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS)==0)throw new IllegalStateException(GL20.glGetShaderInfoLog(shader));return shader;}
    private static void box(FloatBuffer out,float x,float y,float z,float X,float Y,float Z,float r,float g,float b){
        float[][] p={{x,y,z},{X,y,z},{X,Y,z},{x,Y,z},{x,y,Z},{X,y,Z},{X,Y,Z},{x,Y,Z}};
        int[][] faces={{0,1,2,3},{5,4,7,6},{4,0,3,7},{1,5,6,2},{3,2,6,7},{4,5,1,0}};
        int[] triangles={0,1,2,0,2,3};int face=0;
        for(int[] f:faces){float light=.7f+face++*.055f;for(int i:triangles){float[] v=p[f[i]];out.put(v[0]).put(v[1]).put(v[2]).put(r*light).put(g*light).put(b*light);}}
    }
    void draw(Matrix4f view,Matrix4f projection){
        GL20.glUseProgram(program);FloatBuffer matrix=BufferUtils.createFloatBuffer(16);new Matrix4f(projection).mul(view).mul(model).get(matrix);
        GL20.glUniformMatrix4fv(GL20.glGetUniformLocation(program,"Transform"),false,matrix);
        GL30.glBindVertexArray(vao);GL11.glDrawArrays(GL11.GL_TRIANGLES,0,count);GL30.glBindVertexArray(0);GL20.glUseProgram(0);
    }
}
