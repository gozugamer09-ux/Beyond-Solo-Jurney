#version 150

// Solid skill effects: a blade, a spear, a shard of ice, a plate of a barrier, a giant sword, a boulder. Where the
// energy skins (energy.fsh) are light that hides a little of what is behind it, these are bodies: lit from above
// and shaded on their underside, with a hard highlight and a rim of the element's light at their silhouette, so they
// read as things that are there, even drawn after a shader pack's last pass.
//
// The texture holds four things. Red is heat: light that runs from the colour's hue to white where it is hottest
// (an edge, a vein, a crack). Green is the dissolve noise: the vertex alpha says how much of the body is still
// there, and what is gone burns away at a glowing edge instead of fading. Blue is the surface's grain, which darkens
// the body. Alpha is how much of what is behind the body it hides (1 for most; glass and water let some through, and
// only their render type blends).
//
// The vertex colour is the body's colour; its hue at full brightness is the colour of its light, so a near-black
// tint makes a dark body with edges burning in its hue (shadow), and a pale one a bright body (light).

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float fogDistance;
in vec2 texCoord0;
in vec4 vertexColor;
in vec3 normal;
in vec3 toEye;

out vec4 fragColor;

const vec3 SUN = vec3(0.3487, 0.8717, 0.3487);

float fog() {
    return fogDistance <= FogStart ? 0.0 : smoothstep(FogStart, max(FogEnd, FogStart + 0.001), fogDistance);
}

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
    float present = vertexColor.a * ColorModulator.a;
    // burnt away: the noise above what is left of it
    float edge = present - tex.g;
    if (present < 0.999 && edge < 0.0) {
        discard;
    }
    // the shader colour is how lit the world about it is: the body takes it, its own light does not
    float lit = max(max(ColorModulator.r, ColorModulator.g), max(ColorModulator.b, 0.05));
    vec3 tint = vertexColor.rgb * ColorModulator.rgb;
    vec3 hue = vertexColor.rgb / max(max(vertexColor.r, vertexColor.g), max(vertexColor.b, 0.04));

    vec3 n = normalize(normal);
    vec3 v = normalize(toEye);
    // seen from behind (a thin plate, a ribbon of a blade): lit as its other side
    if (dot(n, v) < 0.0) {
        n = -n;
    }
    float diffuse = max(dot(n, SUN), 0.0);
    float sky = 0.5 + 0.5 * n.y;
    float grain = 0.55 + 0.45 * tex.b;
    vec3 body = tint * grain * (0.2 + 0.3 * sky + 0.62 * diffuse);
    // a hard highlight where the sun glances off it toward the eye: what makes it read as a hard thing
    vec3 h = normalize(SUN + v);
    float shine = pow(max(dot(n, h), 0.0), 36.0) * (0.25 + 0.5 * grain) * lit;
    // the element's light at its silhouette
    float rim = pow(1.0 - abs(dot(n, v)), 2.6);
    float heat = tex.r;
    vec3 light = mix(hue, vec3(1.0), smoothstep(0.45, 0.95, heat)) * heat * 1.55;
    vec3 color = body + vec3(shine) + hue * rim * 0.55 + light;
    // the edge it burns away at
    if (present < 0.999) {
        float burn = 1.0 - smoothstep(0.0, 0.09, edge);
        color = mix(color, mix(hue, vec3(1.0), 0.55) * 1.6, burn);
    }
    color = mix(color, FogColor.rgb, fog() * FogColor.a);
    fragColor = vec4(color, tex.a);
}
