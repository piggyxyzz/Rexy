package com.rex.rexy.data.metadata

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.rex.rexy.data.local.lowerHex
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

internal class AudioTagJournal(root: File, path: String, extension: String) {
    private val directory = File(root, sha256().digest(path.toByteArray()).lowerHex())
    private val marker = AtomicFile(File(directory, "pending.json"))
    val original = File(directory, "original.$extension")
    val edited = File(directory, "edited.$extension")

    fun prepare(fd: ParcelFileDescriptor) {
        check(!marker.baseFile.exists())
        if (!directory.isDirectory && !directory.mkdirs()) throw TagEditException("Rexy couldn’t create recovery storage.")
        val size = Os.fstat(fd.fileDescriptor).st_size
        val available = directory.usableSpace
        if (size <= 0 || available < 1024 * 1024 || size > (available - 1024 * 1024) / 3) {
            throw TagEditException("Free up storage for a protected copy of the audio file.")
        }
        read(fd) { input -> FileOutputStream(original).use { input.copyTo(it); it.fd.sync() } }
        original.copyTo(edited, overwrite = true)
    }

    fun arm(fd: ParcelFileDescriptor): String {
        val stat = Os.fstat(fd.fileDescriptor)
        val oldDigest = original.inputStream().use(InputStream::digest)
        val newDigest = edited.inputStream().use(InputStream::digest)
        FileOutputStream(edited, true).use { it.fd.sync() }
        if (read(fd, InputStream::digest) != oldDigest) {
            throw TagEditException("The file changed during editing. Reopen Song information and try again.")
        }
        val record = JSONObject().put("device", stat.st_dev).put("inode", stat.st_ino)
            .put("original", oldDigest).put("edited", newDigest)
        val output = marker.startWrite()
        try {
            output.write(record.toString().toByteArray())
            marker.finishWrite(output)
        } catch (failure: Exception) {
            marker.failWrite(output)
            throw failure
        }
        check(marker.baseFile.exists())
        syncDirectory(directory)
        syncDirectory(requireNotNull(directory.parentFile))
        syncDirectory(requireNotNull(directory.parentFile?.parentFile))
        return newDigest
    }

    fun writeVerified(fd: ParcelFileDescriptor, source: File, expected: String) {
        Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET)
        ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd.fileDescriptor)).use { output ->
            source.inputStream().use { it.copyTo(output) }
        }
        Os.ftruncate(fd.fileDescriptor, source.length())
        Os.fsync(fd.fileDescriptor)
        if (read(fd, InputStream::digest) != expected) throw TagEditException("The file didn’t match the verified copy.")
    }

    fun recover(fd: ParcelFileDescriptor, acceptCompleted: Boolean): Boolean {
        if (!marker.baseFile.exists()) return false
        val record = JSONObject(marker.readFully().toString(Charsets.UTF_8))
        val oldDigest = record.getString("original")
        val newDigest = record.getString("edited")
        val current = read(fd, InputStream::digest)
        if (current == oldDigest || acceptCompleted && current == newDigest) {
            Os.fsync(fd.fileDescriptor)
            clear()
            return true
        }
        val stat = Os.fstat(fd.fileDescriptor)
        if (stat.st_dev != record.getLong("device") || stat.st_ino != record.getLong("inode") ||
            original.inputStream().use(InputStream::digest) != oldDigest ||
            edited.inputStream().use(InputStream::digest) != newDigest ||
            !read(fd) { isRecoverableCopy(it, original, edited) }) {
            throw TagEditException("The audio file changed outside Rexy. The recovery copy was retained.")
        }
        writeVerified(fd, original, oldDigest)
        clear()
        return true
    }

    fun discardUnarmed() {
        if (!marker.baseFile.exists()) clear()
    }

    fun clear() {
        marker.delete()
        original.delete()
        edited.delete()
        directory.delete()
    }
}

private fun <T> read(fd: ParcelFileDescriptor, block: (InputStream) -> T): T {
    Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET)
    return ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd.fileDescriptor)).use(block)
}

private fun sha256() = MessageDigest.getInstance("SHA-256")

private fun InputStream.digest(): String {
    val digest = sha256()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().lowerHex()
}

internal fun isRecoverableCopy(input: InputStream, original: File, edited: File): Boolean =
    original.inputStream().buffered().use { old ->
        edited.inputStream().buffered().use { new ->
            input.buffered().use { current ->
                var byte = current.read()
                while (byte >= 0) {
                    val previous = old.read()
                    val replacement = new.read()
                    if (byte != previous && byte != replacement) return false
                    byte = current.read()
                }
                true
            }
        }
    }

private fun syncDirectory(directory: File) {
    val fd = Os.open(directory.path, OsConstants.O_RDONLY, 0)
    try {
        Os.fsync(fd)
    } finally {
        Os.close(fd)
    }
}
