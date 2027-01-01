package com.frameguide.app.vision

import androidx.camera.core.ImageProxy
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ImageProxyCloserTest {

    private fun createTrackingImageProxy(closeCounter: AtomicInteger, shouldThrowOnClose: Boolean = false): ImageProxy {
        return Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader,
            arrayOf(ImageProxy::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "close" -> {
                    closeCounter.incrementAndGet()
                    if (shouldThrowOnClose) {
                        throw IllegalStateException("Simulated HAL surface buffer error")
                    }
                    null
                }
                else -> null
            }
        } as ImageProxy
    }

    @Test
    fun testSingleTaskClosesImageProxyExactlyOnce() {
        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount)
        val closer = ImageProxyCloser(proxy, expectedTasks = 1)

        assertFalse("Should not be closed initially", closer.isClosed())
        assertEquals(0, closeCount.get())

        closer.taskCompleted()

        assertTrue("Should be marked closed", closer.isClosed())
        assertEquals("ImageProxy.close() must be called exactly once", 1, closeCount.get())

        // Redundant taskCompleted calls must be idempotent
        closer.taskCompleted()
        assertEquals("ImageProxy.close() must not be called again", 1, closeCount.get())
    }

    @Test
    fun testTwoTasksCoordinatedClosure() {
        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount)
        val closer = ImageProxyCloser(proxy, expectedTasks = 2)

        assertEquals(2, closer.getRemainingTasks())

        // Task 1 completes (e.g. Face Detection finishes first)
        closer.taskCompleted()
        assertFalse("ImageProxy must remain open while second task runs", closer.isClosed())
        assertEquals(0, closeCount.get())
        assertEquals(1, closer.getRemainingTasks())

        // Task 2 completes (e.g. Segmentation finishes second)
        closer.taskCompleted()
        assertTrue("ImageProxy must be closed when all tasks finish", closer.isClosed())
        assertEquals(1, closeCount.get())
        assertEquals(0, closer.getRemainingTasks())
    }

    @Test
    fun testExplicitCloseImmediatelyClosesAndIsIdempotent() {
        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount)
        val closer = ImageProxyCloser(proxy, expectedTasks = 2)

        // Emergency closure on synchronous failure
        closer.close()
        assertTrue("Should be marked closed", closer.isClosed())
        assertEquals(1, closeCount.get())

        // Subsequent task completions must not trigger additional closes
        closer.taskCompleted()
        closer.taskCompleted()
        closer.close()
        assertEquals(1, closeCount.get())
    }

    @Test
    fun testExceptionDuringCloseIsSwallowedSafely() {
        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount, shouldThrowOnClose = true)
        val closer = ImageProxyCloser(proxy, expectedTasks = 1)

        try {
            closer.taskCompleted()
            assertTrue("Closer must record closed state even if HAL threw", closer.isClosed())
            assertEquals(1, closeCount.get())
        } catch (e: Exception) {
            fail("ImageProxyCloser must not propagate closure exceptions: ${e.message}")
        }
    }

    @Test
    fun testConcurrentTaskCompletionThreadSafety() {
        val closeCount = AtomicInteger(0)
        val proxy = createTrackingImageProxy(closeCount)
        val taskCount = 10
        val closer = ImageProxyCloser(proxy, expectedTasks = taskCount)

        val latch = CountDownLatch(taskCount)
        val threads = (1..taskCount).map {
            Thread {
                Thread.sleep(5)
                closer.taskCompleted()
                latch.countDown()
            }
        }
        threads.forEach { it.start() }
        assertTrue("Threads should complete", latch.await(2, TimeUnit.SECONDS))

        assertTrue(closer.isClosed())
        assertEquals("ImageProxy.close() must be called exactly once under concurrent completion", 1, closeCount.get())
    }
}
