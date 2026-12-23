package io.github.mangi.eta.ui.components

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import top.yukonga.miuix.kmp.blur.Backdrop

/** 验证采样契约，不依赖 Android Canvas；GPU 滤镜外观仍需真机验收。 */
class WallpaperCompositeBackdropTest {
    private class Source(
        private val name: String,
        private val events: MutableList<String>,
        override val offsetResidualX: Float = 0f,
        override val offsetResidualY: Float = 0f,
        override val backdropCoordinates: LayoutCoordinates? = null,
    ) : Backdrop {
        override val isCoordinatesDependent = true
        var calls = 0
        var lastDensity: Density? = null
        var lastCoordinates: LayoutCoordinates? = null
        var lastLayerBlock: (GraphicsLayerScope.() -> Unit)? = null
        var lastDownscale = 0f
        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?,
            downscaleFactor: Float,
        ) {
            events += name
            calls++
            lastDensity = density
            lastCoordinates = coordinates
            lastLayerBlock = layerBlock
            lastDownscale = downscaleFactor
        }
    }

    private fun scope(events: MutableList<String>, colors: MutableList<Color>): DrawScope =
        Proxy.newProxyInstance(DrawScope::class.java.classLoader, arrayOf(DrawScope::class.java)) { _, method, args ->
            when {
                method.name.startsWith("getSize-") -> Size(80f, 60f).packedValue
                method.name.startsWith("drawRect-") -> {
                    events += "base"
                    colors += Color((args!![0] as Long).toULong())
                    null
                }
                else -> error("Unexpected draw operation: ${method.name}")
            }
        } as DrawScope

    @Test fun missingForegroundDoesNotEnableBlurOrSampleWallpaper() {
        val events = mutableListOf<String>()
        val wallpaper = Source("wallpaper", events)
        assertNull(wallpaperCompositeBackdrop(null, wallpaper, Color.White))
        assertEquals(0, wallpaper.calls)
        assertTrue(events.isEmpty())
    }

    @Test fun noWallpaperReusesExistingOpaqueSource() {
        val foreground = Source("messages", mutableListOf())
        assertSame(foreground, wallpaperCompositeBackdrop(foreground, null, Color.White))
    }

    @Test fun identicalSourcesAreNotDrawnTwice() {
        val foreground = Source("messages", mutableListOf())
        assertSame(foreground, wallpaperCompositeBackdrop(foreground, foreground, Color.White))
    }

    @Test fun constructingCompositeDoesNotCaptureOrDrawAnyLayer() {
        val events = mutableListOf<String>()
        val foreground = Source("messages", events)
        val wallpaper = Source("wallpaper", events)
        assertTrue(wallpaperCompositeBackdrop(foreground, wallpaper, Color.White) is WallpaperCompositeBackdrop)
        assertTrue(events.isEmpty())
    }

    @Test fun completeOpaqueSceneIsComposedBeforeConsumerBlur() {
        for (base in listOf(Color.White, Color.Black, Color(0xFF465782).copy(alpha = 0.2f))) {
            val events = mutableListOf<String>()
            val colors = mutableListOf<Color>()
            val foreground = Source("messages", events)
            val wallpaper = Source("wallpaper", events)
            val source = requireNotNull(wallpaperCompositeBackdrop(foreground, wallpaper, base))
            with(source) { scope(events, colors).drawBackdrop(Density(3f), null, null, 0.25f) }
            assertEquals(listOf("base", "wallpaper", "messages"), events)
            assertEquals(listOf(base.copy(alpha = 1f)), colors)
            assertEquals(1, foreground.calls)
            assertEquals(1, wallpaper.calls)
        }
    }

    @Test fun bothSourcesUseTheSameConsumerCoordinatesAndDownscale() {
        val events = mutableListOf<String>()
        val foreground = Source("messages", events)
        val wallpaper = Source("wallpaper", events)
        val coordinates = Proxy.newProxyInstance(
            LayoutCoordinates::class.java.classLoader, arrayOf(LayoutCoordinates::class.java),
        ) { _, method, _ -> error("No coordinate inspection needed: ${method.name}") } as LayoutCoordinates
        val density = Density(2.75f)
        val transform: GraphicsLayerScope.() -> Unit = { scaleX = 1.1f }
        val source = requireNotNull(wallpaperCompositeBackdrop(foreground, wallpaper, Color.White))
        with(source) { scope(events, mutableListOf()).drawBackdrop(density, coordinates, transform, 0.125f) }
        for (child in listOf(foreground, wallpaper)) {
            assertSame(density, child.lastDensity)
            assertSame(coordinates, child.lastCoordinates)
            assertSame(transform, child.lastLayerBlock)
            assertEquals(0.125f, child.lastDownscale, 0f)
        }
    }

    @Test fun compositeUsesWallpaperBoundsInsteadOfClippingAtLocalListEdges() {
        fun coordinates(): LayoutCoordinates = Proxy.newProxyInstance(
            LayoutCoordinates::class.java.classLoader, arrayOf(LayoutCoordinates::class.java),
        ) { _, method, _ -> error("Only coordinate identity is needed: ${method.name}") } as LayoutCoordinates
        val localBounds = coordinates()
        val fullBounds = coordinates()
        val foreground = Source("messages", mutableListOf(), backdropCoordinates = localBounds)
        val wallpaper = Source("wallpaper", mutableListOf(), backdropCoordinates = fullBounds)
        val composite = requireNotNull(wallpaperCompositeBackdrop(foreground, wallpaper, Color.White))
        assertSame(fullBounds, composite.backdropCoordinates)
        val unattachedWallpaper = Source("wallpaper", mutableListOf())
        val fallback = requireNotNull(wallpaperCompositeBackdrop(foreground, unattachedWallpaper, Color.White))
        assertSame(localBounds, fallback.backdropCoordinates)
    }

    @Test fun foregroundSamplingResidualsArePreserved() {
        val foreground = Source("messages", mutableListOf(), 0.2f, 0.7f)
        val wallpaper = Source("wallpaper", mutableListOf(), 0.9f, 0.1f)
        val source = requireNotNull(wallpaperCompositeBackdrop(foreground, wallpaper, Color.Black))
        assertEquals(foreground.isCoordinatesDependent, source.isCoordinatesDependent)
        assertEquals(foreground.offsetResidualX, source.offsetResidualX, 0f)
        assertEquals(foreground.offsetResidualY, source.offsetResidualY, 0f)
    }
}
