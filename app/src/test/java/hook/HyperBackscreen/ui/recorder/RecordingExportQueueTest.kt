package hook.HyperBackscreen.ui.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RecordingExportQueueTest {
    @Test fun nextRecordingCanFinishWhilePreviousExportIsWriting() {
        val worker = Executors.newSingleThreadExecutor()
        val queue = RecordingExportQueue(worker)
        val writing = CountDownLatch(1)
        val finishFirst = CountDownLatch(1)
        val saved = mutableListOf<Int>()
        try {
            queue.submit {
                writing.countDown()
                check(finishFirst.await(10, TimeUnit.SECONDS))
                saved += 1
            }
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            queue.submit { saved += 2 }
            assertEquals(2, queue.pending.value)
            finishFirst.countDown()
            worker.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(1, 2), saved)
            assertEquals(0, queue.pending.value)
        } finally {
            finishFirst.countDown()
            worker.shutdownNow()
        }
    }
}
