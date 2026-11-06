#version 150

#moj_import <fog.glsl>

// Stone with a nether/cosmic soul: lit dark rock (Sampler0, on the model's own UVs), glowing
// veins that breathe between violet and crimson, and through the veins a starry void drawn in
// screen space, like a window onto the End. Where the stone is still advancing (partial
// coverage) its front burns brighter.

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec2 ScreenSize;
uniform float GameTime;

in float vertexDistance;
in vec4 shade;
in float coverage;
in vec2 texCoord0;

out vec4 fragColor;

vec2 hash2(vec2 p) {
    p = vec2(dot(p, vec2(127.1, 311.7)), dot(p, vec2(269.5, 183.3)));
    return fract(sin(p) * 43758.5453);
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(41.3, 289.1))) * 15731.743);
}

// distance to the nearest Voronoi edge: the vein network
float veins(vec2 p, float t) {
    vec2 i = floor(p), f = fract(p);
    float d1 = 8.0, d2 = 8.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 g = vec2(x, y);
        vec2 o = hash2(i + g);
        o = 0.5 + 0.42 * sin(t * 0.6 + 6.2831 * o);
        float d = length(g + o - f);
        if (d < d1) { d2 = d1; d1 = d; } else if (d < d2) { d2 = d; }
    }
    return d2 - d1;
}

void main() {
    if (coverage < 0.02) {
        discard;
    }
    float t = GameTime * 1200.0;
    vec3 rock = texture(Sampler0, texCoord0).rgb * shade.rgb;

    float edge = veins(texCoord0 * 7.0, t);
    float vein = smoothstep(0.09, 0.0, edge);
    float halo = smoothstep(0.28, 0.0, edge) * 0.45;
    float breath = 0.5 + 0.5 * sin(t * 1.7 + texCoord0.x * 9.0 + texCoord0.y * 5.0);
    vec3 glow = mix(vec3(0.58, 0.18, 1.0), vec3(1.0, 0.12, 0.30), breath);

    // the void behind the veins: parallax-free stars in screen space
    vec2 screen = gl_FragCoord.xy / max(ScreenSize.y, 1.0);
    vec2 cell = floor(screen * 90.0 + vec2(t * 0.8, t * 0.3));
    float star = step(0.985, hash(cell)) * (0.6 + 0.4 * sin(t * 6.0 + hash(cell + 3.0) * 30.0));
    vec3 space = vec3(0.05, 0.0, 0.10) + vec3(0.95, 0.9, 1.0) * star;

    vec3 color = mix(rock, space, vein * 0.85) + glow * (vein * 1.3 + halo) * (0.55 + 0.45 * breath);

    // the advancing front: brightest where the stone is only half there
    float front = 1.0 - abs(coverage * 2.0 - 1.0);
    color += glow * front * 0.9;

    float alpha = smoothstep(0.02, 0.6, coverage);
    vec4 result = vec4(color, alpha) * ColorModulator;
    fragColor = linear_fog(result, vertexDistance, FogStart, FogEnd, FogColor);
}
