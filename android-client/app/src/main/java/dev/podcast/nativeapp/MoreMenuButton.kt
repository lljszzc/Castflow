package dev.podcast.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable fun MoreMenuButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = CastflowTokens.colors
    val description = localizedString("更多")
    Box(modifier.size(48.dp).semantics { contentDescription = description }.glassTap(onClick),contentAlignment = Alignment.Center) {
        Glass(Modifier.size(40.dp), shape = CircleShape, variant = GlassVariant.Control) {
            Canvas(Modifier.size(20.dp)) {
                val radius = 1.8.dp.toPx()
                listOf(4f,10f,16f).forEach { y -> drawCircle(colors.text,radius,androidx.compose.ui.geometry.Offset(size.width/2f,y.dp.toPx())) }
            }
        }
    }
}
