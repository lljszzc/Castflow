package dev.podcast.nativeapp

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialsTest {
    @Test
    fun playerBackgroundDarkeningIsBoundedAndMeetsContrastTarget() {
        val result = boundedPlayerBackground(androidx.compose.ui.graphics.Color.White)
        assertTrue(result.luminance() <= .16f)
        assertTrue(boundedPlayerBackground(result).luminance() <= .16f)
    }

    @Test fun apiLevelsSelectTheRequiredGlassTier() {
        assertEquals(GlassCapability.Scrim, glassCapabilityForSdk(29))
        assertEquals(GlassCapability.Scrim, glassCapabilityForSdk(30))
        assertEquals(GlassCapability.RenderEffect, glassCapabilityForSdk(31))
        assertEquals(GlassCapability.RenderEffect, glassCapabilityForSdk(32))
        assertEquals(GlassCapability.Full, glassCapabilityForSdk(33))
        assertEquals(GlassCapability.Full, glassCapabilityForSdk(37))
    }

    @Test fun legacyGlassUsesHighOpacityScrimAndNoNativeBlur() {
        CastflowAppearance.entries.forEach { appearance ->
            val tokens = glassTokensFor(appearance, GlassVariant.Standard, GlassCapability.Scrim)
            assertTrue(tokens.scrim.alpha >= .87f)
            assertTrue(tokens.scrimStops.size >= 3)
            assertTrue(tokens.scrimStops.all { it.alpha >= .6f })
            assertTrue(tokens.borderWidth.value in .5f..1f)
        }
    }

    @Test fun tunedBlurRadiiRemainStableAcrossThemes() {
        CastflowAppearance.entries.forEach { appearance ->
            assertEquals(
                25f,
                glassTokensFor(appearance, GlassVariant.Standard, GlassCapability.Full).blurRadius.value
            )
            assertEquals(
                20f,
                glassTokensFor(appearance, GlassVariant.Control, GlassCapability.Full).blurRadius.value
            )
        }
    }

    @Test fun topFadeStartsLightAndSettlesWhenContentScrolls() {
        assertEquals(0f, topScrollEdgeProgress(0, 0, 60f))
        assertEquals(.5f, topScrollEdgeProgress(0, 30, 60f))
        assertEquals(1f, topScrollEdgeProgress(0, 60, 60f))
        assertEquals(1f, topScrollEdgeProgress(1, 0, 60f))
    }

    @Test fun scrollEdgeUsesALongFeatheredTail() {
        val backgrounds = listOf(Color.White, Color(0xFF17191C), Color.Black)
        backgrounds.forEach { background ->
            listOf(GlassCapability.Scrim, GlassCapability.Full).forEach { capability ->
                val tokens = scrollEdgeTokensFor(background, capability)
                assertTrue(tokens.heightBelowStatusBar.value >= 72f)
                assertTrue(tokens.blurRadius.value < tokens.heightBelowStatusBar.value)
                assertTrue(tokens.colorStops.zipWithNext().all { (left, right) -> left.first < right.first })
                assertTrue(tokens.colorStops.all { (_, color) ->
                    color.alpha == 0f || color.red == background.red && color.green == background.green && color.blue == background.blue
                })
                if (capability == GlassCapability.Full) {
                    assertEquals(
                        listOf(0f, .45f, .78f, 1f),
                        tokens.colorStops.map { it.first }
                    )
                    listOf(.85f, .60f, .20f, 0f).forEachIndexed { index, expected ->
                        assertEquals(expected, tokens.colorStops[index].second.alpha, .002f)
                    }
                } else {
                    assertTrue(tokens.colorStops.first().second.alpha >= .96f)
                }
                assertEquals(0f, tokens.colorStops.last().second.alpha)
                assertTrue(tokens.blurMaskStops.zipWithNext().all { (left, right) -> left.first < right.first })
                assertEquals(0f, tokens.blurMaskStops.last().second.alpha)
            }
        }
    }

    @Test fun pointerGlowRadiusRemainsBoundedByTheSurface() {
        val glow = glassGlowRadius(Size(120f, 48f))
        assertTrue(glow > 48f)
        assertTrue(glow <= 120f * .72f)
    }
}
