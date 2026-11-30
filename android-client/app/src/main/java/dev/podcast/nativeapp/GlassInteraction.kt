package dev.podcast.nativeapp

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import kotlin.math.min

@Composable
fun Modifier.glassTap(onClick: () -> Unit): Modifier = glassTap(true, Role.Button, onClick)

@Composable
private fun Modifier.glassTap(enabled: Boolean, role: Role, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val capability = rememberGlassCapability()
    val appearance = CastflowTokens.colors.appearance
    val tokens = remember(appearance, capability) {
        glassTokensFor(appearance, GlassVariant.Standard, capability)
    }
    var pointer by remember { mutableStateOf<Offset?>(null) }
    val glow by animateFloatAsState(
        targetValue = if (enabled && (pressed || pointer != null)) 1f else 0f,
        animationSpec = MotionTokens.glow(),
        label = "glassGlow"
    )
    val scale by animateFloatAsState(
        if (pressed) MotionTokens.pressedScale else 1f,
        MotionTokens.press(),
        label = "glassPress"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
        .drawWithContent {
            drawContent()
            val location = pointer
            if (location != null && glow > 0f) {
                val radius = glassGlowRadius(size)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tokens.interactionGlow.copy(alpha = tokens.interactionGlow.alpha * glow),
                            Color.Transparent
                        ),
                        center = location,
                        radius = radius
                    ),
                    radius = radius,
                    center = location
                )
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val active = event.changes.firstOrNull { it.pressed }
                    pointer = active?.position
                }
            }
        }
        .clickable(
            interactionSource = interaction,
            enabled = enabled,
            role = role,
            indication = null,
            onClick = onClick
        )
}

internal fun glassGlowRadius(size: Size): Float =
    min(size.maxDimension * .72f, size.minDimension * 1.15f + 24f)

@Composable
fun GlassToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CastflowTokens.colors
    val track by animateColorAsState(
        if (checked) colors.accent else colors.controlFill,
        MotionTokens.press(),
        label = "toggleTrack"
    )
    val knobOffset by animateDpAsState(
        if (checked) 23.dp else 3.dp,
        MotionTokens.press(),
        label = "toggleKnob"
    )
    Box(
        modifier
            .width(52.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(track)
            .border(
                .75.dp,
                if (checked) colors.accent.copy(alpha = .55f) else colors.glassBorder,
                CircleShape
            )
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .glassTap(true, Role.Switch) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(knobOffset.roundToPx(), 0) }
                .size(26.dp)
                .shadow(2.dp, CircleShape, ambientColor = colors.shadow, spotColor = colors.shadow)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
fun SoftTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier.clip(RoundedCornerShape(20.dp))
            .glassTap(enabled, Role.Button, onClick)
            .alpha(if (enabled) 1f else .4f)
            .sizeIn(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
            content()
        }
    }
}

@Composable
fun SoftIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else .35f)
            .glassTap(enabled, Role.Button, onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun SoftFilledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier.glassTap(enabled, Role.Button, onClick)
            .clip(RoundedCornerShape(26.dp))
            .background(if (enabled) colors.containerColor else colors.disabledContainerColor)
            .sizeIn(minHeight = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) colors.contentColor else colors.disabledContentColor
        ) {
            content()
        }
    }
}
