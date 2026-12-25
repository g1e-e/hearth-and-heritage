#version 330

// Blocks on their way over after a swap, all in one mesh. See FlyingBlocks.

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>
#moj_import <hearth_and_heritage:flight.glsl>

in vec3 Position; // in the new place, measured from the origin of the flight
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec4 Block; // the middle of the block, and how it goes with the light it was in: see FlyingBlockMesh
in vec4 FlyingColor;
in vec4 Before; // how much further along it stood; w is which sides to leave out when: see FlyingBlockMesh

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    float times = floor(Block.w / 256.0);
    float light = Block.w - times * 256.0;
    vec3 way = (times - 512.0) * FlightOffset.xyz;
    float t = flightProgress(Block.xyz, way);
    float there = smoothstep(0.8, 1.0, t);
    vec3 pos = FlightOrigin.xyz + Position + Before.xyz * (1.0 - there) + flightDisplacement(Block.xyz, way);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    int when = int(round(Before.w * 127.0));
    if ((when & 1) != 0 && (t <= 0.0 || t >= 1.0) || (when & 2) != 0 && t >= 0.5 || (when & 4) != 0 && t < 0.5) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // out of sight
    }

    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);

    vec2 before = 16.0 * vec2(floor(light / 16.0), mod(light, 16.0));
    vec2 seen = mix(before, max(before, FlightLight.xy), smoothstep(0.0, 0.2, t));
    seen = mix(seen, vec2(UV2), there);
    vertexColor = mix(FlyingColor, Color, there) * sample_lightmap(Sampler2, ivec2(round(seen)));
    texCoord0 = UV0;
}
