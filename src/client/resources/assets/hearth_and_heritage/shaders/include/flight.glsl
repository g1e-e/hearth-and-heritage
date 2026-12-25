// How far everything that flies over after a swap is from its new place. The same as in Flight.java. Also
// becomes part of Flywheel's shaders, see FlywheelTextures.

layout(std140) uniform Flight {
    vec4 FlightOrigin; // seen from the camera; w is how much of the flight is over, from 0 to 1
    vec4 FlightOffset; // from the box to where it goes; w is 0 when nothing flies
    vec4 FlightBox; // the center, measured from the origin; w is half the length of an edge
    vec4 FlightForward;
    vec4 FlightRight;
    vec4 FlightLight; // what blocks that come out of the ground are lit with: block light and sky light
};

const float FLIGHT_SPREAD = 0.5;

bool isInFlightBox(vec3 at) {
    vec3 there = at - FlightBox.xyz;
    vec3 along = abs(vec3(dot(there, FlightForward.xyz), dot(there, FlightRight.xyz), dot(there, cross(FlightRight.xyz, FlightForward.xyz))));
    return max(along.x, max(along.y, along.z)) <= FlightBox.w;
}

// How far something that has its place here now has moved.
vec3 flightStep(vec3 at) {
    if (isInFlightBox(at - FlightOffset.xyz)) {
        return FlightOffset.xyz;
    }
    if (!isInFlightBox(at)) {
        return vec3(0.0);
    }
    vec3 from = at + FlightOffset.xyz;
    for (int i = 0; i < 64 && isInFlightBox(from); ++i) {
        from += FlightOffset.xyz;
    }
    return at - from;
}

// How much of its own way something has behind it.
float flightProgress(vec3 at, vec3 way) {
    vec3 cell = floor(at);
    bool out_ = dot(way, FlightOffset.xyz) > 0.0;
    vec3 inBox = (out_ ? at - FlightOffset.xyz : at) - FlightBox.xyz;
    float front = clamp(dot(inBox, normalize(way)) / (1.8 * FlightBox.w), -1.0, 1.0);
    float late = FLIGHT_SPREAD * (0.6 * (0.5 - 0.5 * front) + 0.4 * fract(dot(cell, vec3(0.1031, 0.3711, 0.6173))));
    return clamp((FlightOrigin.w - late) / (1.0 - FLIGHT_SPREAD), 0.0, 1.0);
}

vec3 flightDisplacement(vec3 at, vec3 way) {
    if (way == vec3(0.0)) {
        return way;
    }
    float t = flightProgress(at, way);
    float eased = t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    float aside = 4.0 * eased * (1.0 - eased);
    float far = length(way);
    bool out_ = dot(way, FlightOffset.xyz) > 0.0;
    vec3 side = abs(way.x) + abs(way.z) < 0.001 ? vec3(1.0, 0.0, 0.0) : normalize(vec3(-way.z, 0.0, way.x));
    // What goes there flies above what comes back.
    vec3 arc = out_ ? vec3(0.0, 0.14 * far, 0.0) : 0.08 * far * side + vec3(0.0, 0.03 * far, 0.0);
    vec3 cell = floor(at);
    float turn = 6.2831853 * fract(dot(cell, vec3(0.7549, 0.5698, 0.2183)));
    float up = 2.0 * fract(dot(cell, vec3(0.3247, 0.8191, 0.4656))) - 1.0;
    vec3 scatter = vec3(cos(turn), up, sin(turn)) * min(0.07 * far, 2.0);
    return (eased - 1.0) * way + aside * (arc + scatter);
}
