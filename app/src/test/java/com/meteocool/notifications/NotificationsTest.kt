package com.meteocool.notifications

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NotificationsTest {
    @Test fun `clearing an alert cannot be undone by a pending preview`() = assertPreviewDoesNotUndo(null)

    @Test fun `a new alert cannot be overwritten by an old preview`() = assertPreviewDoesNotUndo("new")

    private fun assertPreviewDoesNotUndo(replacement: String?) {
        val displayed = AtomicReference<String?>("old")
        val read = CountDownLatch(1)
        val finishPreview = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        fun actor(action: () -> Unit) = Thread {
            try { action() } catch (error: Throwable) { failure.compareAndSet(null, error) }
        }
        val preview = actor {
            Notifications.withAlertLock {
                val current = displayed.get()
                read.countDown()
                check(finishPreview.await(5, TimeUnit.SECONDS))
                displayed.set("$current+preview")
            }
        }
        val change = actor { Notifications.withAlertLock { displayed.set(replacement) } }
        try {
            preview.start()
            assertTrue(read.await(5, TimeUnit.SECONDS))
            change.start()
            // Let the competing operation either enter or wait for the preview's transaction.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (change.isAlive && change.state != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.yield()
            assertTrue(!change.isAlive || change.state == Thread.State.BLOCKED)
        } finally {
            finishPreview.countDown()
            preview.join(5_000)
            change.join(5_000)
            if (preview.isAlive) { preview.interrupt(); preview.join(5_000) }
            if (change.isAlive) { change.interrupt(); change.join(5_000) }
        }
        assertFalse(preview.isAlive)
        assertFalse(change.isAlive)
        failure.get()?.let { throw it }
        assertEquals(replacement, displayed.get())
    }
}
