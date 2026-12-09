// Copyright 2024, Christopher Banes and the Haze project contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for MuZicBit (Android-only Compose 1.7 / minSdk 26 reduced port):
// merged RenderEffect, RuntimeShader, BlendColorFilter, and ProgressiveBlurRenderEffect.

@file:Suppress("NOTHING_TO_INLINE")
@file:OptIn(InternalHazeApi::class)

package com.example.vendor.haze

import android.graphics.BlendModeColorFilter
import android.graphics.ColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.toAndroidColorSpace

@InternalHazeApi
public typealias PlatformRenderEffect = RenderEffect

@InternalHazeApi
public typealias PlatformColorFilter = ColorFilter

@RequiresApi(31)
@InternalHazeApi
public fun createShaderRenderEffect(
    shader: Shader,
    crop: Rect? = null,
): PlatformRenderEffect {
    return RenderEffect.createShaderEffect(shader)
}

@RequiresApi(31)
@InternalHazeApi
public fun createBlendRenderEffect(
    blendMode: BlendMode,
    background: PlatformRenderEffect,
    foreground: PlatformRenderEffect,
    crop: Rect? = null,
): PlatformRenderEffect =
    RenderEffect.createBlendModeEffect(background, foreground, blendMode.toAndroidBlendMode())

@RequiresApi(31)
@InternalHazeApi
public fun createColorFilterRenderEffect(
    colorFilter: PlatformColorFilter,
    input: PlatformRenderEffect? = null,
    crop: Rect? = null,
): PlatformRenderEffect = when {
    input != null -> RenderEffect.createColorFilterEffect(colorFilter, input)
    else -> RenderEffect.createColorFilterEffect(colorFilter)
}

@RequiresApi(31)
@InternalHazeApi
public fun createBlurRenderEffect(
    radiusX: Float,
    radiusY: Float,
    tileMode: TileMode,
    input: PlatformRenderEffect? = null,
    crop: Rect? = null,
): PlatformRenderEffect? {
    require(radiusX.isFinite() && radiusY.isFinite()) {
        "Blur radii must be finite: x=$radiusX, y=$radiusY"
    }
    if (radiusX <= 0f && radiusY <= 0f) {
        return null
    }

    val edgeTreatment = when (tileMode) {
        TileMode.Clamp -> AndroidShader.TileMode.CLAMP
        TileMode.Repeated -> AndroidShader.TileMode.REPEAT
        TileMode.Mirror -> AndroidBlendModeTileMirror()
        TileMode.Decal -> AndroidShader.TileMode.DECAL
        else -> AndroidShader.TileMode.CLAMP
    }

    return try {
        val blurEffect = RenderEffect.createBlurEffect(radiusX, radiusY, edgeTreatment)
        if (input != null) {
            RenderEffect.createChainEffect(blurEffect, input)
        } else {
            blurEffect
        }
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException(
            "Error whilst creating blur effect. " +
                "This is likely because this device does not support a blur radius of" +
                " x=${radiusX}px, y=${radiusY}px",
            e,
        )
    }
}

private fun AndroidBlendModeTileMirror(): AndroidShader.TileMode = AndroidShader.TileMode.MIRROR

@RequiresApi(31)
@InternalHazeApi
public fun createOffsetRenderEffect(
    offsetX: Float,
    offsetY: Float,
    input: PlatformRenderEffect? = null,
    crop: Rect? = null,
): PlatformRenderEffect = when {
    input != null -> RenderEffect.createOffsetEffect(offsetX, offsetY, input)
    else -> RenderEffect.createOffsetEffect(offsetX, offsetY)
}

@RequiresApi(31)
@InternalHazeApi
public inline fun PlatformRenderEffect.then(other: PlatformRenderEffect): PlatformRenderEffect {
    return RenderEffect.createChainEffect(other, this)
}

@InternalHazeApi
public fun PlatformRenderEffect.blendForeground(
    foreground: PlatformRenderEffect,
    blendMode: BlendMode,
    offset: Offset = Offset.Unspecified,
): PlatformRenderEffect = createBlendRenderEffect(
    blendMode = blendMode,
    background = this,
    foreground = when {
        offset.isUnspecified || offset == Offset.Zero -> foreground
        else -> createOffsetRenderEffect(offset.x, offset.y, foreground)
    },
)

