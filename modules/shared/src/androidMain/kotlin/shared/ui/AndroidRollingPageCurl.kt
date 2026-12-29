package io.github.fpqc.doxa.shared.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.util.Half

@Composable
fun Modifier.androidRollingPageCurl(
    pageOffsetProvider: () -> Float,
    paperColor: Color,
    textureBitmap: ImageBitmap? = null,
    textureAlpha: Float = 0f,
    rightToLeft: Boolean = false,
    spread: Boolean = false,
    backwardProvider: () -> Boolean = { false },
    draggingProvider: () -> Boolean = { false }
): Modifier {
    if (Build.VERSION.SDK_INT < 33) {
        return rollingPageCurl(
            pageOffsetProvider, paperColor, textureBitmap, textureAlpha,
            rightToLeft, spread, backwardProvider, draggingProvider
        )
    }
    val effect = remember(spread, rightToLeft) { RollingCurlEffect(spread, rightToLeft) }
    val texture: Brush? = remember(textureBitmap) {
        textureBitmap?.let { ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated)) }
    }
    val dark = sharedReaderPaperIsDark(paperColor)
    return graphicsLayer {
        val offset = pageOffsetProvider()
        renderEffect = if (offset == 0f || abs(offset) >= 1f || (!spread && offset > 0f) || size.isEmpty()) {
            effect.reset()
            null
        } else {
            effect.frame(size.width, size.height, offset, backwardProvider(), draggingProvider(), dark).asComposeRenderEffect()
        }
    }.drawWithContent {
        drawRect(paperColor)
        if (texture != null && textureAlpha > 0f) drawRect(texture, alpha = textureAlpha)
        drawContent()
    }
}

// Each row is a pose. Linear filtering between rows interpolates matching
// material columns. Splitting x avoids half-float rounding on wide displays.
@get:RequiresApi(33)
private val poseTexture by lazy {
    val bitmap = Bitmap.createBitmap(101, 11, Bitmap.Config.RGBA_F16)
    val buffer = ByteBuffer.allocateDirect(bitmap.byteCount).order(ByteOrder.nativeOrder())
    val profile = FloatArray(202)
    for (row in 0..10) {
        RollingPageProfiles.writeProfile(row / 10f, profile)
        buffer.position(row * bitmap.rowBytes)
        for (i in 0..100) {
            val x = (profile[i * 2] + 2f) * 256f
            buffer.putShort(Half.toHalf(x.toInt() / 1024f))
            buffer.putShort(Half.toHalf(x - x.toInt()))
            buffer.putShort(Half.toHalf(profile[i * 2 + 1] * 2f))
            buffer.putShort(Half.toHalf(1f))
        }
    }
    buffer.rewind()
    bitmap.copyPixelsFromBuffer(buffer)
    bitmap
}

