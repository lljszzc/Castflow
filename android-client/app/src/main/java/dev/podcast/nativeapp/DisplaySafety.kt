package dev.podcast.nativeapp
import android.os.Build
import android.view.WindowInsets as NativeWindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.*
import kotlin.math.*

object DisplaySafety {
    /** Circular screen corner clearance at the floating dock's inset. Units may be px or dp. */
    fun lift(radius: Float, horizontal: Float, navigation: Float, minimum: Float, margin: Float): Float {
        val r = radius.coerceAtLeast(0f)
        val x = horizontal.coerceIn(0f,r)
        val corner = if(r == 0f) 0f else r - sqrt((r*r-(r-x)*(r-x)).coerceAtLeast(0f))
        return max(minimum,max(navigation+margin,corner+margin))
    }
}
@Composable fun dockBottomLift(): Dp {
    val view = LocalView.current
    val density = LocalDensity.current
    val navigation = WindowInsets.navigationBars.getBottom(density)
    val safeBottom = WindowInsets.safeDrawing.getBottom(density)
    val native = view.rootWindowInsets
    val radius = if (Build.VERSION.SDK_INT >= 31) {
        PlatformRoundedCornersApi31.bottomRadius(native)
    } else {
        0
    }
    return with(density) { DisplaySafety.lift(radius.toFloat(),16.dp.toPx(),max(navigation,safeBottom).toFloat(),16.dp.toPx(),6.dp.toPx()).toDp() }
}

@Composable
fun screenCornerRadii(fallbackRadiusPx: Float): List<Float> {
    val native = LocalView.current.rootWindowInsets
    return remember(native, fallbackRadiusPx) {
        if (Build.VERSION.SDK_INT >= 31) {
            PlatformRoundedCornersApi31.radii(native, fallbackRadiusPx)
        } else {
            List(4) { fallbackRadiusPx }
        }
    }
}

@androidx.annotation.RequiresApi(31)
private object PlatformRoundedCornersApi31 {
    fun radii(insets: NativeWindowInsets?, fallback: Float): List<Float> =
        (0..3).map { insets?.getRoundedCorner(it)?.radius?.toFloat() ?: fallback }

    fun bottomRadius(insets: NativeWindowInsets?): Int = max(
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0,
        insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
    )
}
