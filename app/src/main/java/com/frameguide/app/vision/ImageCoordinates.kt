package com.frameguide.app.vision

import android.graphics.RectF

/**
 * ImageCoordinates provides deterministic, bidirectional coordinate space transformations between:
 *
 * 1. BUFFER Space:
 *    Raw unrotated camera sensor buffer pixels, [0..width-1] x [0..height-1].
 *    Normalized: [0.0..1.0] x [0.0..1.0] (where (0,0) is top-left of sensor).
 *    Memory layout in planes[0] has rowStride and pixelStride.
 *
 * 2. UPRIGHT Space:
 *    Oriented relative to the upright device display orientation (e.g. portrait).
 *    This is the coordinate system of ML Kit FaceDetector and SelfieSegmenter when InputImage
 *    is constructed with rotationDegrees.
 *    Normalized: [0.0..1.0] x [0.0..1.0] (where (0,0) is top-left of the upright frame).
 *    Dimensions:
 *      If rotation is 0° or 180°: W_upright = W_buffer, H_upright = H_buffer.
 *      If rotation is 90° or 270°: W_upright = H_buffer, H_upright = W_buffer.
 *    Unmirrored.
 *
 * 3. DISPLAY Space:
 *    The coordinate system of the UI preview shown to the user on screen.
 *    Normalized: [0.0..1.0] x [0.0..1.0].
 *    For back camera: identical to UPRIGHT space.
 *    For front camera: horizontally mirrored (x_display = 1.0 - x_upright) to match selfie mirror appearance.
 */
object ImageCoordinates {

    /**
     * Normalizes an integer rotation degree to one of {0, 90, 180, 270}.
     */
    fun normalizeRotation(rotationDegrees: Int): Int {
        val mod = ((rotationDegrees % 360) + 360) % 360
        return when (mod) {
            in 45..134 -> 90
            in 135..224 -> 180
            in 225..314 -> 270
            else -> 0
        }
    }

    /**
     * Converts normalized upright coordinates (uUp, vUp) to normalized buffer coordinates (uBuf, vBuf).
     *
     * Transformation rules based on clockwise rotation angle:
     * - 0°:   uBuf = uUp,       vBuf = vUp
     * - 90°:  uBuf = vUp,       vBuf = 1.0 - uUp
     * - 180°: uBuf = 1.0 - uUp, vBuf = 1.0 - vUp
     * - 270°: uBuf = 1.0 - vUp, vBuf = uUp
     */
    fun uprightToBufferNorm(uUp: Float, vUp: Float, rotationDegrees: Int): Pair<Float, Float> {
        val u = uUp.coerceIn(0f, 1f)
        val v = vUp.coerceIn(0f, 1f)
        return when (normalizeRotation(rotationDegrees)) {
            90 -> Pair(v, 1f - u)
            180 -> Pair(1f - u, 1f - v)
            270 -> Pair(1f - v, u)
            else -> Pair(u, v)
        }
    }

    /**
     * Converts normalized buffer coordinates (uBuf, vBuf) to normalized upright coordinates (uUp, vUp).
     *
     * Inversion of uprightToBufferNorm:
     * - 0°:   uUp = uBuf,       vUp = vBuf
     * - 90°:  uUp = 1.0 - vBuf, vUp = uBuf
     * - 180°: uUp = 1.0 - uBuf, vUp = 1.0 - vBuf
     * - 270°: uUp = vBuf,       vUp = 1.0 - uBuf
     */
    fun bufferToUprightNorm(uBuf: Float, vBuf: Float, rotationDegrees: Int): Pair<Float, Float> {
        val u = uBuf.coerceIn(0f, 1f)
        val v = vBuf.coerceIn(0f, 1f)
        return when (normalizeRotation(rotationDegrees)) {
            90 -> Pair(1f - v, u)
            180 -> Pair(1f - u, 1f - v)
            270 -> Pair(v, 1f - u)
            else -> Pair(u, v)
        }
    }

