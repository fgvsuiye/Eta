package io.github.mangi.eta.ui.components.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskSegmentSweepTest {
    @Test fun originalBarHeightAndMeteorCadenceAreRestored() {
        assertEquals(5, TaskSegmentHeightDp)
        assertEquals(1_900, TaskSegmentMeteorDurationMillis)
    }

    @Test fun meteorLightIsBroadInsideTheUnchangedFiveDpBar() {
        for (width in listOf(1f, 5f, 24f, 120f, 500f)) {
            for (density in listOf(1f, 1.5f, 2f, 3f, 4f)) {
                val h = TaskSegmentHeightDp * density
                val g = requireNotNull(taskSegmentSweepGeometry(width * density, h, 0.5f))
                assertEquals(h * 0.84f, g.coreRadius * 2f, 0.00001f)
                assertEquals(h * 0.88f, g.tailHalfHeight * 2f, 0.00001f)
                assertTrue(g.coreRadius > h * 0.34f) // 原流星点半径为 0.34h
                assertTrue(g.tailHalfHeight > h * 0.34f * 0.65f) // 原细尾
                assertTrue(g.coreRadius <= h / 2f)
                assertTrue(g.tailHalfHeight <= h / 2f)
                assertTrue(g.haloRadius > h / 2f) // halo 由 Canvas 圆角裁剪，覆盖条内厚度
            }
        }
    }

    @Test fun seamIsDarkAndCenterHasFullStrength() {
        assertEquals(0f, taskSegmentSweepEnvelope(0f), 0f)
        assertEquals(0f, taskSegmentSweepEnvelope(1f), 0f)
        assertEquals(1f, taskSegmentSweepEnvelope(0.16f), 0.00001f)
        assertEquals(1f, taskSegmentSweepEnvelope(0.5f), 0f)
        assertEquals(1f, taskSegmentSweepEnvelope(0.84f), 0.00001f)
    }

    @Test fun envelopeIsBoundedAndSymmetric() {
        for (i in 0..1000) {
            val phase = i / 1000f
            val strength = taskSegmentSweepEnvelope(phase)
            assertTrue(strength in 0f..1f)
            assertEquals(strength, taskSegmentSweepEnvelope(1f - phase), 0.00001f)
        }
    }

    @Test fun envelopeFadesSmoothlyInsteadOfFlashingAtTheSeam() {
        val edge = taskSegmentSweepEnvelope(0.0001f)
        assertTrue(edge > 0f)
        assertTrue(edge < 0.00001f)
        assertEquals(0.5f, taskSegmentSweepEnvelope(0.08f), 0.00001f)
        var previous = 0f
        for (i in 0..160) {
            val next = taskSegmentSweepEnvelope(i / 1000f)
            assertTrue(next >= previous)
            previous = next
        }
    }

    @Test fun invalidOrOutOfRangePhasesCannotCreateLight() {
        for (phase in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f, 2f)) {
            assertEquals(0f, taskSegmentSweepEnvelope(phase), 0f)
            assertEquals(null, taskSegmentSweepGeometry(120f, 5f, phase))
        }
    }

    @Test fun entireGlowIsOffscreenAtBothEndsForNarrowAndWideSegments() {
        for (width in listOf(1f, 4f, 8f, 24f, 48f, 120f, 500f)) {
            for (height in listOf(5f, 10f, 15f, 20f)) {
                val start = requireNotNull(taskSegmentSweepGeometry(width, height, 0f))
                val end = requireNotNull(taskSegmentSweepGeometry(width, height, 1f))
                assertTrue(start.headX + start.haloRadius <= 0.0001f)
                assertTrue(start.coreRadius < start.haloRadius)
                assertTrue(end.tailStartX >= width - 0.0001f)
                assertTrue(end.headX - end.haloRadius >= width - 0.0001f)
                assertEquals(0f, start.strength, 0f)
                assertEquals(0f, end.strength, 0f)
            }
        }
    }

    @Test fun geometryRemainsBroadAndMovesForwardWithoutJumping() {
        for (width in listOf(4f, 24f, 120f, 500f)) {
            var previous = Float.NEGATIVE_INFINITY
            for (i in 0..1000) {
                val geometry = requireNotNull(taskSegmentSweepGeometry(width, 5f, i / 1000f))
                assertTrue(geometry.headX > previous)
                assertTrue(geometry.tailLength in width * 0.58f..width * 0.88f)
                assertEquals(5.5f, geometry.haloRadius, 0.00001f)
                assertEquals(2.1f, geometry.coreRadius, 0.00001f)
                assertEquals(2.2f, geometry.tailHalfHeight, 0.00001f)
                assertTrue(geometry.strength in 0f..1f)
                previous = geometry.headX
            }
        }
    }

    @Test fun taperedTailEndsExactlyAtMeteorHead() {
        for (width in listOf(1f, 4f, 8f, 24f, 48f, 120f, 500f)) {
            val g = requireNotNull(taskSegmentSweepGeometry(width, 5f, 0.5f))
            assertTrue(g.tailStartX < g.headX)
            assertEquals(g.headX, g.tailStartX + g.tailLength, 0.0001f)
        }
    }

    @Test fun geometryScalesWithDensityWithoutChangingEnvelope() {
        val base = requireNotNull(taskSegmentSweepGeometry(120f, 5f, 0.08f))
        for (density in listOf(1.5f, 2f, 3f, 4f)) {
            val scaled = requireNotNull(taskSegmentSweepGeometry(120f * density, 5f * density, 0.08f))
            assertEquals(base.headX * density, scaled.headX, 0.0001f)
            assertEquals(base.tailLength * density, scaled.tailLength, 0.0001f)
            assertEquals(base.haloRadius * density, scaled.haloRadius, 0.0001f)
            assertEquals(base.coreRadius * density, scaled.coreRadius, 0.0001f)
            assertEquals(base.tailHalfHeight * density, scaled.tailHalfHeight, 0.0001f)
            assertEquals(base.strength, scaled.strength, 0f)
        }
    }

    @Test fun invalidSizesNeverReachGradientDrawing() {
        for (value in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals(null, taskSegmentSweepGeometry(value, 5f, 0.5f))
            assertEquals(null, taskSegmentSweepGeometry(120f, value, 0.5f))
        }
        assertEquals(null, taskSegmentSweepGeometry(Float.MAX_VALUE, Float.MAX_VALUE, 0.5f))
    }

    @Test fun envelopeHasNoSlopeJumpAtFadePlateau() {
        val epsilon = 0.0001f
        for (phase in listOf(0.16f, 0.84f)) {
            val center = taskSegmentSweepEnvelope(phase)
            val leftSlope = (center - taskSegmentSweepEnvelope(phase - epsilon)) / epsilon
            val rightSlope = (taskSegmentSweepEnvelope(phase + epsilon) - center) / epsilon
            assertTrue(kotlin.math.abs(leftSlope) < 0.02f)
            assertTrue(kotlin.math.abs(rightSlope) < 0.02f)
        }
    }
}
