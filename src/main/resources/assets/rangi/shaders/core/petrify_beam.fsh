#version 150

// Petrifying ray: white-violet core, two twisting filaments, crimson nether plasma flowing
// toward the target and specks of starlight. Fully procedural; additive.

uniform vec4 ColorModulator;
uniform float GameTime;

in vec4 vertexColor;
in vec2 beamCoord;

out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.03 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}

void main() {
    float t = GameTime * 1200.0;          // GameTime wraps once a day: ~seconds here
    float u = beamCoord.x;
    float v = beamCoord.y;
    float av = abs(v);

    // flowing plasma, scrolling from the hand to the target
    float flow = fbm(vec2(u * 1.4 - t * 7.0, v * 2.2 + t * 0.6));
    float swirl = fbm(vec2(u * 3.1 - t * 11.0, v * 4.0 - flow * 2.0));

    // two filaments wound around the axis
    float s1 = abs(v - 0.55 * sin(u * 2.4 - t * 14.0));
    float s2 = abs(v - 0.55 * sin(u * 2.4 - t * 14.0 + 3.14159));
    float filaments = exp(-s1 * s1 * 90.0) + exp(-s2 * s2 * 90.0);

    float core = exp(-av * av * 26.0);
    float body = smoothstep(1.0, 0.15, av) * (0.35 + 0.65 * flow);

    vec3 violet = vec3(0.62, 0.22, 1.0);
    vec3 crimson = vec3(0.95, 0.10, 0.28);
    vec3 plasma = mix(violet, crimson, smoothstep(0.35, 0.75, swirl));

    // starlight specks drifting along the ray
    vec2 cell = floor(vec2(u * 6.0 - t * 9.0, v * 6.0));
    float star = step(0.965, hash(cell)) * smoothstep(0.9, 0.2, av)
            * (0.5 + 0.5 * sin(t * 30.0 + hash(cell + 7.0) * 40.0));

    // the first half block flares out of the hand
    float muzzle = smoothstep(0.0, 0.6, u);

    vec3 color = plasma * body * 1.2 + vec3(0.85, 0.7, 1.0) * filaments * 0.9
            + vec3(1.0, 0.95, 1.0) * core * 1.4 + vec3(0.9, 0.85, 1.0) * star;
    float alpha = clamp(body * 0.8 + core + filaments * 0.6 + star, 0.0, 1.0) * muzzle;

    fragColor = vec4(color, alpha) * vertexColor * ColorModulator;
    if (fragColor.a < 0.004) {
        discard;
    }
}
