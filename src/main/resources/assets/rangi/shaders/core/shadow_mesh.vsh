#version 150
in vec3 Position;
in vec4 Color;
in vec3 UV0;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Widen;
uniform float Fade;
uniform float Core;
out vec4 shadowColor;
void main() {
    vec3 point = Position + UV0 * (Widen - 1.0);
    vec3 normal = normalize(Normal);
    float facing = abs(dot(normal, normalize(point)));
    float alpha = Color.a * Fade;
    if (Core > 0.5) {
        float edge = 1.0 - facing;
        float rim = edge * edge; rim = rim * rim * edge;
        shadowColor = vec4(vec3(0.010, 0.004, 0.018) + vec3(0.05, 0.012, 0.09) * rim, alpha);
    } else {
        shadowColor = vec4(0.03, 0.0, 0.06, alpha * facing * facing);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(point, 1.0);
}
