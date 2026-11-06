#version 150

// A black hole seen from slightly above its accretion disc: the black shadow, a thin photon
// ring, the disc itself (tilted, swirling, Doppler-brighter on the side coming toward us) and
// the far side of the disc bent up over the top by the gravity well. The billboard is 7 blocks
// in half-size; the event horizon is ~0.34 of it.
//
// The vertex colour's red channel says what kind of hole it is: 1 a black hole, 0.5 a white hole
// (the same shape turned to light: a blinding core, a cold pale disc), 0 a lens alone (only the
// bent light is seen, drawn by the lens pass, so nothing is drawn here).

uniform vec4 ColorModulator;
uniform float GameTime;

in vec4 vertexColor;
in vec2 disc;

out vec4 fragColor;

float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

vec3 hot(float k) {
    return mix(vec3(0.9, 0.25, 0.05), vec3(1.0, 0.92, 0.75), clamp(k, 0.0, 1.0));
}

void main() {
    float kind = vertexColor.r;
    if (kind < 0.25) {
        discard; // a lens alone: no body to draw
    }
    bool white = kind < 0.75;
    float t = GameTime * 1200.0;
    float formed = vertexColor.a;
    float rh = 0.34 * formed;
    float r = length(disc);
    float ang = atan(disc.y, disc.x);

    // the tilted disc: squash vertically, swirl along the orbit
    vec2 dp = vec2(disc.x, disc.y / 0.26);
    float rd = length(dp);
    float orbit = atan(dp.y, dp.x) - t * 1.6 / max(rd, 0.3);
    float band = smoothstep(rh * 1.2, rh * 1.6, rd) * smoothstep(1.0, 0.7, rd);
    float streaks = 0.55 + 0.45 * noise(vec2(orbit * 6.0, rd * 18.0));
    float doppler = 1.0 + 0.8 * clamp(-dp.x / max(rd, 0.001), -1.0, 1.0);
    float front = band * streaks * doppler;

    // the far side of the disc, lensed into an arc over (and under) the shadow
    float arcR = abs(r - rh * 1.55);
    float arc = smoothstep(0.08, 0.0, arcR) * (0.6 + 0.4 * noise(vec2(ang * 5.0 - t, 3.0))) * 0.8;

    float ring = smoothstep(0.018, 0.0, abs(r - rh * 1.08)) * 1.4;
    float glow = exp(-max(r - rh, 0.0) * 6.0) * 0.35;

    vec3 color = hot(front * 0.6) * front + hot(0.7) * arc + vec3(1.0, 0.95, 0.85) * ring + vec3(0.8, 0.45, 0.2) * glow;
    float alpha = clamp(front + arc + ring + glow, 0.0, 1.0);

    // the shadow: nothing comes back out (drawn over the disc's near side only below the middle)
    float shadow = smoothstep(rh, rh * 0.94, r);
    bool nearSide = disc.y < 0.0 && band > 0.01;
    if (!nearSide) {
        color = mix(color, vec3(0.0), shadow);
        alpha = max(alpha, shadow);
    }
    if (white) {
        // a white hole: everything pours out of it; where a black hole is darkest, it blazes
        vec3 cold = mix(vec3(0.55, 0.75, 1.0), vec3(0.95, 0.98, 1.0), clamp(front * 0.6, 0.0, 1.0));
        color = cold * (front + arc) + vec3(1.0) * ring + vec3(0.7, 0.85, 1.0) * glow * 1.6;
        color = mix(color, vec3(1.0), smoothstep(rh * 1.05, rh * 0.6, r));
        alpha = clamp(front + arc + ring + glow * 1.6 + shadow, 0.0, 1.0);
    }
    fragColor = vec4(color, alpha * formed) * ColorModulator;
    if (fragColor.a < 0.004) {
        discard;
    }
}
