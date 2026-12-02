package app.dinduy.frame.engine

import app.dinduy.frame.model.TransitionKind

/**
 * Shader transisi dalam format GL Transitions (https://github.com/gl-transitions/gl-transitions, lisensi MIT):
 * setiap transisi hanya mendefinisikan `vec4 transition(vec2 uv)` dengan `getFromColor`, `getToColor` dan `progress`.
 * Di sini koordinat uv berasal dari gambar: (0,0) kiri-atas, y ke bawah. Parameter yang di GL Transitions berupa
 * uniform diberi nilai bawaan langsung di kode supaya setiap transisi mandiri.
 *
 * Diporting ke GLSL ES 1.00 (OpenGL ES 2.0): tanpa smoothstep terbalik, tanpa inisialisasi global non-konstan,
 * dan loop memakai batas konstan.
 */
internal object GlTransitionShaders {

    const val VERTEX = """
attribute vec2 aPos;
varying vec2 vUv;
void main() {
    vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
    gl_Position = vec4(aPos.x, -aPos.y, 0.0, 1.0);
}
"""

    private const val HEADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uFrom;
uniform sampler2D uTo;
uniform float progress;
uniform float ratio;
vec4 getFromColor(vec2 uv) { return texture2D(uFrom, uv); }
vec4 getToColor(vec2 uv) { return texture2D(uTo, uv); }
"""

    private const val FOOTER = """
void main() { gl_FragColor = transition(vUv); }
"""

    fun fragment(kind: TransitionKind): String = HEADER + body(kind) + FOOTER

    private fun body(kind: TransitionKind): String = when (kind) {
        TransitionKind.FADE -> """
vec4 transition(vec2 uv) {
    return mix(getFromColor(uv), getToColor(uv), progress);
}
"""
        TransitionKind.DIP_TO_BLACK -> """
vec4 transition(vec2 uv) {
    float colorPhase = 0.4;
    vec4 c = vec4(0.0, 0.0, 0.0, 1.0);
    float a = 1.0 - smoothstep(0.0, 1.0 - colorPhase, progress);
    float b = smoothstep(colorPhase, 1.0, progress);
    return mix(mix(c, getFromColor(uv), a), mix(c, getToColor(uv), b), progress);
}
"""
        TransitionKind.WIPE_LEFT -> """
vec4 transition(vec2 uv) {
    return mix(getFromColor(uv), getToColor(uv), step(1.0 - uv.x, progress));
}
"""
        TransitionKind.WIPE_RIGHT -> """
vec4 transition(vec2 uv) {
    return mix(getFromColor(uv), getToColor(uv), step(uv.x, progress));
}
"""
        TransitionKind.SLIDE_UP -> """
vec4 transition(vec2 uv) {
    vec2 p = uv + vec2(0.0, progress);
    vec2 f = fract(p);
    float inside = step(0.0, p.y) * step(p.y, 1.0);
    return mix(getToColor(f), getFromColor(f), inside);
}
"""
        TransitionKind.SLIDE_DOWN -> """
vec4 transition(vec2 uv) {
    vec2 p = uv - vec2(0.0, progress);
    vec2 f = fract(p);
    float inside = step(0.0, p.y) * step(p.y, 1.0);
    return mix(getToColor(f), getFromColor(f), inside);
}
"""
        TransitionKind.DIRECTIONAL_WIPE -> """
vec4 transition(vec2 uv) {
    vec2 direction = vec2(1.0, -1.0);
    float smoothness = 0.5;
    vec2 center = vec2(0.5, 0.5);
    vec2 v = normalize(direction);
    v /= abs(v.x) + abs(v.y);
    float d = v.x * center.x + v.y * center.y;
    float m = 1.0 - smoothstep(-smoothness, 0.0, v.x * uv.x + v.y * uv.y - (d - 0.5 + progress * (1.0 + smoothness)));
    return mix(getFromColor((uv - 0.5) * (1.0 - m) + 0.5), getToColor((uv - 0.5) * m + 0.5), m);
}
"""
        TransitionKind.CROSSWARP -> """
vec4 transition(vec2 p) {
    float x = progress;
    x = smoothstep(0.0, 1.0, (x * 2.0 + p.x - 1.0));
    return mix(getFromColor((p - 0.5) * (1.0 - x) + 0.5), getToColor((p - 0.5) * x + 0.5), x);
}
"""
        TransitionKind.CIRCLE_OPEN -> """
vec4 transition(vec2 uv) {
    float smoothness = 0.3;
    vec2 center = vec2(0.5, 0.5);
    float sqrt2 = 1.414213562373;
    float m = smoothstep(-smoothness, 0.0, sqrt2 * distance(center, uv) - progress * (1.0 + smoothness));
    return mix(getToColor(uv), getFromColor(uv), m);
}
"""
        TransitionKind.RADIAL -> """
vec4 transition(vec2 p) {
    float PI = 3.141592653589;
    float smoothness = 1.0;
    vec2 rp = p * 2.0 - 1.0;
    return mix(getToColor(p), getFromColor(p), smoothstep(0.0, smoothness, atan(rp.y, rp.x) - (progress - 0.5) * PI * 2.5));
}
"""
        TransitionKind.SIMPLE_ZOOM -> """
vec2 zoomUv(vec2 uv, float amount) {
    return 0.5 + ((uv - 0.5) * (1.0 - amount));
}
vec4 transition(vec2 uv) {
    float nQuick = clamp(0.8, 0.2, 1.0);
    return mix(
        getFromColor(zoomUv(uv, smoothstep(0.0, nQuick, progress))),
        getToColor(uv),
        smoothstep(nQuick - 0.2, 1.0, progress));
}
"""
        TransitionKind.CROSS_ZOOM -> """
float linearEase(float begin, float change, float duration, float time) {
    return change * time / duration + begin;
}
float expInOut(float begin, float change, float duration, float time) {
    if (time <= 0.0) return begin;
    if (time >= duration) return begin + change;
    float t = time / (duration / 2.0);
    if (t < 1.0) return change / 2.0 * pow(2.0, 10.0 * (t - 1.0)) + begin;
    return change / 2.0 * (-pow(2.0, -10.0 * (t - 1.0)) + 2.0) + begin;
}
float sinInOut(float begin, float change, float duration, float time) {
    return -change / 2.0 * (cos(3.141592653589793 * time / duration) - 1.0) + begin;
}
float rand(vec2 co) {
    return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
}
vec3 crossFade(vec2 uv, float dissolve) {
    return mix(getFromColor(uv).rgb, getToColor(uv).rgb, dissolve);
}
vec4 transition(vec2 uv) {
    float strengthMax = 0.4;
    vec2 center = vec2(linearEase(0.25, 0.5, 1.0, progress), 0.5);
    float dissolve = expInOut(0.0, 1.0, 1.0, progress);
    float strength = sinInOut(0.0, strengthMax, 0.5, progress);
    vec3 color = vec3(0.0);
    float total = 0.0;
    vec2 toCenter = center - uv;
    float offset = rand(uv);
    for (int i = 0; i <= 24; i++) {
        float percent = (float(i) + offset) / 24.0;
        float weight = 4.0 * (percent - percent * percent);
        color += crossFade(uv + toCenter * percent * strength, dissolve) * weight;
        total += weight;
    }
    return vec4(color / total, 1.0);
}
"""
        TransitionKind.DREAMY -> """
vec2 dreamOffset(float prog, float x, float theta) {
    float shifty = 0.03 * prog * cos(10.0 * (prog + x));
    return vec2(0.0, shifty);
}
vec4 transition(vec2 p) {
    return mix(
        getFromColor(p + dreamOffset(progress, p.x, 0.0)),
        getToColor(p + dreamOffset(1.0 - progress, p.x, 3.14)),
        progress);
}
"""
        TransitionKind.RIPPLE -> """
vec4 transition(vec2 uv) {
    float amplitude = 100.0;
    float speed = 50.0;
    vec2 dir = uv - vec2(0.5);
    float dist = length(dir);
    vec2 offset = dir * (sin(progress * dist * amplitude - progress * speed) + 0.5) / 30.0;
    return mix(getFromColor(uv + offset), getToColor(uv), smoothstep(0.2, 1.0, progress));
}
"""
        TransitionKind.PIXELIZE -> """
vec4 transition(vec2 uv) {
    vec2 squaresMin = vec2(20.0, 20.0);
    float steps = 50.0;
    float d = min(progress, 1.0 - progress);
    float dist = ceil(d * steps) / steps;
    vec2 squareSize = 2.0 * dist / squaresMin;
    vec2 p = uv;
    if (dist > 0.0) p = (floor(uv / squareSize) + 0.5) * squareSize;
    return mix(getFromColor(p), getToColor(p), progress);
}
"""
        TransitionKind.POLKA_DOTS -> """
vec4 transition(vec2 uv) {
    float dots = 20.0;
    vec2 center = vec2(0.0, 0.0);
    float limit = progress / max(distance(uv, center), 0.0001);
    bool nextImage = distance(fract(uv * dots), vec2(0.5, 0.5)) < limit;
    if (nextImage) return getToColor(uv);
    return getFromColor(uv);
}
"""
        TransitionKind.LINEAR_BLUR -> """
vec4 transition(vec2 uv) {
    float intensity = 0.1;
    vec4 c1 = vec4(0.0);
    vec4 c2 = vec4(0.0);
    float disp = intensity * (0.5 - distance(0.5, progress));
    for (int xi = 0; xi < 6; xi++) {
        float x = float(xi) / 6.0 - 0.5;
        for (int yi = 0; yi < 6; yi++) {
            float y = float(yi) / 6.0 - 0.5;
            vec2 v = vec2(x, y);
            c1 += getFromColor(uv + disp * v);
            c2 += getToColor(uv + disp * v);
        }
    }
    c1 /= 36.0;
    c2 /= 36.0;
    return mix(c1, c2, progress);
}
"""
        TransitionKind.GLITCH -> """
vec4 transition(vec2 p) {
    vec2 block = floor(p.xy / vec2(16.0));
    vec2 uvNoise = block / vec2(64.0);
    uvNoise += floor(vec2(progress) * vec2(1200.0, 3500.0)) / vec2(64.0);
    vec2 dist = vec2(0.0);
    if (progress > 0.0) dist = (fract(uvNoise) - 0.5) * 0.3 * (1.0 - progress);
    vec2 red = p + dist * 0.2;
    vec2 green = p + dist * 0.3;
    vec2 blue = p + dist * 0.5;
    return vec4(
        mix(getFromColor(red), getToColor(red), progress).r,
        mix(getFromColor(green), getToColor(green), progress).g,
        mix(getFromColor(blue), getToColor(blue), progress).b,
        1.0);
}
"""
    }
}
