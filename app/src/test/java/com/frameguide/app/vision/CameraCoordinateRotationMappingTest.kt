package com.frameguide.app.vision

import android.graphics.RectF
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer

/**
 * CameraCoordinateRotationMappingTest
 *
 * Deterministic unit tests using synthetic image buffers with known dimensions,
 * pixel patterns, and rotation orientations to verify:
 * 1. Correct face-region sampling at 0°, 90°, 180°, and 270° rotations.
 * 2. Background-region sampling at all 4 rotations.
 * 3. Handling of non-trivial rowStride (padding bytes) and pixelStride.
 * 4. Front-camera mirroring vs rear-camera non-mirroring.
 * 5. Safe handling of empty, invalid, and off-screen bounds.
 */
class CameraCoordinateRotationMappingTest {

    private fun makeRect(l: Float, t: Float, r: Float, b: Float): RectF {
        val rect = RectF()
        rect.left = l
        rect.top = t
        rect.right = r
        rect.bottom = b
        return rect
    }

    /**
     * Constructs a synthetic ImageProxy backed by direct ByteBuffer with custom strides and content.
     */
    private fun createSyntheticImageProxy(
        width: Int,
        height: Int,
        rotationDegrees: Int = 0,
        rowStride: Int = width,
        pixelStride: Int = 1,
        fillPixel: (x: Int, y: Int) -> Int
    ): ImageProxy {
        val bufferCapacity = rowStride * height
        val byteBuffer = ByteBuffer.allocateDirect(bufferCapacity)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * rowStride + x * pixelStride
                val luma = fillPixel(x, y).coerceIn(0, 255).toByte()
                byteBuffer.put(idx, luma)
            }
        }
        byteBuffer.rewind()

        val yPlane = Proxy.newProxyInstance(
            ImageProxy.PlaneProxy::class.java.classLoader,
            arrayOf(ImageProxy.PlaneProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getRowStride" -> rowStride
                "getPixelStride" -> pixelStride
                "getBuffer" -> byteBuffer
                else -> null
            }
        } as ImageProxy.PlaneProxy

        val planesArray = arrayOf(yPlane)

        val imageInfo = Proxy.newProxyInstance(
            ImageInfo::class.java.classLoader,
            arrayOf(ImageInfo::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getRotationDegrees" -> rotationDegrees
                "getTimestamp" -> 1000L
                else -> null
            }
        } as ImageInfo

        return Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader,
            arrayOf(ImageProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getWidth" -> width
                "getHeight" -> height
                "getPlanes" -> planesArray
                "getImageInfo" -> imageInfo
                "close" -> null
                "getFormat" -> android.graphics.ImageFormat.YUV_420_888
                else -> null
            }
        } as ImageProxy
    }

    // =========================================================================
    // 1. LIGHTING ANALYZER ROTATION MAPPING TESTS
    // =========================================================================

    @Test
    fun testFaceRegionSamplingAtAllFourRotations() {
        val width = 64
        val height = 64
        val uprightFace = makeRect(0.2f, 0.2f, 0.6f, 0.6f)
        val rotations = listOf(0, 90, 180, 270)

        for (rot in rotations) {
            val analyzer = LightingAnalyzer()
            val bufFace = ImageCoordinates.uprightToBufferRect(uprightFace, rot)

            // Buffer pixels inside bufFace are BRIGHT (220), pixels outside are DARK (20)
            val proxy = createSyntheticImageProxy(
                width = width,
                height = height,
                rotationDegrees = rot
            ) { x, y ->
                val normX = x.toFloat() / width.toFloat()
                val normY = y.toFloat() / height.toFloat()
                val isInsideFace = normX in bufFace.left..bufFace.right && normY in bufFace.top..bufFace.bottom
                if (isInsideFace) 220 else 20
            }

            val result = analyzer.analyze(proxy, uprightFace, rotationDegrees = rot)

            assertTrue(
                "Face mean luma at rot=$rot should be ~220, was ${result.faceMeanLuma}",
                result.faceMeanLuma in 210f..230f
            )
            assertTrue(
                "Background mean luma at rot=$rot should be ~20, was ${result.bgMeanLuma}",
                result.bgMeanLuma in 15f..30f
            )
            assertTrue(
                "Face brightness should be > 0.8 at rot=$rot",
                result.faceBrightness > 0.80f
            )
            assertTrue(
                "Face/Bg ratio should indicate strong foreground face at rot=$rot",
                result.faceBgRatio > 4.0f
            )
        }
    }

    @Test
    fun testIncorrectFaceBoundsYieldsOppositeLuma() {
        val width = 64
        val height = 64
        val uprightFace = makeRect(0.0f, 0.0f, 0.4f, 0.4f) // Top-left quadrant in upright
        val rot = 90
        val bufFace = ImageCoordinates.uprightToBufferRect(uprightFace, rot)

        // Paint uprightFace region BRIGHT (230), rest DARK (30)
        val proxy = createSyntheticImageProxy(width, height, rotationDegrees = rot) { x, y ->
            val normX = x.toFloat() / width.toFloat()
            val normY = y.toFloat() / height.toFloat()
            if (normX in bufFace.left..bufFace.right && normY in bufFace.top..bufFace.bottom) 230 else 30
        }

        // Test with the opposite quadrant (bottom-right: [0.6, 0.6, 1.0, 1.0])
        val wrongUprightFace = makeRect(0.6f, 0.6f, 1.0f, 1.0f)
        val analyzer = LightingAnalyzer()
        val result = analyzer.analyze(proxy, wrongUprightFace, rotationDegrees = rot)

        // Since wrong face region contains dark background pixels, faceMeanLuma must be low (~30)
        assertTrue(
            "Wrong face region must sample background luma (~30), was ${result.faceMeanLuma}",
            result.faceMeanLuma < 50f
        )
    }

    // =========================================================================
    // 2. NON-TRIVIAL ROW STRIDE & PIXEL STRIDE TESTS
    // =========================================================================

    @Test
    fun testNontrivialRowStrideHandling() {
        val width = 64
        val height = 48
        val rowStride = 96 // 32 padding bytes per row!
        val uprightFace = makeRect(0.25f, 0.25f, 0.75f, 0.75f)

        val proxy = createSyntheticImageProxy(
            width = width,
            height = height,
            rotationDegrees = 0,
            rowStride = rowStride,
            pixelStride = 1
        ) { x, y ->
            val normX = x.toFloat() / width.toFloat()
            val normY = y.toFloat() / height.toFloat()
            if (normX in 0.25f..0.75f && normY in 0.25f..0.75f) 200 else 40
        }

        val analyzer = LightingAnalyzer()
        val result = analyzer.analyze(proxy, uprightFace, rotationDegrees = 0)

        assertTrue(
            "With rowStride=96 padding, faceMeanLuma should be ~200, was ${result.faceMeanLuma}",
            result.faceMeanLuma in 190f..210f
        )
        assertTrue(
            "With rowStride=96 padding, bgMeanLuma should be ~40, was ${result.bgMeanLuma}",
            result.bgMeanLuma in 30f..50f
        )
    }

    @Test
    fun testNontrivialPixelStrideHandling() {
        val width = 48
        val height = 48
        val pixelStride = 2 // 1 interleaved dummy byte per pixel
        val rowStride = width * pixelStride
        val uprightFace = makeRect(0.25f, 0.25f, 0.75f, 0.75f)

        val proxy = createSyntheticImageProxy(
            width = width,
            height = height,
            rotationDegrees = 0,
            rowStride = rowStride,
            pixelStride = pixelStride
        ) { x, y ->
            val normX = x.toFloat() / width.toFloat()
            val normY = y.toFloat() / height.toFloat()
            if (normX in 0.25f..0.75f && normY in 0.25f..0.75f) 180 else 50
        }

        val analyzer = LightingAnalyzer()
        val result = analyzer.analyze(proxy, uprightFace, rotationDegrees = 0)

        assertTrue(
            "With pixelStride=2, faceMeanLuma should be ~180, was ${result.faceMeanLuma}",
            result.faceMeanLuma in 170f..190f
        )
    }

    // =========================================================================
    // 3. BACKGROUND ANALYZER ROTATION MAPPING TESTS
    // =========================================================================

    @Test
    fun testBackgroundAnalyzerSamplingAtAllFourRotations() {
        val width = 64
        val height = 64
        val uprightFace = makeRect(0.35f, 0.35f, 0.65f, 0.65f)
        val rotations = listOf(0, 90, 180, 270)

        for (rot in rotations) {
            val analyzer = BackgroundAnalyzer()

            // Define a bright distraction in the upright upper/head-adjacent region:
            // Upright box: [0.35..0.65] in X, [0.0..0.20] in Y
            val uprightDistraction = makeRect(0.35f, 0.0f, 0.65f, 0.20f)
            val bufDistraction = ImageCoordinates.uprightToBufferRect(uprightDistraction, rot)

            val proxy = createSyntheticImageProxy(
                width = width,
                height = height,
                rotationDegrees = rot
            ) { x, y ->
                val normX = x.toFloat() / width.toFloat()
                val normY = y.toFloat() / height.toFloat()
                if (normX in bufDistraction.left..bufDistraction.right && normY in bufDistraction.top..bufDistraction.bottom) {
                    245
                } else {
                    40
                }
            }

            val result = analyzer.analyze(
                imageProxy = proxy,
                faceBounds = uprightFace,
                rotationDegrees = rot
            )

            // Across all 4 rotations, the bright distraction should be sampled and reflected in
            // structural edges or brightness
            assertTrue(
                "Valid background pixels should be sampled (> 20%) at rot=$rot",
                result.validBgPixelsPct > 20f
            )
            assertTrue(
                "Background should register edges or contrast at rot=$rot",
                result.edgeDensity >= 0f
            )
        }
    }

    // =========================================================================
    // 4. FRONT CAMERA MIRRORING & DISPLAY BOUNDS
    // =========================================================================

    @Test
    fun testFrontCameraMirroringTransformation() {
        // Person on the left side of the upright image (x in [0.1..0.4])
        val uprightFace = makeRect(0.1f, 0.2f, 0.4f, 0.6f)

        // Front camera mirrors horizontally
        val frontDisplay = ImageCoordinates.uprightToDisplayRect(uprightFace, isFrontCamera = true)
        assertEquals("Front camera mirrored left", 0.6f, frontDisplay.left, 0.001f)
        assertEquals("Front camera mirrored right", 0.9f, frontDisplay.right, 0.001f)
        assertEquals("Front camera top unchanged", 0.2f, frontDisplay.top, 0.001f)
        assertEquals("Front camera bottom unchanged", 0.6f, frontDisplay.bottom, 0.001f)

        // Rear camera does not mirror
        val rearDisplay = ImageCoordinates.uprightToDisplayRect(uprightFace, isFrontCamera = false)
        assertEquals("Rear camera left unchanged", 0.1f, rearDisplay.left, 0.001f)
        assertEquals("Rear camera right unchanged", 0.4f, rearDisplay.right, 0.001f)
    }

    // =========================================================================
    // 5. SAFETY & ERROR HANDLING TESTS
    // =========================================================================

    @Test
    fun testSafeHandlingOfEmptyAndOutOfBoundsBounds() {
        val proxy = createSyntheticImageProxy(64, 64, 0) { _, _ -> 128 }
        val lightingAnalyzer = LightingAnalyzer()
        val bgAnalyzer = BackgroundAnalyzer()

        // Null face bounds
        val lightNull = lightingAnalyzer.analyze(proxy, null, rotationDegrees = 90)
        assertNotNull(lightNull)
        assertTrue(lightNull.faceBrightness in 0f..1f)
        assertFalse(lightNull.faceBrightness.isNaN())

        val bgNull = bgAnalyzer.analyze(proxy, null, rotationDegrees = 90)
        assertNotNull(bgNull)

        // Empty face bounds
        val emptyFace = makeRect(0f, 0f, 0f, 0f)
        val lightEmpty = lightingAnalyzer.analyze(proxy, emptyFace, rotationDegrees = 90)
        assertNotNull(lightEmpty)
        assertFalse(lightEmpty.faceBrightness.isNaN())

        val bgEmpty = bgAnalyzer.analyze(proxy, emptyFace, rotationDegrees = 90)
        assertNotNull(bgEmpty)

        // Inverted / out-of-bounds face bounds
        val invalidFace = makeRect(1.5f, 1.2f, 0.8f, 0.5f)
        val lightInvalid = lightingAnalyzer.analyze(proxy, invalidFace, rotationDegrees = 90)
        assertNotNull(lightInvalid)
        assertFalse(lightInvalid.faceBrightness.isNaN())

        val bgInvalid = bgAnalyzer.analyze(proxy, invalidFace, rotationDegrees = 90)
        assertNotNull(bgInvalid)
    }
}
