package com.suhel.llamabro.demo.designsystem.effects.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.Untranslated

/**
 * What the inside of a piece of glass does to the page (D177), shared by a lens ([LENS]) and the glass a bar draws in
 * its own passes (D154): `domed` reads the page from nearer the glass's spine the deeper inside it, by up to 30% of the
 * way at the core (`DOME_REACH`), so the middle magnifies as a thick pane's dome does while a long pill bulges across
 * its height only; `vivid` makes the colours read through it richer, more saturated (`VIVID_SATURATION`) and a touch
 * brighter (`VIVID_LIFT`); `overlay` blends a tint over a base as Photoshop's overlay does, the page's lights and
 * darks pulled toward the tint. The prelude of every glass shader: one copy of each function (the shaders had
 * their own `overlay`).
 */
@Untranslated("shader source")
internal const val GLASS_INSIDE = """
const float DOME_REACH = 0.3;
const float VIVID_SATURATION = 0.8;
const float VIVID_LIFT = 0.1;

float2 domed(float2 p, float2 centre, float2 halfSize, float depth, float dome) {
    float m = min(halfSize.x, halfSize.y);
    float2 spine = centre + clamp(p - centre, -(halfSize - m), halfSize - m);
    float t = clamp(depth / max(m, 1.0), 0.0, 1.0);
    return spine + (p - spine) * (1.0 - dome * DOME_REACH * smoothstep(0.0, 1.0, t));
}

half3 vivid(half3 c, float vibrancy) {
    half l = dot(c, half3(0.2126, 0.7152, 0.0722));
    half3 richer = mix(half3(l), c, half(1.0 + vibrancy * VIVID_SATURATION));
    return clamp(richer * half(1.0 + vibrancy * VIVID_LIFT), 0.0, 1.0);
}

half3 overlay(half3 base, half3 over) {
    return mix(2.0 * base * over, 1.0 - 2.0 * (1.0 - base) * (1.0 - over), step(0.5, base));
}
"""

/**
 * A rounded rectangle of glass (`size`, corner `radius`; a circle or a pill): within `bezel` of the rim the page is
 * read from further in, by up to `refraction` at the rim on a squared curve, as a convex edge bends light toward the
 * middle; red bends `dispersion` more and blue as much less, so edges inside the rim fringe with colour. The middle is
 * domed by `dome` and its colours made richer by `vibrancy` ([GLASS_INSIDE], D177). Everywhere the `tint` (the
 * surface) is overlay-blended in by the `veil` share: the page's lights and darks pulled toward the surface, not a film
 * over it.
 */
internal const val LENS =
    GLASS_INSIDE + """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bezel;
uniform float refraction;
uniform float dispersion;
uniform float3 tint;
uniform float veil;
uniform float dome;
uniform float vibrancy;

half4 veiled(half4 c) {
    c.rgb = vivid(c.rgb, vibrancy);
    c.rgb = mix(c.rgb, overlay(c.rgb, half3(tint)), half(veil));
    return c;
}

half4 main(float2 p) {
    float2 c = size * 0.5;
    float2 rel = p - c;
    float2 q = abs(rel) - (c - radius);
    float2 outer = max(q, 0.0);
    float depth = radius - length(outer) - min(max(q.x, q.y), 0.0);
    // read inside the glass only: a strong bend at a tight corner can reach past the far side
    float2 lo = float2(0.5);
    float2 hi = size - 0.5;
    float2 at = domed(p, c, c, depth, dome);
    if (depth >= bezel || depth <= 0.0) {
        return veiled(content.eval(clamp(at, lo, hi)));
    }
    float2 n;
    if (q.x > 0.0 && q.y > 0.0) {
        n = normalize(outer);
    } else if (q.x > q.y) {
        n = float2(1.0, 0.0);
    } else {
        n = float2(0.0, 1.0);
    }
    n *= float2(rel.x < 0.0 ? -1.0 : 1.0, rel.y < 0.0 ? -1.0 : 1.0);
    float k = 1.0 - depth / bezel;
    float bend = refraction * k * k;
    half4 g = content.eval(clamp(at - n * bend, lo, hi));
    half r = content.eval(clamp(at - n * bend * (1.0 + dispersion), lo, hi)).r;
    half b = content.eval(clamp(at - n * bend * (1.0 - dispersion), lo, hi)).b;
    return veiled(half4(r, g.g, b, g.a));
}
"""

/**
 * One pass of the progressive blur, along [dir]: a Gaussian of `radius` times the strength at this row (full to
 * `hold`, then smoothstep to none at the layer's inner end) raised to `easing` (D175, [BarGlass.blurAt]), in a fixed
 * number of taps; at no radius, the page as is. With a `spread`, red is read that far ahead along [dir] and blue as
 * far behind, scaled by the same eased strength: the
 * colour fringes of light through glass (D148). With a `veil`, the `tint` (the surface) is overlay-blended into the
 * finished blur by that share times the strength: the blur's own lights and darks pulled toward the surface, not a
 * flat film laid over it.
 */
