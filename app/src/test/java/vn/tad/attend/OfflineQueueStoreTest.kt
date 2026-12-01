package vn.tad.attend

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.tad.attend.data.OfflineQueueStore
import vn.tad.attend.data.QueuedAttendanceRecord
import java.io.File

class OfflineQueueStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleRecord(
        eventUuid: String,
        employeeId: Int = 7,
        employeeName: String = "Nguyễn Văn A",
    ) = QueuedAttendanceRecord(
        eventUuid = eventUuid,
        employeeId = employeeId,
        employeeName = employeeName,
        direction = "in",
        matchScore = 0.78,
        capturedAtIso = "2026-12-01T08:15:00Z",
        latitude = 10.776889,
        longitude = 106.700806,
        gpsAccuracyMeters = 9.5,
    )

    @Test
    fun enqueuePersistsMetadataAndPhoto_andReloadsFromDisk() {
        val dir = File(tempFolder.root, "offline_queue")
        val jpeg1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        val rec1 = sampleRecord(eventUuid = "uuid-001")

        val store = OfflineQueueStore(dir)
        assertEquals(0, store.countFlow.value)

        store.enqueue(rec1, jpeg1)
        assertEquals(1, store.countFlow.value)
        assertTrue(File(dir, "queue.json").exists())
        assertTrue(File(dir, rec1.photoFileName).exists())
        assertArrayEquals(jpeg1, store.readPhoto(rec1))

        // Reload with a fresh OfflineQueueStore pointing at the same directory
        val reloaded = OfflineQueueStore(dir)
        assertEquals(1, reloaded.countFlow.value)
        val pending = reloaded.listPending()
        assertEquals(1, pending.size)
        assertEquals(rec1, pending.first())
        assertArrayEquals(jpeg1, reloaded.readPhoto(pending.first()))
    }

    @Test
    fun duplicateEventUuidDoesNotDuplicateQueueEntries() {
        val dir = File(tempFolder.root, "offline_queue_dedup")
        val store = OfflineQueueStore(dir)
        val recA = sampleRecord(eventUuid = "uuid-dup", employeeName = "Trần B")
        val recB = sampleRecord(eventUuid = "uuid-dup", employeeName = "Trần B (updated)")
        val jpegA = byteArrayOf(1, 2, 3)
        val jpegB = byteArrayOf(4, 5, 6, 7)

        store.enqueue(recA, jpegA)
        store.enqueue(recB, jpegB)

        assertEquals(1, store.countFlow.value)
        val pending = store.listPending()
        assertEquals(1, pending.size)
        assertEquals("Trần B (updated)", pending.first().employeeName)
        assertArrayEquals(jpegB, store.readPhoto(pending.first()))
    }

    @Test
    fun removeDeletesMetadataAndJpegAndUpdatesCountFlow() {
        val dir = File(tempFolder.root, "offline_queue_remove")
        val store = OfflineQueueStore(dir)
        val rec1 = sampleRecord(eventUuid = "uuid-keep", employeeId = 1)
        val rec2 = sampleRecord(eventUuid = "uuid-del", employeeId = 2)
        val jpeg1 = byteArrayOf(10, 20, 30)
        val jpeg2 = byteArrayOf(40, 50, 60)

        store.enqueue(rec1, jpeg1)
        store.enqueue(rec2, jpeg2)
        assertEquals(2, store.countFlow.value)

        val photo2File = File(dir, rec2.photoFileName)
        assertTrue(photo2File.exists())

        store.remove("uuid-del")

        assertEquals(1, store.countFlow.value)
        assertFalse(photo2File.exists())
        assertNull(store.readPhoto(rec2))
        assertNotNull(store.readPhoto(rec1))

        val reloaded = OfflineQueueStore(dir)
        assertEquals(1, reloaded.countFlow.value)
        assertEquals(listOf("uuid-keep"), reloaded.listPending().map { it.eventUuid })
    }
}
