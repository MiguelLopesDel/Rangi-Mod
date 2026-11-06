#version 150

in vec3 Position;
in vec4 Color;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float GameTime;
uniform vec2 ScreenSize;
out vec3 viewPosition;
out vec3 viewNormal;
out float echoPass;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    viewPosition = view.xyz;
    viewNormal = normalize(mat3(ModelViewMat) * Normal);
    echoPass = 1.0 - step(0.5, Color.a);
    gl_Position = ProjMat * view;
    // A restrained double image slides across the scene, rather than behaving like solid matter.
    float time = GameTime * 1200.0;
    vec2 projectedNormal = (ProjMat * vec4(viewNormal, 0.0)).xy;
    projectedNormal /= max(length(projectedNormal), 0.001);
    vec2 drift = projectedNormal * 2.5 + vec2(sin(time * 0.7), cos(time * 0.55)) * 0.5;
    gl_Position.xy += echoPass * drift * 2.0 / max(ScreenSize, vec2(1.0)) * gl_Position.w;
}
