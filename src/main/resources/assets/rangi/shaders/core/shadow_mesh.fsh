#version 150
uniform vec4 ColorModulator;
in vec4 shadowColor;
out vec4 fragColor;
void main() {
    if (shadowColor.a < 0.002) discard;
    fragColor = shadowColor * ColorModulator;
}
