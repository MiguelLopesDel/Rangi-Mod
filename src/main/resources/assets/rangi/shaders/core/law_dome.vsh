#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vertexColor;   // rgb: the rule's colour, a: edge-on-ness to the viewer (fresnel)
out vec2 sphereCoord;   // x: longitude 0..1, y: latitude 0..1

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
    sphereCoord = UV0;
}
