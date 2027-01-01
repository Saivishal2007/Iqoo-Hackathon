package com.frameguide.app.vision

import android.graphics.RectF
import org.junit.Assert.*
import org.junit.Test

class ImageCoordinatesTest {

    private fun makeRect(l: Float, t: Float, r: Float, b: Float): RectF {
        val rect = RectF()
        rect.left = l
        rect.top = t
        rect.right = r
        rect.bottom = b
        return rect
    }

    @Test
    fun testRotationNormalization() {
        assertEquals(0, ImageCoordinates.normalizeRotation(0))
        assertEquals(90, ImageCoordinates.normalizeRotation(90))
        assertEquals(180, ImageCoordinates.normalizeRotation(180))
        assertEquals(270, ImageCoordinates.normalizeRotation(270))
        assertEquals(0, ImageCoordinates.normalizeRotation(360))
        assertEquals(90, ImageCoordinates.normalizeRotation(450))
        assertEquals(270, ImageCoordinates.normalizeRotation(-90))
        assertEquals(180, ImageCoordinates.normalizeRotation(-180))
        assertEquals(90, ImageCoordinates.normalizeRotation(-270))

        // Tolerant boundary clustering
        assertEquals(0, ImageCoordinates.normalizeRotation(10))
        assertEquals(90, ImageCoordinates.normalizeRotation(85))
        assertEquals(90, ImageCoordinates.normalizeRotation(95))
        assertEquals(180, ImageCoordinates.normalizeRotation(175))
        assertEquals(270, ImageCoordinates.normalizeRotation(265))
    }

    @Test
    fun testSpecificRotationPointMappings() {
        val u = 0.2f
        val v = 0.3f

        // 0 deg
        val p0 = ImageCoordinates.uprightToBufferNorm(u, v, 0)
        assertEquals(0.2f, p0.first, 0.001f)
        assertEquals(0.3f, p0.second, 0.001f)

        // 90 deg: uBuf = vUp, vBuf = 1 - uUp
        val p90 = ImageCoordinates.uprightToBufferNorm(u, v, 90)
        assertEquals(0.3f, p90.first, 0.001f)
        assertEquals(0.8f, p90.second, 0.001f)

        // 180 deg: uBuf = 1 - uUp, vBuf = 1 - vUp
        val p180 = ImageCoordinates.uprightToBufferNorm(u, v, 180)
        assertEquals(0.8f, p180.first, 0.001f)
        assertEquals(0.7f, p180.second, 0.001f)

        // 270 deg: uBuf = 1 - vUp, vBuf = uUp
        val p270 = ImageCoordinates.uprightToBufferNorm(u, v, 270)
        assertEquals(0.7f, p270.first, 0.001f)
        assertEquals(0.2f, p270.second, 0.001f)
    }

    @Test
    fun testPointRoundTripIdentityAllRotations() {
        val testPoints = listOf(
            Pair(0f, 0f),
            Pair(1f, 1f),
            Pair(0.5f, 0.5f),
            Pair(0.25f, 0.75f),
            Pair(0.12f, 0.88f)
        )
        val rotations = listOf(0, 90, 180, 270)

        for (rot in rotations) {
            for ((u, v) in testPoints) {
                val (bufU, bufV) = ImageCoordinates.uprightToBufferNorm(u, v, rot)
                val (reconstructedU, reconstructedV) = ImageCoordinates.bufferToUprightNorm(bufU, bufV, rot)

                assertEquals("Failed U round-trip at rot=$rot for ($u,$v)", u, reconstructedU, 0.001f)
                assertEquals("Failed V round-trip at rot=$rot for ($u,$v)", v, reconstructedV, 0.001f)
            }
        }
    }

    @Test
    fun testRectMappingAllRotations() {
        val upright = makeRect(0.2f, 0.3f, 0.6f, 0.7f)
        val rotations = listOf(0, 90, 180, 270)

        for (rot in rotations) {
            val bufRect = ImageCoordinates.uprightToBufferRect(upright, rot)

            // Bounds must be valid, non-inverted, and within [0..1]
            assertTrue("left <= right at rot=$rot", bufRect.left <= bufRect.right)
            assertTrue("top <= bottom at rot=$rot", bufRect.top <= bufRect.bottom)
            assertTrue("left in [0..1]", bufRect.left in 0f..1f)
            assertTrue("right in [0..1]", bufRect.right in 0f..1f)
            assertTrue("top in [0..1]", bufRect.top in 0f..1f)
            assertTrue("bottom in [0..1]", bufRect.bottom in 0f..1f)

            // Area must be preserved (rotation is an isometric transformation of normalized area)
            val uprightArea = (upright.right - upright.left) * (upright.bottom - upright.top)
            val bufArea = (bufRect.right - bufRect.left) * (bufRect.bottom - bufRect.top)
            assertEquals("Area should be preserved at rot=$rot", uprightArea, bufArea, 0.001f)

            // Invert back to upright
            val reconstructed = ImageCoordinates.bufferToUprightRect(bufRect, rot)
            assertEquals("Reconstructed left at rot=$rot", upright.left, reconstructed.left, 0.001f)
            assertEquals("Reconstructed top at rot=$rot", upright.top, reconstructed.top, 0.001f)
            assertEquals("Reconstructed right at rot=$rot", upright.right, reconstructed.right, 0.001f)
            assertEquals("Reconstructed bottom at rot=$rot", upright.bottom, reconstructed.bottom, 0.001f)
        }
    }

    @Test
    fun testDisplayMappingFrontAndBackCamera() {
        val upright = makeRect(0.15f, 0.20f, 0.45f, 0.60f)

        // Front camera (mirrored horizontally)
        val frontDisplay = ImageCoordinates.uprightToDisplayRect(upright, isFrontCamera = true)
        assertEquals(1f - 0.45f, frontDisplay.left, 0.001f) // 0.55
        assertEquals(0.20f, frontDisplay.top, 0.001f)
        assertEquals(1f - 0.15f, frontDisplay.right, 0.001f) // 0.85
        assertEquals(0.60f, frontDisplay.bottom, 0.001f)

        // Back camera (unmirrored)
        val backDisplay = ImageCoordinates.uprightToDisplayRect(upright, isFrontCamera = false)
        assertEquals(upright.left, backDisplay.left, 0.001f)
        assertEquals(upright.top, backDisplay.top, 0.001f)
        assertEquals(upright.right, backDisplay.right, 0.001f)
        assertEquals(upright.bottom, backDisplay.bottom, 0.001f)

        // Inverse mapping
        val unmirrored = ImageCoordinates.displayToUprightRect(frontDisplay, isFrontCamera = true)
        assertEquals(upright.left, unmirrored.left, 0.001f)
        assertEquals(upright.right, unmirrored.right, 0.001f)
    }

    @Test
    fun testEmptyAndInvalidBoundsSafety() {
        val emptyRect = makeRect(0f, 0f, 0f, 0f)
        val bufEmpty = ImageCoordinates.uprightToBufferRect(emptyRect, 90)
        assertEquals(0f, bufEmpty.left, 0.001f)
        assertEquals(0f, bufEmpty.right, 0.001f)

        // Out of bounds clamped safely
        val outOfBounds = makeRect(-0.5f, -0.2f, 1.5f, 1.2f)
        val bufClamped = ImageCoordinates.uprightToBufferRect(outOfBounds, 90)
        assertEquals(0f, bufClamped.left, 0.001f)
        assertEquals(0f, bufClamped.top, 0.001f)
        assertEquals(1f, bufClamped.right, 0.001f)
        assertEquals(1f, bufClamped.bottom, 0.001f)
    }
}
