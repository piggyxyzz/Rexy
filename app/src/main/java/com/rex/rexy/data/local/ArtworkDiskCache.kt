package com.rex.rexy.data.local

import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Called only by artwork workers. All mutations are serialized for this process. */
internal class ArtworkDiskCache(
    private val directory: File,
    private val limitBytes: Long,
    private val entryLimit: Int = 1600,
    private val onEviction: () -> Unit = {}
) {
    private val entries = LinkedHashMap<String, Long>(16, 0.75f, true)
    private var initialized = false
    private var bytes = 0L

    @Synchronized
    fun <T : Any> read(key: String, decode: (File) -> T?): T? {
        initialize()
        if (entries[key] == null) return null
        val file = File(directory, key)
        val result = if (file.isFile) decode(file) else null
        if (result == null) remove(key) else file.setLastModified(System.currentTimeMillis())
        return result
    }

    @Synchronized
    fun write(key: String, writer: (OutputStream) -> Boolean) {
        initialize()
        if (!directory.isDirectory && !directory.mkdirs()) return
        val temp = File.createTempFile("artwork-", ".tmp", directory)
        try {
            val written = temp.outputStream().buffered().use(writer)
            val length = temp.length()
            if (!written || length > limitBytes || !temp.renameTo(File(directory, key))) return
            bytes += length - (entries.put(key, length) ?: 0L)
            trim()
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
