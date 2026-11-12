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
        // black at heart; a soft violet edge round every finger and fold (so fingers lying together
        // still read apart) and a faint light from above (so the shape has volume, not only an outline)
        float edge = 1.0 - facing;
        float rim = pow(edge, 1.8);
        float sky = 0.5 + 0.5 * normal.y;
        shadowColor = vec4(vec3(0.008, 0.003, 0.014) + vec3(0.045, 0.014, 0.085) * sky + vec3(0.24, 0.06, 0.44) * rim, alpha);
    } else {
        shadowColor = vec4(0.03, 0.0, 0.06, alpha * facing * facing);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(point, 1.0);
}
