package com.rex.rexy.data.artist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.data.local.lowerHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal class ArtistProfileRepository(
    private val directory: File,
    private val downloadsEnabled: () -> Boolean,
    private val client: WikimediaArtistClient = WikimediaArtistClient(),
    private val now: () -> Long = System::currentTimeMillis
) {
    private val disk = Mutex()
    private val network = Mutex()
    private val memory = object : LruCache<String, CachedArtistPortrait>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CachedArtistPortrait) = value.bitmap.allocationByteCount
    }
    private val generation = MutableStateFlow(0L)
    val cacheChanges = generation.asStateFlow()

    fun cached(request: ArtistProfileRequest): CachedArtistPortrait? = memory.get(request.cacheIdentity)

    suspend fun load(request: ArtistProfileRequest, allowNetwork: Boolean = true): CachedArtistPortrait? = withContext(Dispatchers.IO) {
        cached(request)?.let { return@withContext it }
        val epoch = generation.value
        val key = cacheFile(request)
        val cached = disk.withLock { readEntry(request, key) }
        if (cached != null || !allowNetwork || !downloadsEnabled()) return@withContext cached?.portrait

        network.withLock download@{
            if (generation.value != epoch || !downloadsEnabled()) return@download null
            disk.withLock { readEntry(request, key) }?.let { return@download it.portrait }

            val outcome = try {
                val remote = client.fetch(request, downloadsEnabled)
                val bitmap = remote?.let { decodePortrait(it.image) }
                if (remote != null && bitmap != null) {
                    CacheEntry(CachedArtistPortrait(remote.profile, bitmap), remote.image)
                } else CacheEntry(retryAt = now() + TimeUnit.DAYS.toMillis(7))
            } catch (error: CancellationException) {
                throw error
            } catch (_: WikimediaBackoff) {
                return@download null
            } catch (_: Exception) {
                CacheEntry(retryAt = now() + TimeUnit.MINUTES.toMillis(30))
            }
            disk.withLock save@{
                if (generation.value != epoch || !downloadsEnabled()) return@save null
                try {
                    writeEntry(key, outcome)
                    trimDisk()
                } catch (_: IOException) {
                    // A disk write failure still allows this portrait to be displayed.
                }
                outcome.portrait?.also { memory.put(request.cacheIdentity, it) }
            }
        }
    }

    suspend fun diskSizeBytes(): Long = withContext(Dispatchers.IO) {
        disk.withLock { directory.listFiles().orEmpty().sumOf(File::length) }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        disk.withLock {
            if (!directory.deleteRecursively()) throw IOException("Could not clear artist profiles")
            memory.evictAll()
            generation.value++
        }
    }

    private data class CacheEntry(
        val portrait: CachedArtistPortrait? = null,
        val image: ByteArray? = null,
        val retryAt: Long = 0
    )

    private fun cacheFile(request: ArtistProfileRequest): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(request.cacheIdentity.toByteArray())
            .lowerHex()
        return File(directory, "$hash.profile")
    }

    private fun readEntry(request: ArtistProfileRequest, file: File): CacheEntry? {
        memory.get(request.cacheIdentity)?.let { return CacheEntry(portrait = it) }
        val atomic = AtomicFile(file)
        val entry = try {
            DataInputStream(atomic.openRead().buffered()).use { input ->
                val version = input.readInt()
                if (version !in 1..CACHE_VERSION) throw IOException("Unknown artist cache format")
                val retryAt = input.readLong()
                if (retryAt > 0) {
                    // Old misses may have rejected the new Wikimedia thumbnail host.
                    if (version < CACHE_VERSION || retryAt <= now()) null else CacheEntry(retryAt = retryAt)
                } else {
                    val id = input.readUTF()
                    val credits = ArtistPortraitCredits(input.readUTF(), input.readUTF(), input.readUTF(),
                        input.readUTF().ifBlank { null }, input.readUTF())
                    val size = input.readInt()
                    if (size !in 1..MAX_PORTRAIT_BYTES) throw IOException("Invalid portrait length")
                    val bytes = ByteArray(size).also { input.readFully(it) }
                    val bitmap = decodePortrait(bytes) ?: throw IOException("Invalid portrait")
                    CacheEntry(portrait = CachedArtistPortrait(ArtistProfile(id, credits), bitmap))
                }
            }
        } catch (_: IOException) {
            null
        }
        if (entry == null) atomic.delete() else file.setLastModified(now())
        entry?.portrait?.let { memory.put(request.cacheIdentity, it) }
        return entry
    }

    private fun writeEntry(file: File, entry: CacheEntry) {
        directory.mkdirs()
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            val output = DataOutputStream(stream.buffered())
            output.writeInt(CACHE_VERSION)
            output.writeLong(entry.retryAt)
            entry.portrait?.profile?.let { profile ->
                val credits = profile.portrait
                output.writeUTF(profile.wikidataId)
                output.writeUTF(credits.author)
                output.writeUTF(credits.credit)
                output.writeUTF(credits.license)
                output.writeUTF(credits.licenseUrl.orEmpty())
                output.writeUTF(credits.sourceUrl)
                val bytes = requireNotNull(entry.image)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            output.flush()
            atomic.finishWrite(stream)
        } catch (error: Exception) {
            atomic.failWrite(stream)
            throw error
        }
    }

    private fun trimDisk() {
        val files = directory.listFiles().orEmpty().filter { it.extension == "profile" }.sortedBy { it.lastModified() }
        var total = files.sumOf(File::length)
        var count = files.size
        for (file in files) {
            if (total <= 48L * 1024 * 1024 && count <= 512) break
            val size = file.length()
            if (file.delete()) {
                count--
                total -= size
            }
        }
    }

    private fun decodePortrait(bytes: ByteArray): Bitmap? {
        if (bytes.size !in 1..MAX_PORTRAIT_BYTES) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val edge = maxOf(options.outWidth, options.outHeight)
        if (minOf(options.outWidth, options.outHeight) <= 0 || edge > 8192) return null
        var sample = 1
        while (edge / sample > 768) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    companion object {
        private const val CACHE_VERSION = 2
        @Volatile private var instance: ArtistProfileRepository? = null

        fun get(context: Context): ArtistProfileRepository = instance ?: synchronized(this) {
            val app = context.applicationContext
            instance ?: ArtistProfileRepository(File(app.cacheDir, "artist-profiles-v1"),
                downloadsEnabled = { RexySettings.downloadArtistProfiles(app) }).also { instance = it }
        }
    }
}