private const val CurlShader = """
uniform shader page;
uniform shader poses;
uniform float2 viewport;
uniform float4 geometry; // pose row, spine, fold column, fold x
uniform float4 style;    // front, mirrored, shadow strength, dark paper

float2 projectColumn(float index) {
    float3 raw = poses.eval(float2(index + 0.5, geometry.x)).rgb;
    float x = raw.r * 4.0 - 2.0 + raw.g / 256.0;
    float scale = 1.0 / (1.0 - raw.b * 0.25);
    return float2(0.5 + (x * (1.0 - geometry.y) + geometry.y - 0.5) * scale, scale);
}

half4 main(float2 p) {
    bool front = style.x > 0.5;
    bool mirror = style.y > 0.5;
    float x = p.x / viewport.x;
    if (mirror) x = 1.0 - x;
    float spine = geometry.y;
    bool spread = spine > 0.0;
    float fold = geometry.w;
    float tip = projectColumn(100.0).x;
    bool onLeaf = front ? (x >= fold && x < tip) : (x >= tip && x < spine);
    float shade = 0.0;
    float coverage = 1.0;
    if (onLeaf) {
        // Each visible face is monotone from the crease. Seven bisections
        // locate the two bounding material columns at any display resolution.
        float lo = geometry.z;
        float hi = front ? 100.0 : 0.0;
        for (int n = 0; n < 7; ++n) {
            float mid = floor((lo + hi) * 0.5);
            if (projectColumn(mid).x <= x) lo = mid;
            else hi = mid;
        }
        float2 a = projectColumn(lo);
        float2 b = projectColumn(hi);
        float dx = max(b.x - a.x, 0.0000001);
        float t = clamp((x - a.x) / dx, 0.0, 1.0);
        float wa = (1.0 - t) * a.y;
        float wb = t * b.y;
        float material = (wa * lo + wb * hi) / (wa + wb) * 0.01;
        float u = spine + material * (front ? 1.0 - spine : -spine);
        p.x = clamp((mirror ? 1.0 - u : u) * viewport.x, 0.5, viewport.x - 0.5);
        p.y = (p.y - viewport.y * 0.5) / (wa + wb) + viewport.y * 0.5;
        // Sample a continuous tangent around the material coordinate. Using
        // the slope of a single interval creates visible bands on dark paper.
        float left = max(0.0, material * 100.0 - 3.0);
        float right = min(100.0, material * 100.0 + 3.0);
        float slope = abs(projectColumn(right).x - projectColumn(left).x) * 100.0 /
                      ((right - left) * (1.0 - spine));
        float bend = 1.0 - smoothstep(0.0, 1.0, slope);
        shade = bend * mix(0.22, 0.13, style.w);
        if (!front) {
            float contact = 1.0 - smoothstep(0.0, 0.045, x - tip);
            shade += contact * mix(0.20, 0.09, style.w);
        }
    } else {
        if (!spread || (front ? x >= fold : x < max(tip, spine))) coverage = 0.0;
        float dist = spread && front ? fold - x : (tip >= spine ? x - tip : 1.0);
        if (dist >= 0.0) {
            float falloff = max(0.0, 1.0 - dist / (spread ? 0.06 : 0.13));
            shade = falloff * falloff * mix(0.26, 0.11, style.w);
        }
    }
    half4 color = page.eval(p) * half(coverage);
    // On black paper only the exposed page beyond the moving tip catches light.
    float ink = (!spread && !onLeaf) ? style.w : 0.0;
    return mix(color, half4(half3(ink), 1.0), half(shade * style.z));
}
"""

@RequiresApi(33)
class RollingCurlEffect(private val spread: Boolean, private val rtl: Boolean) {
    private val motion = RollingPageMotion()
    private val sheet = RollingPageGeometry()
    private val shader = RuntimeShader(CurlShader).apply {
        val sampler = BitmapShader(poseTexture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        sampler.filterMode = BitmapShader.FILTER_MODE_LINEAR
        setInputBuffer("poses", sampler)
    }

    fun reset() = motion.reset()

    fun frame(width: Float, height: Float, offset: Float, backward: Boolean, dragging: Boolean, dark: Boolean):
        RenderEffect {
        val progress = motion.frame(offset, backward, spread, dragging)
        val front = motion.front
        val mirror = rtl != motion.reverseSpread
        // One fold boundary per face. No viewport-sized lookup or page bitmap.
        sheet.project(progress, spread, 1f)
        shader.setFloatUniform("viewport", width, height)
        shader.setFloatUniform("geometry", progress * 10f + 0.5f, sheet.x[0], sheet.fold.toFloat(), sheet.x[sheet.fold])
        shader.setFloatUniform(
            "style", if (front) 1f else 0f, if (mirror) 1f else 0f,
            minOf(1f, progress * 16f, (1f - progress) * 16f), if (dark) 1f else 0f
        )
        return RenderEffect.createRuntimeShaderEffect(shader, "page")
    }
}
