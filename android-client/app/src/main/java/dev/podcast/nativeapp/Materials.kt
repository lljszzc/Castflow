package dev.podcast.nativeapp

import android.graphics.RuntimeShader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeDefaults
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalGlassState = staticCompositionLocalOf<HazeState> { error("Missing glass source") }

enum class GlassCapability {
    Scrim,
    RenderEffect,
    Full
}

internal fun glassCapabilityForSdk(sdkInt: Int): GlassCapability = when {
    sdkInt >= 33 -> GlassCapability.Full
    sdkInt >= 31 -> GlassCapability.RenderEffect
    else -> GlassCapability.Scrim
}

@Composable
internal fun rememberGlassCapability(): GlassCapability {
    val sdkInt = Build.VERSION.SDK_INT
    return remember(sdkInt) { glassCapabilityForSdk(sdkInt) }
}

enum class GlassVariant {
    Standard,
    Control,
    Sheet
}

@Immutable
data class GlassTokens(
    val capability: GlassCapability,
    val blurRadius: Dp,
    val inputScale: Float,
    val backgroundColor: Color,
    val tint: Color,
    val overlay: Color,
    val scrim: Color,
    val scrimStops: List<Color>,
    val borderWidth: Dp,
    val borderStart: Color,
    val borderEnd: Color,
    val shadow: Color,
    val shadowAccent: Color,
    val shadowElevation: Dp,
    val interactionGlow: Color
)

private val glassBorderWidth = .75.dp

internal fun glassTokensFor(
    appearance: CastflowAppearance,
    variant: GlassVariant,
    capability: GlassCapability
): GlassTokens {
    val palette = when (appearance) {
        CastflowAppearance.Light -> GlassPalette(
            background = Color.White,
            tint = Color(0xFFF4F7FB).copy(alpha = .34f),
            controlTint = Color(0xFFDDE3EB).copy(alpha = .38f),
            overlay = Color.White.copy(alpha = .02f),
            scrim = Color.White.copy(alpha = .88f),
            borderStart = Color.White.copy(alpha = .78f),
            borderEnd = Color.Black.copy(alpha = .08f),
            shadow = Color.Black.copy(alpha = .08f),
            shadowAccent = Color.Black.copy(alpha = .10f),
            interactionGlow = Color.White.copy(alpha = .34f)
        )
        CastflowAppearance.DarkGray -> GlassPalette(
            background = Color(0xFF202328),
            tint = Color(0xFF343941).copy(alpha = .72f),
            controlTint = Color(0xFF343941).copy(alpha = .72f),
            overlay = Color.White.copy(alpha = .025f),
            scrim = Color(0xFF202328).copy(alpha = .92f),
            borderStart = Color.White.copy(alpha = .20f),
            borderEnd = Color.White.copy(alpha = .07f),
            shadow = Color.Black.copy(alpha = .38f),
            shadowAccent = Color.Black.copy(alpha = .65f),
            interactionGlow = Color.White.copy(alpha = .16f)
        )
        CastflowAppearance.OledBlack -> GlassPalette(
            background = Color(0xFF050606),
            tint = Color(0xFF17191C).copy(alpha = .78f),
            controlTint = Color(0xFF17191C).copy(alpha = .78f),
            overlay = Color.White.copy(alpha = .02f),
            scrim = Color.Black.copy(alpha = .95f),
            borderStart = Color.White.copy(alpha = .22f),
            borderEnd = Color.White.copy(alpha = .065f),
            shadow = Color.Black.copy(alpha = .72f),
            shadowAccent = Color.Black.copy(alpha = .90f),
            interactionGlow = Color.White.copy(alpha = .18f)
        )
    }
    val blurRadius = when (variant) {
        GlassVariant.Control -> 20.dp
        GlassVariant.Standard,
        GlassVariant.Sheet -> 25.dp
    }
    val shadowElevation = when (variant) {
        GlassVariant.Control -> 2.dp
        GlassVariant.Standard,
        GlassVariant.Sheet -> 8.dp
    }
    val scrimAlpha = when (appearance) {
        CastflowAppearance.Light -> .88f
        CastflowAppearance.DarkGray -> .92f
        CastflowAppearance.OledBlack -> .95f
    }
    return GlassTokens(
        capability = capability,
        blurRadius = blurRadius,
        inputScale = .8f,
        backgroundColor = when (appearance) {
            CastflowAppearance.Light -> Color(0xFFF7F9FC).copy(alpha = .08f)
            CastflowAppearance.DarkGray -> palette.background.copy(alpha = .58f)
            CastflowAppearance.OledBlack -> palette.background.copy(alpha = .72f)
        },
        tint = if (variant == GlassVariant.Control) palette.controlTint else palette.tint,
        overlay = palette.overlay,
        scrim = palette.scrim,
        scrimStops = listOf(
            palette.scrim,
            palette.background.copy(alpha = scrimAlpha * .86f),
            palette.background.copy(alpha = scrimAlpha * .74f)
        ),
        borderWidth = glassBorderWidth,
        borderStart = palette.borderStart,
        borderEnd = palette.borderEnd,
        shadow = palette.shadow,
        shadowAccent = palette.shadowAccent,
        shadowElevation = shadowElevation,
        interactionGlow = palette.interactionGlow
    )
}

