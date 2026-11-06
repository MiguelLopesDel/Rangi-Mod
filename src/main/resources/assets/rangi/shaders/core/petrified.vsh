#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform int FogShape;

out float vertexDistance;
out vec4 shade;          // directional shading and lightmap
out float coverage;      // how much of this vertex is stone (vertex alpha)
out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexDistance = fog_distance(ModelViewMat, Position, FogShape);
    shade = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, vec4(1.0))
            * texelFetch(Sampler2, UV2 / 16, 0);
    coverage = Color.a;
    texCoord0 = UV0;
}
