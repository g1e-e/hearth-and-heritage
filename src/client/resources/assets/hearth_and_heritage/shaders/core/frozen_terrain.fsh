#version 330

// The game's own terrain shader, except that inside the frozen boxes the colors come from a copy
// of the block textures that does not animate. See FrozenTerrain. With FLYING, for blocks that are on their
// way after a swap (see FlyingBlocks): all of them are frozen.

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>

uniform sampler2D FrozenSampler;

#ifdef FLYING
#define PIXEL_SIZE (1.0f / vec2(textureSize(FrozenSampler, 0)))
#else
#moj_import <minecraft:chunksection.glsl>

#define PIXEL_SIZE (1.0f / TextureSize)

uniform sampler2D Sampler0;

#define MAX_BOXES 8

struct FrozenBox {
    // All as seen by the camera.
    vec4 center; // w is half the length of an edge
    vec4 forward;
    vec4 right;
};

layout(std140) uniform FrozenBoxes {
    ivec4 BoxCount;
    FrozenBox Boxes[MAX_BOXES];
};

in vec3 cameraToHere;
#endif

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize, vec2 du, vec2 dv, vec2 texelScreenSize) {
    // Convert our UV back up to texel coordinates and find out how far over we are from the center of each pixel
    vec2 uvTexelCoords = uv / pixelSize;
    vec2 texelCenter = round(uvTexelCoords) - 0.5f;
    vec2 texelOffset = uvTexelCoords - texelCenter;

    // Move our offset closer to the texel center based on texel size on screen
    texelOffset = (texelOffset - 0.5f) * pixelSize / texelScreenSize + 0.5f;
    texelOffset = clamp(texelOffset, 0.0f, 1.0f);

    uv = (texelCenter + texelOffset) * pixelSize;
    return textureGrad(source, uv, du, dv);
}

vec4 sampleNearest(sampler2D source, vec2 uv, vec2 pixelSize) {
    vec2 du = dFdx(uv);
    vec2 dv = dFdy(uv);
    vec2 texelScreenSize = sqrt(du * du + dv * dv);
    return sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);
}

// Rotated Grid Super-Sampling
vec4 sampleRGSS(sampler2D source, vec2 uv, vec2 pixelSize) {
    vec2 du = dFdx(uv);
    vec2 dv = dFdy(uv);

    vec2 texelScreenSize = sqrt(du * du + dv * dv);
    float maxTexelSize = max(texelScreenSize.x, texelScreenSize.y);

    float minPixelSize = min(pixelSize.x, pixelSize.y);

    float transitionStart = minPixelSize * 1.0;
    float transitionEnd = minPixelSize * 2.0;
    float blendFactor = smoothstep(transitionStart, transitionEnd, maxTexelSize);

    float duLength = length(du);
    float dvLength = length(dv);
    float minDerivative = min(duLength, dvLength);
    float maxDerivative = max(duLength, dvLength);

    float effectiveDerivative = sqrt(minDerivative * maxDerivative);

    float mipLevelExact = max(0.0, log2(effectiveDerivative / minPixelSize));

    float mipLevelLow = floor(mipLevelExact);
    float mipLevelHigh = mipLevelLow + 1.0;
    float mipBlend = fract(mipLevelExact);

    const vec2 offsets[4] = vec2[](
    vec2(0.125, 0.375),
    vec2(-0.125, -0.375),
    vec2(0.375, -0.125),
    vec2(-0.375, 0.125)
    );

    vec4 rgssColorLow = vec4(0.0);
    vec4 rgssColorHigh = vec4(0.0);
    for (int i = 0; i < 4; ++i) {
        vec2 sampleUV = uv + offsets[i] * pixelSize;
        rgssColorLow += textureLod(source, sampleUV, mipLevelLow);
        rgssColorHigh += textureLod(source, sampleUV, mipLevelHigh);
    }
    rgssColorLow *= 0.25;
    rgssColorHigh *= 0.25;

    vec4 rgssColor = mix(rgssColorLow, rgssColorHigh, mipBlend);

    vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);

    return mix(nearestColor, rgssColor, blendFactor);
}

#ifndef FLYING
bool isFrozen() {
    for (int i = 0; i < BoxCount.x; ++i) {
        vec3 there = cameraToHere - Boxes[i].center.xyz;
        vec3 forward = Boxes[i].forward.xyz;
        vec3 right = Boxes[i].right.xyz;
        vec3 along = abs(vec3(dot(there, forward), dot(there, right), dot(there, cross(right, forward))));
        if (max(along.x, max(along.y, along.z)) <= Boxes[i].center.w) {
            return true;
        }
    }
    return false;
}
#endif

vec4 sampleAtlas(sampler2D source) {
    return UseRgss == 1 ? sampleRGSS(source, texCoord0, PIXEL_SIZE) : sampleNearest(source, texCoord0, PIXEL_SIZE);
}

void main() {
#ifdef FLYING
    vec4 color = sampleAtlas(FrozenSampler) * vertexColor;
#else
    vec4 color = (isFrozen() ? sampleAtlas(FrozenSampler) : sampleAtlas(Sampler0)) * vertexColor;
    color = mix(FogColor * vec4(1, 1, 1, color.a), color, ChunkVisibility);
#endif
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
#endif
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
