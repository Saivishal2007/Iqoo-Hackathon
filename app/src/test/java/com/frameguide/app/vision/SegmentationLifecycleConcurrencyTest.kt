package com.frameguide.app.vision

import android.graphics.RectF
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

class SegmentationLifecycleConcurrencyTest {

    private fun makeRect(l: Float, t: Float, r: Float, b: Float): RectF {
        val rect = RectF()
        rect.left = l
        rect.top = t
        rect.right = r
        rect.bottom = b
        return rect
    }

    private fun createTrackingImageProxy(closeCounter: AtomicInteger): ImageProxy {
        val imageInfo = Proxy.newProxyInstance(
            ImageInfo::class.java.classLoader,
            arrayOf(ImageInfo::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getRotationDegrees" -> 0
                "getTimestamp" -> 1000L
                else -> null
            }
        } as ImageInfo

        return Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader,
            arrayOf(ImageProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "close" -> {
                    closeCounter.incrementAndGet()
                    null
                }
                "getImageInfo" -> imageInfo
                "getImage" -> null
                else -> null
            }
        } as ImageProxy
    }

    @Test
    fun testSegmentationLockPreventsConcurrentInference() {
        val provider = PersonMaskProvider()

        // If segmenter is available on this environment
        if (provider.isSegmentationAvailable()) {
            assertTrue("Provider should be idle initially", provider.isIdle())
            assertTrue("First acquisition must succeed", provider.tryAcquireSegmentation())

            // Lock is now held
            assertFalse("Provider should not be idle while segmenting", provider.isIdle())
            assertFalse("Second concurrent acquisition must be rejected", provider.tryAcquireSegmentation())
        }
    }

    @Test
    fun testClosedProviderRejectsSegmentation() {
        val provider = PersonMaskProvider()
        provider.close()

        assertFalse("Closed provider must report unavailable", provider.isSegmentationAvailable())
        assertFalse("Closed provider must reject segmentation acquisition", provider.tryAcquireSegmentation())
        assertFalse("Closed provider must not report idle", provider.isIdle())
    }

    @Test
    fun testGeometryFallbackProducesSafeValidMaskWhenUnavailable() {
        val provider = PersonMaskProvider()
        val face = makeRect(0.3f, 0.2f, 0.7f, 0.6f)

        val fallback = provider.generateGeometryFallback(
            gridRows = 32,
            gridCols = 32,
            faceBoundsNormalized = face,
            capability = SegmentationCapability.SEGMENTATION_UNAVAILABLE
        )

        assertNotNull(fallback)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, fallback.maskMode)
        assertEquals(MaskQuality.VALID, fallback.maskQuality)
        assertTrue("Person coverage should be non-zero", fallback.personCoverage > 0f)
        assertTrue("Dilated mask grid should have 32 rows", fallback.dilatedMaskGrid.size == 32)
        assertTrue("Dilated mask grid should have 32 cols", fallback.dilatedMaskGrid[0].size == 32)

        // Head region must be marked as subject
        val midRow = (fallback.dilatedMaskGrid.size * 0.4f).toInt()
        val midCol = (fallback.dilatedMaskGrid[0].size * 0.5f).toInt()
        assertTrue("Face center block should be subject in fallback", fallback.dilatedMaskGrid[midRow][midCol])
    }

    @Test
    fun testNullFaceFallbackProducesEmptyMaskSafely() {
        val provider = PersonMaskProvider()

        val fallback = provider.generateGeometryFallback(
            gridRows = 32,
            gridCols = 32,
            faceBoundsNormalized = null,
            capability = SegmentationCapability.SEGMENTATION_UNAVAILABLE
        )

        assertNotNull(fallback)
        assertEquals(MaskMode.GEOMETRY_FALLBACK, fallback.maskMode)
        assertEquals(MaskQuality.INVALID, fallback.maskQuality)
        assertEquals(0f, fallback.personCoverage, 0.001f)
    }

    @Test
    fun testFrameAnalyzerClosedStateRejectsAndClosesIncomingFrames() {
        var stateReceived = false
        val analyzer = FrameAnalyzer(isFrontCamera = true) {
            stateReceived = true
        }

        analyzer.close()

        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount)

        // Analyze on closed analyzer
        analyzer.analyze(proxy)

        assertEquals("Closed analyzer must immediately close the ImageProxy", 1, closeCount.get())
        assertFalse("Closed analyzer must not emit new state", stateReceived)
    }
}
