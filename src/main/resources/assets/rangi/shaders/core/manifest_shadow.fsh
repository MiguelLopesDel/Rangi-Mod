#version 150

uniform float GameTime;
uniform vec2 ScreenSize;
uniform vec4 ColorModulator;
in vec3 viewPosition;
in vec3 viewNormal;
in float echoPass;
out vec4 fragColor;

void main() {
    vec3 n = normalize(viewNormal);
    vec3 towardViewer = normalize(-viewPosition);
    float facing = dot(n, towardViewer);
    // Keep the outer skin even though the pass intentionally ignores terrain depth.
    if (facing < -0.02) discard;
    float rim = pow(1.0 - clamp(facing, 0.0, 1.0), 2.4);
    vec2 screen = gl_FragCoord.xy / max(ScreenSize.y, 1.0);
    float time = GameTime * 1200.0;
    float flow = 0.5 + 0.5 * sin(screen.y * 27.0 + sin(screen.x * 13.0 - time * 0.35) - time * 0.8);
    float breath = 0.75 + 0.25 * sin(time * 0.65);
    vec3 violet = vec3(0.48, 0.13, 0.86);
    // Almost flat black: neither sunlight, fog nor scene lighting makes this a normal surface.
    vec3 core = vec3(0.018, 0.004, 0.045) + vec3(0.018, 0.004, 0.032) * flow;
    vec3 color = core + violet * rim * breath * 0.95;
    float alpha = 0.995;
    if (echoPass > 0.5) {
        color = violet * (0.45 + rim * 0.55);
        alpha = (0.035 + rim * 0.38) * breath;
    }
    fragColor = vec4(color, alpha) * ColorModulator;
}
