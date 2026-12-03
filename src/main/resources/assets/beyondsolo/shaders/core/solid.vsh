#version 150

// Solid skill effects (solid.fsh): blades, spears, shards, plates and the rest, drawn as bodies with a normal. The
// positions come in camera-relative and world-aligned (a level stage's pose has no camera turn in it), so the
// fragment shader lights them from a fixed sun and sees the eye at the origin.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

out float fogDistance;
out vec2 texCoord0;
out vec4 vertexColor;
out vec3 normal;
out vec3 toEye;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    fogDistance = FogShape == 0 ? length(Position) : max(length(Position.xz), abs(Position.y));
    texCoord0 = UV0;
    vertexColor = Color;
    normal = Normal;
    toEye = -Position;
}