    /**
     * Maps an upright RectF (in normalized [0..1] coordinates) into a normalized buffer RectF.
     * Evaluates all 4 corners to guarantee non-inverted, correctly ordered buffer bounds.
     */
    fun uprightToBufferRect(upright: RectF, rotationDegrees: Int): RectF {
        val w = kotlin.math.abs(upright.right - upright.left)
        val h = kotlin.math.abs(upright.bottom - upright.top)
        if (w <= 0.0001f || h <= 0.0001f) {
            val r = RectF()
            r.left = 0f; r.top = 0f; r.right = 0f; r.bottom = 0f
            return r
        }
        val rot = normalizeRotation(rotationDegrees)
        val (u1, v1) = uprightToBufferNorm(upright.left, upright.top, rot)
        val (u2, v2) = uprightToBufferNorm(upright.right, upright.top, rot)
        val (u3, v3) = uprightToBufferNorm(upright.left, upright.bottom, rot)
        val (u4, v4) = uprightToBufferNorm(upright.right, upright.bottom, rot)

        val minU = minOf(u1, u2, u3, u4).coerceIn(0f, 1f)
        val maxU = maxOf(u1, u2, u3, u4).coerceIn(0f, 1f)
        val minV = minOf(v1, v2, v3, v4).coerceIn(0f, 1f)
        val maxV = maxOf(v1, v2, v3, v4).coerceIn(0f, 1f)

        val res = RectF()
        res.left = minU
        res.top = minV
        res.right = maxU
        res.bottom = maxV
        return res
    }

    /**
     * Maps a buffer RectF (in normalized [0..1] coordinates) into an upright RectF.
     */
    fun bufferToUprightRect(buffer: RectF, rotationDegrees: Int): RectF {
        val w = kotlin.math.abs(buffer.right - buffer.left)
        val h = kotlin.math.abs(buffer.bottom - buffer.top)
        if (w <= 0.0001f || h <= 0.0001f) {
            val r = RectF()
            r.left = 0f; r.top = 0f; r.right = 0f; r.bottom = 0f
            return r
        }
        val rot = normalizeRotation(rotationDegrees)
        val (u1, v1) = bufferToUprightNorm(buffer.left, buffer.top, rot)
        val (u2, v2) = bufferToUprightNorm(buffer.right, buffer.top, rot)
        val (u3, v3) = bufferToUprightNorm(buffer.left, buffer.bottom, rot)
        val (u4, v4) = bufferToUprightNorm(buffer.right, buffer.bottom, rot)

        val minU = minOf(u1, u2, u3, u4).coerceIn(0f, 1f)
        val maxU = maxOf(u1, u2, u3, u4).coerceIn(0f, 1f)
        val minV = minOf(v1, v2, v3, v4).coerceIn(0f, 1f)
        val maxV = maxOf(v1, v2, v3, v4).coerceIn(0f, 1f)

        val res = RectF()
        res.left = minU
        res.top = minV
        res.right = maxU
        res.bottom = maxV
        return res
    }

    /**
     * Maps normalized upright coordinates to display preview coordinates.
     * Mirrors horizontally if isFrontCamera is true.
     */
    fun uprightToDisplayRect(upright: RectF, isFrontCamera: Boolean): RectF {
        val w = kotlin.math.abs(upright.right - upright.left)
        val h = kotlin.math.abs(upright.bottom - upright.top)
        if (w <= 0.0001f || h <= 0.0001f) {
            val r = RectF()
            r.left = 0f; r.top = 0f; r.right = 0f; r.bottom = 0f
            return r
        }
        val res = RectF()
        if (isFrontCamera) {
            res.left = (1f - upright.right).coerceIn(0f, 1f)
            res.top = upright.top.coerceIn(0f, 1f)
            res.right = (1f - upright.left).coerceIn(0f, 1f)
            res.bottom = upright.bottom.coerceIn(0f, 1f)
        } else {
            res.left = upright.left.coerceIn(0f, 1f)
            res.top = upright.top.coerceIn(0f, 1f)
            res.right = upright.right.coerceIn(0f, 1f)
            res.bottom = upright.bottom.coerceIn(0f, 1f)
        }
        return res
    }

    /**
     * Maps normalized display preview coordinates back to upright coordinates.
     * Inverse of uprightToDisplayRect.
     */
    fun displayToUprightRect(display: RectF, isFrontCamera: Boolean): RectF {
        return uprightToDisplayRect(display, isFrontCamera)
    }
}
