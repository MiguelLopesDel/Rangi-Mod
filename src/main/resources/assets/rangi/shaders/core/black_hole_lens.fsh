#version 150

// Gravitational lensing around a black hole: light passing at impact distance b is bent by
// ~2 R^2 / b toward the hole (R = shadow radius on screen), so what lies behind it is pulled
// out into a ring (the Einstein ring) and nothing shows inside the shadow.

uniform sampler2D Sampler0;
uniform vec2 Center;
uniform float Radius;
uniform float Aspect;
uniform float Strength;
// What lies inside the shadow: 0 nothing (a black hole), 1 the light from around it, bent all
// the way round so whatever is behind is hidden (a lens alone, a cloak), 2 left as it is (a
// white hole draws its own blazing core there).
uniform float Core;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 d = texCoord - Center;
    d.x *= Aspect;
    float b = length(d);
    vec2 dir = b > 0.0 ? d / b : vec2(1.0, 0.0);
    if (b < Radius) {
        if (Core < 0.5) {
            fragColor = vec4(0.0, 0.0, 0.0, 1.0);
            return;
        }
        if (Core < 1.5) {
            // the light from just outside, bent round: the space inside shows what surrounds it
            vec2 around = dir * Radius * (2.4 - b / Radius * 0.6);
            around.x /= Aspect;
            fragColor = vec4(texture(Sampler0, clamp(Center + around, vec2(0.001), vec2(0.999))).rgb, 1.0);
            return;
        }
        fragColor = vec4(texture(Sampler0, texCoord).rgb, 1.0);
        return;
    }
    // deflection, fading out far from the hole so the screen edges never warp
    float bend = Strength * Radius * Radius / b * smoothstep(Radius * 14.0, Radius * 3.0, b);
    vec2 offset = dir * bend;
    offset.x /= Aspect;
    vec2 uv = clamp(texCoord - offset, vec2(0.001), vec2(0.999));
    vec3 color = texture(Sampler0, uv).rgb;
    // the Einstein ring: lensed light piles up just outside the shadow
    float ring = exp(-pow((b - Radius * 1.5) / (Radius * 0.25), 2.0));
    color += (Core > 1.5 ? vec3(0.8, 0.9, 1.0) : vec3(1.0, 0.85, 0.6)) * ring * (Core > 0.5 && Core < 1.5 ? 0.12 : 0.35);
    fragColor = vec4(color, 1.0);
}