private data class GlassPalette(
    val background: Color,
    val tint: Color,
    val controlTint: Color,
    val overlay: Color,
    val scrim: Color,
    val borderStart: Color,
    val borderEnd: Color,
    val shadow: Color,
    val shadowAccent: Color,
    val interactionGlow: Color
)

@Immutable
data class ScrollEdgeTokens(
    val heightBelowStatusBar: Dp,
    val fadeDistance: Dp,
    val blurRadius: Dp,
    val tint: Color,
    val colorStops: List<Pair<Float, Color>>,
    val blurMaskStops: List<Pair<Float, Color>>
)

internal fun scrollEdgeTokensFor(
    backgroundColor: Color,
    capability: GlassCapability
): ScrollEdgeTokens {
    val legacy = capability == GlassCapability.Scrim
    val tint = backgroundColor.copy(alpha = if (legacy) .22f else .30f)
    val colorStops = if (legacy) {
        listOf(
            0f to backgroundColor.copy(alpha = .99f),
            .32f to backgroundColor.copy(alpha = .97f),
            .58f to backgroundColor.copy(alpha = .93f),
            .74f to backgroundColor.copy(alpha = .86f),
            .84f to backgroundColor.copy(alpha = .64f),
            .91f to backgroundColor.copy(alpha = .32f),
            .96f to backgroundColor.copy(alpha = .09f),
            1f to Color.Transparent
        )
    } else {
        listOf(
            0f to backgroundColor.copy(alpha = .85f),
            .45f to backgroundColor.copy(alpha = .60f),
            .78f to backgroundColor.copy(alpha = .20f),
            1f to Color.Transparent
        )
    }
    return ScrollEdgeTokens(
        heightBelowStatusBar = 88.dp,
        fadeDistance = 22.dp,
        blurRadius = 24.dp,
        tint = tint,
        colorStops = colorStops,
        blurMaskStops = listOf(
            0f to Color.Black,
            .28f to Color.Black.copy(alpha = .82f),
            .52f to Color.Black.copy(alpha = .46f),
            .72f to Color.Black.copy(alpha = .18f),
            .88f to Color.Black.copy(alpha = .045f),
            .96f to Color.Black.copy(alpha = .01f),
            1f to Color.Transparent
        )
    )
}

internal fun topScrollEdgeProgress(
    firstVisibleItemIndex: Int,
    firstVisibleItemOffset: Int,
    fadeDistancePx: Float
): Float {
    if (firstVisibleItemIndex > 0) return 1f
    if (fadeDistancePx <= 0f) return 0f
    return (firstVisibleItemOffset / fadeDistancePx).coerceIn(0f, 1f)
}

@OptIn(ExperimentalHazeApi::class)
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(32.dp),
    variant: GlassVariant = GlassVariant.Standard,
    content: @Composable () -> Unit
) {
    val castflow = CastflowTokens.colors
    val capability = rememberGlassCapability()
    val tokens = remember(castflow.appearance, variant, capability) {
        glassTokensFor(castflow.appearance, variant, capability)
    }
    val border = Brush.linearGradient(listOf(tokens.borderStart, tokens.borderEnd))
    val mainModifier = modifier
        .shadow(
            tokens.shadowElevation,
            shape,
            clip = false,
            ambientColor = tokens.shadow,
            spotColor = tokens.shadowAccent
        )
        .clip(shape)
        .glassEffect(tokens)
        .background(tokens.overlay)
        .border(tokens.borderWidth, border, shape)

    Box(mainModifier, contentAlignment = Alignment.Center) {
        if (capability == GlassCapability.Full) {
            FullTierGlassHighlight(tokens)
        }
        content()
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun Modifier.glassEffect(tokens: GlassTokens): Modifier {
    val state = LocalGlassState.current
    if (tokens.capability == GlassCapability.Scrim) {
        return background(Brush.verticalGradient(tokens.scrimStops))
    }
    val style = remember(tokens) {
        HazeDefaults.style(
            backgroundColor = tokens.backgroundColor,
            tint = HazeTint(tokens.tint),
            blurRadius = tokens.blurRadius,
            noiseFactor = 0f
        )
    }
    return hazeEffect(state, style) {
        inputScale = HazeInputScale.Fixed(tokens.inputScale)
        fallbackTint = HazeTint(tokens.tint)
    }
}

@Composable
private fun BoxScope.FullTierGlassHighlight(tokens: GlassTokens) {
    if (Build.VERSION.SDK_INT < 33) return
    val density = LocalDensity.current
    val brush = remember(tokens, density) {
        AgslFresnelBrush.create(tokens, with(density) { 1.25.dp.toPx() })
    }
    if (brush != null) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(brush)
        }
    }
}

