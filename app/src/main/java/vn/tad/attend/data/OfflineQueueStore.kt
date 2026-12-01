package vn.tad.attend.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class QueuedAttendanceRecord(
    val eventUuid: String,
    val employeeId: Int,
    val employeeName: String,
    val direction: String,
    val matchScore: Double,
    val capturedAtIso: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsAccuracyMeters: Double? = null,
    val photoFileName: String = "$eventUuid.jpg",
)

/**
 * Local disk-backed offline attendance queue preserving exact `eventUuid` values
 * across network retries so the backend deduplicates punches cleanly.
 */
class OfflineQueueStore(
    private val baseDir: File,
) {
    private val lock = Any()
    private val indexFile = File(baseDir, INDEX_FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _countFlow = MutableStateFlow(0)
    val countFlow: StateFlow<Int> = _countFlow.asStateFlow()

    init {
        synchronized(lock) {
            baseDir.mkdirs()
            _countFlow.value = readIndexLocked().size
        }
    }

    fun enqueue(record: QueuedAttendanceRecord, photoJpeg: ByteArray) {
        synchronized(lock) {
            baseDir.mkdirs()
            val safeName = sanitizeFileName(record.photoFileName.ifBlank { "${record.eventUuid}.jpg" })
            val normalizedRecord = if (safeName == record.photoFileName) {
                record
            } else {
                record.copy(photoFileName = safeName)
            }
            val photoFile = File(baseDir, safeName)
            writeAtomicLocked(photoFile, photoJpeg)

            val current = readIndexLocked()
            val existingSameUuid = current.filter { it.eventUuid == normalizedRecord.eventUuid }
            existingSameUuid.forEach { old ->
                val oldName = sanitizeFileName(old.photoFileName)
                if (oldName != safeName) {
                    runCatching { File(baseDir, oldName).delete() }
                }
            }

            val updated = current.filterNot { it.eventUuid == normalizedRecord.eventUuid } + normalizedRecord
            writeIndexLocked(updated)
            _countFlow.value = updated.size
        }
    }

    fun listPending(): List<QueuedAttendanceRecord> {
        synchronized(lock) {
            val items = readIndexLocked()
            _countFlow.value = items.size
            return items
        }
    }

    fun readPhoto(record: QueuedAttendanceRecord): ByteArray? {
        synchronized(lock) {
            val safeName = sanitizeFileName(record.photoFileName)
            val file = File(baseDir, safeName)
            if (!file.exists() || !file.isFile) return null
            return runCatching { file.readBytes() }.getOrNull()
        }
    }

    fun remove(eventUuid: String) {
        synchronized(lock) {
            val current = readIndexLocked()
            val removed = current.filter { it.eventUuid == eventUuid }
            removed.forEach { hit ->
                val safeName = sanitizeFileName(hit.photoFileName)
                runCatching { File(baseDir, safeName).delete() }
            }
            val remaining = current.filterNot { it.eventUuid == eventUuid }
            if (remaining.size != current.size) {
                writeIndexLocked(remaining)
            }
            _countFlow.value = remaining.size
        }
    }

    private fun readIndexLocked(): List<QueuedAttendanceRecord> {
        if (!indexFile.exists() || !indexFile.isFile) return emptyList()
        return runCatching {
            val raw = indexFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else json.decodeFromString<List<QueuedAttendanceRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeIndexLocked(records: List<QueuedAttendanceRecord>) {
        val encoded = json.encodeToString(records).toByteArray(Charsets.UTF_8)
        writeAtomicLocked(indexFile, encoded)
    }

    private fun writeAtomicLocked(target: File, bytes: ByteArray) {
        baseDir.mkdirs()
        val tmp = File(baseDir, "${target.name}.${System.nanoTime()}.tmp")
        tmp.writeBytes(bytes)
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val stripped = File(raw).name.trim()
        return if (stripped.isEmpty() || stripped == "." || stripped == "..") {
            "photo_${System.nanoTime()}.jpg"
        } else {
            stripped
        }
    }

    companion object {
        private const val INDEX_FILE_NAME = "queue.json"
    }
}
