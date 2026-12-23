package io.github.mangi.eta.ui.components.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import top.yukonga.miuix.kmp.blur.Backdrop
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatMessageSurfaceStyle
import io.github.mangi.eta.ui.components.chatBackdropColor
import io.github.mangi.eta.ui.components.chat.shell.resolveChatCardSurface
import io.github.mangi.eta.ui.components.chat.shell.needsWallpaperGlass
import io.github.mangi.eta.ui.screens.settings.sliderTrackFraction
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ChatCardSurfaceTest {
    private val photo = ChatBackgroundSettings(
        type = ChatBackgroundType.CUSTOM_IMAGE,
        surfaceStyle = ChatMessageSurfaceStyle.TRANSLUCENT_CARD,
    )

    @Test fun pageAndListKeepWallpaperVisibleAcrossCardStyles() {
        val pixel = Color(0xFF9A3078)
        for (type in ChatBackgroundType.entries) for (style in ChatMessageSurfaceStyle.entries) {
            for (alpha in listOf(0f, 0.5f, 1f)) for (dark in listOf(false, true)) {
                val settings = photo.copy(type = type, surfaceStyle = style, cardAlpha = alpha)
                val surface = if (dark) Color.Black else Color.White
                val page = chatBackdropColor(type != ChatBackgroundType.NONE, surface)
                val list = chatBackdropColor(settings.type != ChatBackgroundType.NONE, surface)
                val expected = if (type == ChatBackgroundType.NONE) surface else pixel
                assertEquals(expected, list.compositeOver(page.compositeOver(pixel)))
            }
        }
    }

    @Test fun wallpaperGlassUsesOnlyTheSuppliedLayerAtIntermediateOpacity() {
        val wallpaper = object : Backdrop {
            override val isCoordinatesDependent = true
            override fun DrawScope.drawBackdrop(
                density: Density,
                coordinates: LayoutCoordinates?,
                layerBlock: (GraphicsLayerScope.() -> Unit)?,
                downscaleFactor: Float,
            ) = error("Resolving a card must not draw its source")
        }
        for (type in ChatBackgroundType.entries) for (dark in listOf(false, true)) {
            for (alpha in listOf(0f, 0.35f, 0.70126647f, 0.92f, 1f)) {
                val saved = photo.copy(type = type, cardAlpha = alpha)
                val card = requireNotNull(resolveChatCardSurface(saved, dark, wallpaper))
                val useGlass = type != ChatBackgroundType.NONE && alpha > 0f && alpha < 1f
                assertEquals(useGlass, card.useGlass)
                assertSame(if (useGlass) wallpaper else null, card.backdrop)
                assertEquals(alpha, card.fill.alpha, 0.002f)
            }
        }
    }

    @Test fun darkFallbackIsLighterAndKeepsLightTextReadable() {
        for (type in ChatBackgroundType.entries) {
            val card = requireNotNull(resolveChatCardSurface(photo.copy(type = type, cardAlpha = 0.7f), true))
            val old = if (type == ChatBackgroundType.NONE) Color(0xFF303137) else Color(0xFF18191D)
            val base = card.fill.copy(alpha = 1f)
            assertTrue(base.luminance() > old.luminance())
            assertTrue((Color(0xFFF2F2F2).luminance() + 0.05f) / (base.luminance() + 0.05f) >= 4.5f)
        }
    }

    @Test fun missingWallpaperLayerUsesTintWithoutSceneFallback() {
        val saved = photo.copy(cardAlpha = 0.8516055f)
        assertTrue(saved.needsWallpaperGlass())
        val card = requireNotNull(resolveChatCardSurface(saved, false))
        assertFalse(card.useGlass)
        assertNull(card.backdrop)
        assertEquals(saved.cardAlpha, card.fill.alpha, 0.002f)
    }

    @Test fun onlyIntermediateTranslucentCardsUseWallpaperGlass() {
        for (type in ChatBackgroundType.entries) for (style in ChatMessageSurfaceStyle.entries) {
            for (alpha in listOf(0f, 0.5f, 1f)) {
                val settings = photo.copy(type = type, surfaceStyle = style, cardAlpha = alpha)
                assertEquals(type != ChatBackgroundType.NONE && style == ChatMessageSurfaceStyle.TRANSLUCENT_CARD && alpha == 0.5f,
                    settings.needsWallpaperGlass())
            }
        }
    }

    @Test fun plainBackgroundKeepsNativeDefaultAndSupportsNoCard() {
        for (dark in listOf(false, true)) {
            assertNull(resolveChatCardSurface(ChatBackgroundSettings(), dark))
            val clear = ChatBackgroundSettings(surfaceStyle = ChatMessageSurfaceStyle.TRANSPARENT)
            val card = requireNotNull(resolveChatCardSurface(clear, dark))
            assertFalse(card.hasCard)
            assertEquals(Color.Transparent, card.fill)
        }
    }

    @Test fun plainTranslucentCardRespectsSavedOpacityWithoutWallpaper() {
        for (dark in listOf(false, true)) for (alpha in listOf(0f, 0.35f, 1f)) {
            val settings = photo.copy(type = ChatBackgroundType.NONE, cardAlpha = alpha)
            val saved = Json.encodeToString(ChatBackgroundSettings.serializer(), settings)
            val restored = Json.decodeFromString<ChatBackgroundSettings>(saved)
            val card = requireNotNull(resolveChatCardSurface(restored, dark))
            assertTrue(card.hasCard)
            assertFalse(card.useGlass)
            assertNull(card.backdrop)
            assertEquals(alpha, card.fill.alpha, 0.002f)
            if (alpha == 0f) assertEquals(Color.Transparent, card.border)
            val page = if (dark) Color.Black else Color.White
            if (alpha > 0f) assertNotEquals(page, card.fill.compositeOver(page))
        }
    }

    @Test fun noCardIsTransparentWithoutGlassFallback() {
        val card = requireNotNull(resolveChatCardSurface(photo.copy(surfaceStyle = ChatMessageSurfaceStyle.TRANSPARENT), true))
        assertFalse(card.hasCard)
        assertEquals(Color.Transparent, card.fill)
        assertEquals(Color.Transparent, card.border)
    }

    @Test fun solidIgnoresLastSliderValue() {
        val settings = photo.copy(surfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD, cardAlpha = 0f)
        for (dark in listOf(false, true)) assertEquals(1f, resolveChatCardSurface(settings, dark)!!.fill.alpha, 0f)
    }

    @Test fun backgroundAndThemeDoNotChangeOpacity() {
        for (dark in listOf(false, true)) for (alpha in listOf(-1f, 0f, 0.3f, 0.7f, 1f, 2f)) {
            val settings = photo.copy(cardAlpha = alpha)
            val card = resolveChatCardSurface(settings, dark)!!
            assertEquals(alpha.coerceIn(0f, 1f), card.fill.alpha, 0.002f)
            assertEquals(card, resolveChatCardSurface(settings.copy(type = ChatBackgroundType.PRESET_GRADIENT), dark))
        }
    }

    @Test fun zeroShowsUnmodifiedWallpaperWithoutOutline() {
        val wall = Color(0xFF9A3078)
        val card = resolveChatCardSurface(photo.copy(cardAlpha = 0f), false)!!
        assertEquals(wall, card.fill.compositeOver(wall))
        assertEquals(0f, card.border.alpha, 0f)
    }

    @Test fun savedPhotoSettingsPreserveWallpaperContribution() {
        val saved = Json.decodeFromString<ChatBackgroundSettings>(
            """{"type":"CUSTOM_IMAGE","surfaceStyle":"TRANSLUCENT_CARD","dimAlpha":0.073783636,"cardAlpha":0.70126647}""",
        )
        for (dark in listOf(true, false)) {
            val fill = resolveChatCardSurface(saved, dark)!!.fill
            val difference = fill.compositeOver(Color.White).red - fill.compositeOver(Color.Black).red
            assertEquals(1f - saved.cardAlpha, difference, 0.005f)
            assertEquals(fill, resolveChatCardSurface(saved.copy(dimAlpha = 0f, blurDp = 24f), dark)!!.fill)
        }
    }

    @Test fun trackUsesKnobCentersIncludingEndpoints() {
        for ((x, expected) in listOf(0f to 0f, 9f to 0f, 59f to 0.5f, 79f to 0.7f, 109f to 1f, 118f to 1f)) {
            assertEquals(expected, sliderTrackFraction(x, 118f, 9f), 0.0001f)
        }
    }
}
