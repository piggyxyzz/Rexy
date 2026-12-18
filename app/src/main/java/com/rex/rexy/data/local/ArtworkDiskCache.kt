package com.rex.rexy.data.local

import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Called only by artwork workers. Cache bookkeeping and publication are serialized. */
internal class ArtworkDiskCache(
    private val directory: File,
    private val limitBytes: Long,
    private val entryLimit: Int = 1600,
    private val onEviction: () -> Unit = {}
) {
    private val entries = LinkedHashMap<String, Long>(16, 0.75f, true)
    private var initialized = false
    private var bytes = 0L
    private var generation = 0L

    @Synchronized
    fun <T : Any> read(key: String, decode: (File) -> T?): T? {
        initialize()
        if (entries[key] == null) return null
        val file = File(directory, key)
        val result = if (file.isFile) decode(file) else null
        if (result == null) remove(key) else file.setLastModified(System.currentTimeMillis())
        return result
    }

    fun write(key: String, isCurrent: () -> Boolean = { true }, writer: (OutputStream) -> Boolean) {
        val writeGeneration = synchronized(this) {
            initialize()
            if (!isCurrent()) return
            if (!directory.isDirectory && !directory.mkdirs()) return
            generation
        }
        // Encoding may take several frames. Readers only need the lock for a completed entry.
        val temp = File.createTempFile("artwork-", ".tmp", directory)
        try {
            val written = temp.outputStream().buffered().use(writer)
            val length = temp.length()
            if (!written || length > limitBytes) return
            synchronized(this) {
                if (writeGeneration != generation || !isCurrent() || !temp.renameTo(File(directory, key))) return
                bytes += length - (entries.put(key, length) ?: 0L)
                trim()
            }
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun sizeBytes(): Long {
        initialize()
        val removed = entries.keys.filter { !File(directory, it).isFile }
        for (key in removed) remove(key)
        return bytes
    }

    @Synchronized
    fun clear() {
        initialize()
        generation++
        for (key in entries.keys.toList()) remove(key)
    }

    private fun initialize() {
        if (initialized) return
        initialized = true
        directory.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            } else {
                entries[file.name] = file.length()
                bytes += file.length()
            }
        }
        trim()
    }

    private fun trim() {
        while (bytes > limitBytes || entries.size > entryLimit) {
            val eldest = entries.keys.first()
            if (!remove(eldest)) throw IOException("Cannot evict cached artwork")
            onEviction()
        }
    }

    private fun remove(key: String): Boolean {
        val file = File(directory, key)
        if (file.exists() && !file.delete()) return false
        bytes -= entries.remove(key) ?: 0L
        return true
    }
}
