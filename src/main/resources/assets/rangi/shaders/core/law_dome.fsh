#version 150

// Domain of Laws bubble: a hexagonal lattice of the rule's colour, bright at the edges of the
// sphere (fresnel, from the vertex alpha), with waves of the law running from pole to pole.
// Additive and nearly clear face-on, so the world inside stays readable.

uniform vec4 ColorModulator;
uniform float GameTime;

in vec4 vertexColor;
in vec2 sphereCoord;

out vec4 fragColor;

// distance to the nearest hexagon edge (0 on an edge, ~0.5 at a centre)
float hexEdge(vec2 p) {
    const vec2 s = vec2(1.0, 1.7320508);
    vec4 hc = floor(vec4(p, p - vec2(0.5, 1.0)) / s.xyxy) + 0.5;
    vec4 h = vec4(p - hc.xy * s, p - (hc.zw + 0.5) * s);
    vec2 q = dot(h.xy, h.xy) < dot(h.zw, h.zw) ? h.xy : h.zw;
    q = abs(q);
    return 0.5 - max(dot(q, s * 0.5), q.x);
}

void main() {
    float t = GameTime * 1200.0;
    float rim = vertexColor.a;
    // longitude wraps 80 cells round; latitude squeezed toward the poles keeps cells even-ish
    float lat = sphereCoord.y;
    vec2 p = vec2(sphereCoord.x * 80.0, lat * 46.0);
    float edge = hexEdge(p);
    float lattice = smoothstep(0.07, 0.0, edge);
    float cellGlow = smoothstep(0.5, 0.1, edge) * 0.08;

    float wave = 0.5 + 0.5 * sin(lat * 40.0 - t * 2.2);
    wave = pow(wave, 8.0);
    float pulse = 0.85 + 0.15 * sin(t * 1.3);

    float alpha = (0.04 + rim * rim * 0.75) * pulse + lattice * (0.18 + rim * 0.6) + wave * 0.22 + cellGlow;
    vec3 color = vertexColor.rgb * (0.6 + lattice * 0.8 + wave * 0.6) + vec3(1.0) * lattice * rim * 0.35;

    fragColor = vec4(color, clamp(alpha, 0.0, 1.0)) * ColorModulator;
    if (fragColor.a < 0.003) {
        discard;
    }
}
