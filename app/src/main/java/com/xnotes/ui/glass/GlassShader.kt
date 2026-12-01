package com.xnotes.ui.glass

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.xnotes.core.glass.GlassOptics

/**
 * [GlassOptics] per pixel, over the blurred backdrop: the rim of [box] bends what is under it,
 * the backdrop is saturated and tinted by how unlike the glass it is, and the rim catches the
 * light. Sides of [box] pushed far out have no rim, so a band docked on an edge bends only along
 * the side facing the page.
 */
private const val GLASS_AGSL = """
uniform shader content;
uniform float4 box;
uniform float radius;
uniform float bezel;
uniform float thickness;
uniform float bend;
uniform float sat;
uniform float3 tint;
uniform float2 tintAlpha;
uniform float darkGlass;
uniform float rimLight;
uniform float2 light;

float sdBox(float2 p) {
    float2 c = (box.xy + box.zw) * 0.5;
    float2 h = (box.zw - box.xy) * 0.5;
    float2 q = abs(p - c) - h + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 xy) {
    float s = -sdBox(xy);
    float2 g = float2(sdBox(xy + float2(0.5, 0.0)) - sdBox(xy - float2(0.5, 0.0)),
                      sdBox(xy + float2(0.0, 0.5)) - sdBox(xy - float2(0.0, 0.5)));
    float gl = length(g);
    float2 inward = gl > 0.0001 ? -g / gl : float2(0.0);
    float2 shiftBy = float2(0.0);
    float rim = 0.0;
    if (s > 0.0 && s < bezel) {
        float x = clamp(s / bezel, 0.0001, 1.0);
        float u = max(1.0 - pow(1.0 - x, 4.0), 0.000001);
        float t1 = atan(thickness / bezel * pow(1.0 - x, 3.0) / pow(u, 0.75));
        float t2 = asin(sin(t1) / 1.5);
        shiftBy = inward * thickness * pow(u, 0.25) * tan(t1 - t2) * bend;
        float facing = dot(-inward, light);
        float lit = pow(max(facing, 0.0), 1.5) + 0.45 * pow(max(-facing, 0.0), 1.5);
        rim = clamp(lit * pow(sin(t1), 5.0), 0.0, 1.0) * rimLight;
        rim = max(rim, clamp(1.6 - abs(s - 0.8), 0.0, 1.0) * 0.22 * rimLight);
    }
    half4 c = content.eval(xy + shiftBy);
    half3 rgb = c.a > 0.0 ? c.rgb / c.a : half3(0.0);
    half l = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(l), rgb, half(sat));
    float w = mix(1.0 - float(l), float(l), darkGlass);
    float a = mix(tintAlpha.x, tintAlpha.y, smoothstep(0.2, 0.8, w));
    rgb = mix(rgb, half3(tint), half(a));
    rgb = rgb + (1.0 - rgb) * half(rim);
    return half4(rgb, 1.0);
}
"""

/** Whether this device runs the glass shader: Android 13 or later, and its driver compiles it. */
internal val glassShaded: Boolean by lazy {
    Build.VERSION.SDK_INT >= 33 && runCatching { RuntimeShader(GLASS_AGSL) }
        .onFailure { Log.w("xnotes", "glass shader failed; blurring without it", it) }
        .isSuccess
}

/** Everything the shader takes besides the backdrop, in px. */
internal class GlassUniforms(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val radius: Float, val bezel: Float, val thickness: Float,
    val bend: Float, val saturation: Float,
    val tint: FloatArray, val tintMatching: Float, val tintContrasting: Float,
    val dark: Boolean, val rim: Float,
)

@RequiresApi(33)
internal fun glassShader(u: GlassUniforms): RuntimeShader = RuntimeShader(GLASS_AGSL).apply {
    setFloatUniform("box", u.left, u.top, u.right, u.bottom)
    setFloatUniform("radius", u.radius)
    setFloatUniform("bezel", u.bezel)
    setFloatUniform("thickness", u.thickness)
    setFloatUniform("bend", u.bend)
    setFloatUniform("sat", u.saturation)
    setFloatUniform("tint", u.tint[0], u.tint[1], u.tint[2])
    setFloatUniform("tintAlpha", u.tintMatching, u.tintContrasting)
    setFloatUniform("darkGlass", if (u.dark) 1f else 0f)
    setFloatUniform("rimLight", u.rim)
    setFloatUniform("light", GlassOptics.LIGHT_X.toFloat(), GlassOptics.LIGHT_Y.toFloat())
}
