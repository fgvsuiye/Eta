package io.github.mangi.eta.ui.components

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.components.chat.ChatInputPopupMargin
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusPopupBoundsTest {
    private val phone = Density(3f)
    private val safe = IntRect(0, 90, 1080, 2320)
    private val composer = IntRect(42, 1900, 1038, 2250)

    @Test fun phoneMatchesTaskEdgesAndBottomGap() {
        val panel = requireNotNull(phone.statusPopupBounds(composer, safe, 2400))
        assertEquals(IntRect(42, 628, 1038, 1876), panel)
        assertEquals(panel.left, 1080 - panel.right)
        assertEquals(8.dp, ChatInputPopupMargin)
    }

    @Test fun keyboardAndAttachmentsShrinkThePanelFromTheTop() {
        val keyboard = safe.copy(bottom = 1400)
        for (top in listOf(1040, 950, 780)) {
            val input = composer.copy(top = top, bottom = 1370)
            val panel = requireNotNull(phone.statusPopupBounds(input, keyboard, 2400))
            assertEquals(126, panel.top)
            assertEquals(input.top - 24, panel.bottom)
            assertEquals(input.width, panel.width)
        }
    }

    @Test fun imeInsetsCanArriveBeforeTheNewInputBounds() {
        val panel = requireNotNull(phone.statusPopupBounds(composer, safe.copy(bottom = 1320), 2400))
        assertEquals(1296, panel.bottom)
    }

    @Test fun wideDockedPaneCentersWithinTheChatColumn() {
        val pane = IntRect(750, 1200, 2301, 1500)
        val panel = requireNotNull(Density(2f).statusPopupBounds(pane, IntRect(80, 64, 2400, 1550), 1600))
        assertEquals(1120, panel.width)
        assertEquals(pane.top - 16, panel.bottom)
        assertTrue(abs((panel.left - pane.left) - (pane.right - panel.right)) <= 1)
    }

    @Test fun landscapeStaysInsideCutoutAndNavigationInsets() {
        val input = IntRect(40, 740, 2360, 1050)
        val panel = requireNotNull(phone.statusPopupBounds(input, IntRect(135, 0, 2345, 1080), 1080))
        assertEquals(400, panel.left)
        assertEquals(2080, panel.right)
        assertEquals(670, panel.height)
        assertEquals(716, panel.bottom)
    }

    @Test fun scaledDensityUsesTheSamePixelRoundingAsTheChecklist() {
        for (scale in listOf(1.25f, 2.0625f, 2.625f, 2.8125f, 3.5f, 4.125f)) {
            with(Density(scale)) {
                val panel = requireNotNull(statusPopupBounds(composer, safe, 2400))
                assertEquals(composer.top - ChatInputPopupMargin.roundToPx(), panel.bottom)
                assertEquals(panel.width, panel.width.toDp().roundToPx())
                assertEquals(panel.height, panel.height.toDp().roundToPx())
            }
        }
    }

    @Test fun noSpaceOrMissingCoordinatesDoesNotCoverTheComposer() {
        assertNull(phone.statusPopupBounds(IntRect.Zero, safe, 2400))
        assertNull(phone.statusPopupBounds(composer.copy(top = 149), safe, 2400))
        assertNull(phone.statusPopupBounds(composer, safe.copy(left = 1040), 2400))
    }
}