@RequiresApi(33)
private class AgslFresnelBrush private constructor(
    private val runtimeShader: RuntimeShader,
    private val color: Color,
    private val rimWidth: Float
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        runtimeShader.setFloatUniform("size", size.width, size.height)
        runtimeShader.setFloatUniform("rimWidth", rimWidth)
        runtimeShader.setFloatUniform("light", size.width * .30f, size.height * .16f)
        runtimeShader.setFloatUniform("lightColor", color.red, color.green, color.blue, color.alpha)
        return runtimeShader
    }

    companion object {
        private const val AGSL = """
            uniform float2 size;
            uniform float rimWidth;
            uniform float2 light;
            uniform float4 lightColor;

            half4 main(float2 coord) {
                float2 uv = coord / max(size, float2(1.0));
                float edge = min(min(coord.x, size.x - coord.x), min(coord.y, size.y - coord.y));
                float rim = 1.0 - smoothstep(0.0, max(rimWidth, 0.5), edge);
                float diagonal = 1.0 - smoothstep(0.0, 0.72, abs((uv.y - uv.x * 0.34) - 0.12));
                float glow = exp(-length(coord - light) / max(size.x, size.y) * 5.0);
                float alpha = rim * (0.045 + diagonal * 0.075) + glow * 0.045;
                return half4(lightColor.rgb, clamp(alpha * lightColor.a, 0.0, 0.16));
            }
        """

        fun create(tokens: GlassTokens, rimWidth: Float): AgslFresnelBrush? = runCatching {
            AgslFresnelBrush(RuntimeShader(AGSL), tokens.borderStart, rimWidth)
        }.getOrNull()
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
fun TopScrollEdgeEffect(
    listState: LazyListState,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    val capability = rememberGlassCapability()
    val tokens = remember(backgroundColor, capability) {
        scrollEdgeTokensFor(backgroundColor, capability)
    }
    val density = LocalDensity.current
    val state = LocalGlassState.current
    val fadeDistancePx = with(density) { tokens.fadeDistance.toPx() }
    val progress by remember(listState, fadeDistancePx) {
        derivedStateOf {
            smoothStep(
                topScrollEdgeProgress(
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    fadeDistancePx
                )
            )
        }
    }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val totalHeight = statusBarTop + tokens.heightBelowStatusBar
    val blurStyle = remember(tokens) {
        HazeDefaults.style(
            backgroundColor = tokens.tint,
            tint = HazeTint(tokens.tint),
            blurRadius = tokens.blurRadius,
            noiseFactor = 0f
        )
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(totalHeight)
            .graphicsLayer { alpha = progress }
    ) {
        if (capability != GlassCapability.Scrim) {
            Box(
                Modifier
                    .fillMaxSize()
                    .hazeEffect(state, blurStyle) {
                        inputScale = HazeInputScale.Fixed(.85f)
                        progressive = HazeProgressive.verticalGradient(
                            easing = Easing { it * it * (3f - 2f * it) },
                            startIntensity = 1f,
                            endIntensity = 0f,
                            preferPerformance = capability == GlassCapability.RenderEffect
                        )
                        mask = Brush.verticalGradient(*tokens.blurMaskStops.toTypedArray())
                    }
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(*tokens.colorStops.toTypedArray()))
        )
    }
}

private fun smoothStep(value: Float): Float {
    val x = value.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

data class ArtworkColors(
    val background: Color,
    val foreground: Color,
    val playerBackground: Color = Color(0xFF615B68)
) {
    val secondary get() = foreground.copy(alpha = .64f)
}

private val artworkColors = LruCache<String, ArtworkColors>(64)

internal fun boundedPlayerBackground(dominant: Color, maxSteps: Int = 8): Color {
    var candidate = androidx.compose.ui.graphics.lerp(dominant, Color(0xFF77717C), .6f)
    if (candidate.luminance() <= .16f) return candidate
    var low = 0f
    var high = 1f
    repeat(maxSteps.coerceAtLeast(1)) {
        val fraction = (low + high) / 2f
        if (androidx.compose.ui.graphics.lerp(candidate, Color.Black, fraction).luminance() > .16f) {
            low = fraction
        } else {
            high = fraction
        }
    }
    return androidx.compose.ui.graphics.lerp(candidate, Color.Black, high)
}

@Composable
fun rememberArtworkColors(url: String): ArtworkColors {
    val context = LocalContext.current
    val result by produceState(ArtworkColors(Color(0xFFECECF0), Color.Black), url) {
        value = artworkColors.get(url) ?: ArtworkColors(Color(0xFFECECF0), Color.Black)
        if (url.isBlank()) return@produceState
        artworkColors.get(url)?.let {
            value = it
            return@produceState
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val image = context.imageLoader.execute(
                    ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
                )
                val bitmap = (image.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                val swatch = palette.vibrantSwatch ?: palette.dominantSwatch ?: return@runCatching null
                val bg = Color(swatch.rgb)
                // WCAG luminance threshold selects whichever of black/white has
                // the higher contrast. Accent saturation is kept from the cover.
                val dominant = Color(palette.dominantSwatch?.rgb ?: swatch.rgb)
                ArtworkColors(
                    bg,
                    if (bg.luminance() > .179f) Color.Black else Color.White,
                    boundedPlayerBackground(dominant)
                )
            }.getOrNull()
        }
        if (extracted != null) {
            artworkColors.put(url, extracted)
            value = extracted
        }
    }
    return result
}