internal const val PROGRESSIVE_BLUR =
    GLASS_INSIDE + """
uniform shader content;
uniform float2 dir;
uniform float2 size;
uniform float height;
uniform float fromTop;
uniform float radius;
uniform float hold;
uniform float easing;
uniform float spread;
uniform float3 tint;
uniform float veil;
uniform float fadeOut;
uniform float last;
uniform float count;
uniform float4 shapeRect[8];
uniform float4 shapeLens[8];
uniform float4 shapeLook[8];

// read inside the layer only, as a clamped blur does: past its edge is nothing, and a half-clear sum there lets the
// sharp page under the bar show through
half4 tap(float2 q) {
    return content.eval(clamp(q, float2(0.5), size - 0.5));
}

// a Gaussian reaching r along dir around q, its taps no more than r / 12 apart: sparser, a strong blur shows ghost
// copies of text instead of a smear
half4 along(float2 q, float r) {
    if (r < 0.5) {
        return tap(q);
    }
    float sigma = r / 2.0;
    half4 sum = half4(0.0);
    float total = 0.0;
    for (int i = -12; i <= 12; i++) {
        float x = float(i) * r / 12.0;
        float w = exp(-(x * x) / (2.0 * sigma * sigma));
        sum += tap(q + dir * x) * half(w);
        total += w;
    }
    return sum / half(total);
}

// the bar's own blur at p, of the given strength: split and veiled on the last pass
half4 bar(float2 p, float strength) {
    // the radius eases out slower than the veil as it gets small, where the eye sees it most (D175)
    float blur = pow(strength, easing);
    float r = radius * blur;
    // a reduced copy fades out over the last tenth of the blur, where it is all but the page: the page shows sharp
    half keep = fadeOut > 0.5 ? half(smoothstep(0.0, 0.1, blur)) : 1.0;
    if (r < 0.5) {
        return tap(p) * keep;
    }
    float d = spread * blur;
    half4 c;
    if (d > 0.5) {
        float sigma = r / 2.0;
        half4 sum = half4(0.0);
        float total = 0.0;
        for (int i = -12; i <= 12; i++) {
            float x = float(i) * r / 12.0;
            float w = exp(-(x * x) / (2.0 * sigma * sigma));
            float2 q = p + dir * x;
            half4 s = tap(q);
            s.r = tap(q + dir * d).r;
            s.b = tap(q - dir * d).b;
            sum += s * half(w);
            total += w;
        }
        c = sum / half(total);
    } else {
        c = along(p, r);
    }
    if (veil > 0.0) {
        c.rgb = mix(c.rgb, overlay(c.rgb, half3(tint)), half(veil * strength));
    }
    return c * keep;
}

// a piece of glass on the bar at p, depth inside its rim (D154): its own blur, and on the last pass its lens, domed
// (D177), bent and split toward the rim as a convex edge bends light, its colours made richer, and its veil
half4 glass(float2 p, float4 rect, float4 lens, float4 look, float depth) {
    float r = look.x;
    if (last < 0.5) {
        return along(p, r);
    }
    half4 c;
    float bezel = lens.y;
    float2 centre = (rect.xy + rect.zw) * 0.5;
    float2 at = domed(p, centre, (rect.zw - rect.xy) * 0.5, depth, look.z);
    if (depth >= bezel) {
        c = along(at, r);
    } else {
        float2 rel = p - centre;
        float2 q = abs(rel) - ((rect.zw - rect.xy) * 0.5 - lens.x);
        float2 outer = max(q, 0.0);
        float2 n;
        if (q.x > 0.0 && q.y > 0.0) {
            n = normalize(outer);
        } else if (q.x > q.y) {
            n = float2(1.0, 0.0);
        } else {
            n = float2(0.0, 1.0);
        }
        n *= float2(rel.x < 0.0 ? -1.0 : 1.0, rel.y < 0.0 ? -1.0 : 1.0);
        float k = 1.0 - max(depth, 0.0) / bezel;
        float bend = lens.z * k * k;
        half4 g = along(at - n * bend, r);
        half red = along(at - n * bend * (1.0 + lens.w), r).r;
        half blue = along(at - n * bend * (1.0 - lens.w), r).b;
        c = half4(red, g.g, blue, g.a);
    }
    c.rgb = vivid(c.rgb, look.w);
    c.rgb = mix(c.rgb, overlay(c.rgb, half3(tint)), half(look.y));
    return c;
}

half4 main(float2 p) {
    float fraction = fromTop > 0.5 ? p.y / height : 1.0 - p.y / height;
    float t = clamp((fraction - hold) / (1.0 - hold), 0.0, 1.0);
    float strength = 1.0 - t * t * (3.0 - 2.0 * t);
    // the glass p is deepest inside, if any: a rounded rectangle's signed depth, positive inside
    float depth = -1.0;
    float4 rect = float4(0.0);
    float4 lens = float4(0.0);
    float4 look = float4(0.0);
    for (int i = 0; i < 8; i++) {
        if (float(i) >= count) {
            break;
        }
        float4 box = shapeRect[i];
        float corner = shapeLens[i].x;
        float2 q = abs(p - (box.xy + box.zw) * 0.5) - ((box.zw - box.xy) * 0.5 - corner);
        float d = corner - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
        if (d > depth) {
            depth = d;
            rect = box;
            lens = shapeLens[i];
            look = shapeLook[i];
        }
    }
    // a pixel's width of edge, so the glass's outline is smooth at the layer's resolution
    float inside = clamp(depth + 0.5, 0.0, 1.0);
    if (inside <= 0.0) {
        return bar(p, strength);
    }
    half4 g = glass(p, rect, lens, look, depth);
    if (inside >= 1.0) {
        return g;
    }
    return mix(bar(p, strength), g, half(inside));
}
"""