@RequiresApi(31)
@InternalHazeApi
public fun PlatformRenderEffect.asComposeRenderEffect(): androidx.compose.ui.graphics.RenderEffect {
    return (this as RenderEffect).asComposeRenderEffect()
}

@RequiresApi(Build.VERSION_CODES.Q)
@InternalHazeApi
public fun createBlendColorFilter(
    color: Int,
    blendMode: BlendMode,
): PlatformColorFilter = BlendModeColorFilter(color, blendMode.toAndroidBlendMode())

@InternalHazeApi
public class RuntimeShaderRenderEffectException(
    cause: Throwable,
) : RuntimeException("Unable to construct a runtime shader render effect", cause)

@InternalHazeApi
public inline fun <T> wrapRuntimeShaderConstruction(block: () -> T): T = try {
    block()
} catch (failure: RuntimeShaderRenderEffectException) {
    throw failure
} catch (failure: RuntimeException) {
    throw RuntimeShaderRenderEffectException(failure)
}

@InternalHazeApi
public class PlatformRuntimeEffect(internal val sksl: String) {
    private val lock = Any()
    private var sharedShader: Any? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun sharedShader(): SharedRuntimeShader = synchronized(lock) {
        (sharedShader as? SharedRuntimeShader)
            ?: SharedRuntimeShader(sksl).also { sharedShader = it }
    }
}

@InternalHazeApi
public fun createRuntimeEffect(sksl: String): PlatformRuntimeEffect = PlatformRuntimeEffect(sksl)

@ChecksSdkIntAtLeast(api = 33)
@InternalHazeApi
public fun isRuntimeShaderRenderEffectSupported(): Boolean = Build.VERSION.SDK_INT >= 33

@InternalHazeApi
public interface RuntimeShaderUniformProvider {
    public fun setColorUniform(name: String, color: Color)
    public fun setFloatUniform(name: String, value: Float)
    public fun setFloatUniform(name: String, value1: Float, value2: Float)
    public fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float, value4: Float)
    public fun setFloatUniform(name: String, values: FloatArray)
    public fun setIntUniform(name: String, value: Int)
    public fun setChildShader(name: String, shader: Shader)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@InternalHazeApi
