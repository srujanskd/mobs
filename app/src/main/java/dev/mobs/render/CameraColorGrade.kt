package dev.mobs.render

/**
 * Vivid runs on gamma-encoded camera pixels in the shared preview and stream compositor.
 * Keep the camera white balance neutral. Add midtone contrast with a smooth S-curve and
 * give muted colors more saturation than strong colors, with a smaller boost for skin tones.
 */
internal const val CAMERA_COLOR_GRADE_GLSL = """
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const float CONTRAST = 0.24;
const float SATURATION = 0.14;
const float VIBRANCE = 0.32;
const float SKIN_PROTECT = 0.6;
vec3 grade(vec3 c) {
    c = mix(c, c * c * (3.0 - 2.0 * c), CONTRAST);
    float mx = max(c.r, max(c.g, c.b));
    float mn = min(c.r, min(c.g, c.b));
    float skin = clamp((c.r - c.g) * 5.0, 0.0, 1.0) * clamp((c.g - c.b) * 5.0, 0.0, 1.0);
    float boost = SATURATION + VIBRANCE * (1.0 - (mx - mn)) * (1.0 - SKIN_PROTECT * skin);
    float l = dot(c, LUMA);
    c = mix(vec3(l), c, 1.0 + boost);
    return clamp(c, 0.0, 1.0);
}
"""
