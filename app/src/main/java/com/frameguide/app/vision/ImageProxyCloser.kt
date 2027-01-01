package com.frameguide.app.vision

import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * ImageProxyCloser guarantees thread-safe, coordinated lifecycle management for a CameraX [ImageProxy].
 *
 * When multiple asynchronous perception tasks (e.g., Face Detection and Selfie Segmentation)
 * execute concurrently against the same underlying CameraX image buffer, [ImageProxy.close] must
 * only be invoked once ALL tasks have finished reading from the buffer.
 *
 * Calling [taskCompleted] decrements the outstanding task counter. When the counter reaches zero,
 * [imageProxy.close] is executed exactly once.
 *
 * Calling [close] forces immediate, idempotent closure (e.g. on synchronous dispatch failure).
 */
class ImageProxyCloser(
    private val imageProxy: ImageProxy,
    expectedTasks: Int = 1
) {
    private val remaining = AtomicInteger(expectedTasks.coerceAtLeast(1))
    private val isClosed = AtomicBoolean(false)

    /**
     * Decrements the active task count. If this was the last active task, closes the [ImageProxy].
     */
    fun taskCompleted() {
        if (remaining.decrementAndGet() <= 0) {
            close()
        }
    }

    /**
     * Idempotently closes the underlying [ImageProxy]. Guarantees [ImageProxy.close] is called
     * at most once across all threads.
     */
    fun close() {
        if (isClosed.compareAndSet(false, true)) {
            try {
                imageProxy.close()
            } catch (e: Exception) {
                /* Safe ignore on already-closed or invalid camera proxy */
            }
        }
    }

    /**
     * Returns true if the underlying [ImageProxy] has been closed.
     */
    fun isClosed(): Boolean = isClosed.get()

    /**
     * Returns the number of outstanding tasks waiting to complete before closure.
     */
    fun getRemainingTasks(): Int = remaining.get()
}