public fun createRuntimeShaderRenderEffect(
    effect: PlatformRuntimeEffect,
    shaderNames: Array<String>,
    inputs: Array<PlatformRenderEffect?>,
    uniforms: RuntimeShaderUniformProvider.() -> Unit = {},
): PlatformRenderEffect {
    val recorded = RecordedUniforms().apply(uniforms)
    val shader = wrapRuntimeShaderConstruction { effect.sharedShader() }
    return shader.createEffect(recorded, shaderNames, inputs)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createAndroidRuntimeShaderRenderEffect(
    shader: RuntimeShader,
    shaderNames: Array<String>,
    inputs: Array<PlatformRenderEffect?>,
): PlatformRenderEffect {
    require(shaderNames.isNotEmpty()) { "shaderNames must contain at least one shader uniform name" }
    require(shaderNames.size >= inputs.size) {
        "shaderNames (${shaderNames.size}) must be >= inputs (${inputs.size})"
    }

    val contentIndex = inputs.indexOfFirst { it == null }
    val contentShaderName = when {
        contentIndex >= 0 -> shaderNames.getOrNull(contentIndex) ?: shaderNames.first()
        else -> shaderNames.first()
    }

    return wrapRuntimeShaderConstruction {
        val chainedInput = inputs.filterNotNull().reduceOrNull { acc, input -> acc.then(input) }
        RenderEffect.createRuntimeShaderEffect(shader, contentShaderName).let { content ->
            chainedInput?.then(content) ?: content
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class SharedRuntimeShader(sksl: String) {
    private val shader = trace("HazeRuntimeShader.construct") { RuntimeShader(sksl) }
    private val intUniformNames = HashSet<String>()
    private val floatUniformSizes = HashMap<String, Int>()
    private val colorUniforms = HashSet<String>()
    private val zeroArrays = HashMap<Int, FloatArray>()
    private val childNames = HashSet<String>()

    private fun zeroFloats(size: Int): FloatArray = zeroArrays.getOrPut(size) { FloatArray(size) }

    @Synchronized
    fun createEffect(
        uniforms: RecordedUniforms,
        shaderNames: Array<String>,
        inputs: Array<PlatformRenderEffect?>,
    ): PlatformRenderEffect {
        for (name in intUniformNames) {
            if (name !in uniforms.ints) shader.setIntUniform(name, 0)
        }
        for ((name, size) in floatUniformSizes) {
            if (name !in uniforms.floats) shader.setFloatUniform(name, zeroFloats(size))
        }
        for (name in colorUniforms) {
            if (name !in uniforms.colors) shader.setColorUniform(name, 0)
        }
        for ((name, value) in uniforms.ints) {
            shader.setIntUniform(name, value)
            intUniformNames += name
        }
        for ((name, values) in uniforms.floats) {
            shader.setFloatUniform(name, values)
            floatUniformSizes[name] = values.size
        }
        for ((name, color) in uniforms.colors) {
            shader.setColorUniform(name, color.packed)
            colorUniforms += name
        }
        try {
            for ((name, child) in uniforms.children) {
                shader.setInputShader(name, child)
                childNames += name
            }
            return createAndroidRuntimeShaderRenderEffect(shader, shaderNames, inputs)
        } finally {
            for (name in childNames) {
                shader.setInputShader(name, EmptyChildShader)
            }
        }
    }
}

private val EmptyChildShader: AndroidShader by lazy {
    android.graphics.BitmapShader(
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888),
        AndroidShader.TileMode.CLAMP,
        AndroidShader.TileMode.CLAMP,
    )
}

internal class RecordedColor {
    var packed: Long = 0L
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class RecordedUniforms : RuntimeShaderUniformProvider {
    val ints = HashMap<String, Int>()
    val floats = HashMap<String, FloatArray>()
    val colors = HashMap<String, RecordedColor>()
    val children = HashMap<String, Shader>()

    private fun floatsFor(name: String, size: Int): FloatArray {
        val existing = floats[name]
        if (existing != null && existing.size == size) return existing
        return FloatArray(size).also { floats[name] = it }
    }

    override fun setColorUniform(name: String, color: Color) {
        colors.getOrPut(name) { RecordedColor() }.packed = color.toAndroidColorLong()
    }

    override fun setFloatUniform(name: String, value: Float) {
        floatsFor(name, 1)[0] = value
    }

    override fun setFloatUniform(name: String, value1: Float, value2: Float) {
        floatsFor(name, 2).apply {
            this[0] = value1
            this[1] = value2
        }
    }

    override fun setFloatUniform(name: String, value1: Float, value2: Float, value3: Float, value4: Float) {
        floatsFor(name, 4).apply {
            this[0] = value1
            this[1] = value2
            this[2] = value3
            this[3] = value4
        }
    }

    override fun setFloatUniform(name: String, values: FloatArray) {
        values.copyInto(floatsFor(name, values.size))
    }

    override fun setIntUniform(name: String, value: Int) {
        ints[name] = value
    }

    override fun setChildShader(name: String, shader: Shader) {
        children[name] = shader
    }
}

@InternalHazeApi
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
public fun Color.toAndroidColorLong(): Long = when {
    isUnspecified -> 0L
    (value and 63u).toInt() <= 15 -> value.toLong()
    else -> android.graphics.Color.pack(red, green, blue, alpha, colorSpace.toAndroidColorSpace())
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@InternalHazeApi
public fun createProgressiveBlurRenderEffect(
    blurRadiusPx: Float,
    size: Size,
    offset: Offset,
    mask: Shader,
    maskOrigin: Offset = offset,
    repeatEdge: Boolean = false,
): PlatformRenderEffect {
    val edgeRepeat = if (repeatEdge) 1f else 0f
    val crop = floatArrayOf(
        offset.x,
        offset.y,
        offset.x + size.width,
        offset.y + size.height,
    )

    val horizontal = createRuntimeShaderRenderEffect(
        effect = HORIZONTAL_PROGRESSIVE_BLUR_EFFECT,
        shaderNames = arrayOf("content"),
        inputs = arrayOf(null),
    ) {
        setFloatUniform("blurRadius", blurRadiusPx)
        setFloatUniform("crop", crop[0], crop[1], crop[2], crop[3])
        setFloatUniform("maskOrigin", maskOrigin.x, maskOrigin.y)
        setFloatUniform("edgeRepeat", edgeRepeat)
        setChildShader("mask", mask)
    }

    return createRuntimeShaderRenderEffect(
        effect = VERTICAL_PROGRESSIVE_BLUR_EFFECT,
        shaderNames = arrayOf("content"),
        inputs = arrayOf(horizontal),
    ) {
        setFloatUniform("blurRadius", blurRadiusPx)
        setFloatUniform("crop", crop[0], crop[1], crop[2], crop[3])
        setFloatUniform("maskOrigin", maskOrigin.x, maskOrigin.y)
        setFloatUniform("edgeRepeat", edgeRepeat)
        setChildShader("mask", mask)
    }
}

private val VERTICAL_PROGRESSIVE_BLUR_EFFECT by lazy(LazyThreadSafetyMode.NONE) {
    createRuntimeEffect(makeProgressiveBlurSksl(vertical = true))
}

private val HORIZONTAL_PROGRESSIVE_BLUR_EFFECT by lazy(LazyThreadSafetyMode.NONE) {
    createRuntimeEffect(makeProgressiveBlurSksl(vertical = false))
}

internal fun makeProgressiveBlurSksl(
    vertical: Boolean,
): String = """
    uniform shader content;
    uniform float blurRadius;
    uniform vec4 crop;
    uniform float2 maskOrigin;
    uniform float edgeRepeat;
    uniform shader mask;

    const half maxRadius = 150.0;

    float gaussian(float x, float sigma) {
      return exp(-(x * x) / (2.0 * sigma * sigma));
    }

    vec2 clampToCrop(vec2 coord) {
      vec2 midpoint = (crop.xy + crop.zw) / 2.0;
      vec2 lower = min(crop.xy + vec2(0.5), midpoint);
      vec2 upper = max(crop.zw - vec2(0.5), midpoint);
      return clamp(coord, lower, upper);
    }

    vec4 sampleContent(vec2 coord, bool repeatsEdge) {
      return content.eval(repeatsEdge ? clampToCrop(coord) : coord);
    }

    vec4 blur(vec2 coord, float radius) {
      half r = floor(radius + 0.5);
      float sigma = max(radius / 2.0, 1.0);
      float weightSum = 1.0;
      bool repeatsEdge = all(greaterThanEqual(coord, crop.xy - vec2(edgeRepeat))) &&
        all(lessThanEqual(coord, crop.zw + vec2(edgeRepeat)));
      vec4 result = sampleContent(coord, repeatsEdge);

      for (half i = 1.0; i < maxRadius; i += 2.0) {
        if (i < r) {
          float weightL = gaussian(i, sigma);
          float weightH = gaussian(i + 1.0, sigma);
          float weight = weightL + weightH;
          vec2 offset = ${if (vertical) "vec2(0.0, i + weightH / weight)" else "vec2(i + weightH / weight, 0.0)"};

          vec2 newCoord = coord - offset;
          if (newCoord.x >= crop[0] && newCoord.y >= crop[1]) {
            result += weight * sampleContent(newCoord, repeatsEdge);
            weightSum += weight;
          }

          newCoord = coord + offset;
          if (newCoord.x <= crop[2] && newCoord.y <= crop[3]) {
            result += weight * sampleContent(newCoord, repeatsEdge);
            weightSum += weight;
          }
        } else { break; }
      }

      if (r < maxRadius && mod(r, 2.0) == 1.0) {
        float weight = gaussian(r, sigma);
        vec2 offset = ${if (vertical) "vec2(0.0, r)" else "vec2(r, 0.0)"};

        vec2 newCoord = coord - offset;
        if (newCoord.x >= crop[0] && newCoord.y >= crop[1]) {
          result += weight * sampleContent(newCoord, repeatsEdge);
          weightSum += weight;
        }

        newCoord = coord + offset;
        if (newCoord.x <= crop[2] && newCoord.y <= crop[3]) {
          result += weight * sampleContent(newCoord, repeatsEdge);
          weightSum += weight;
        }
      }

      return result / weightSum;
    }

    vec4 main(vec2 coord) {
      vec2 maskCoord = max(coord - maskOrigin, vec2(0.0, 0.0));
      float intensity = mask.eval(maskCoord).a;
      return blur(coord, mix(0.0, blurRadius, intensity));
    }
""".trimIndent()
