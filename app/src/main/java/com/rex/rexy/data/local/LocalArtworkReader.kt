package com.rex.rexy.data.local

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.math.roundToInt

internal val artworkTiers = listOf(128, 256, 512, 768, 1024, 1536)

internal fun artworkTier(pixels: Int): Int =
    artworkTiers.firstOrNull { it >= pixels } ?: artworkTiers.last()

internal fun artworkSampleSize(longestEdge: Int, target: Int): Int {
    var sample = 1
    while (longestEdge / sample / 2 >= target) sample *= 2
    return sample
}

internal class ArtworkFlights<K, V>(private val scope: CoroutineScope, private val onShared: () -> Unit) {
    private class Flight<V>(val work: Deferred<V>, var consumers: Int = 0)
    private val pending = mutableMapOf<K, Flight<V>>()

    suspend fun load(key: K, block: suspend () -> V): V {
        val flight = synchronized(pending) {
            val current = pending[key]?.also { onShared() } ?: Flight(
                scope.async(start = CoroutineStart.LAZY) { block() }
            ).also { pending[key] = it }
            current.consumers++
            current
        }
        try {
            return flight.work.await()
        } finally {
            val unused = synchronized(pending) {
                flight.consumers--
                flight.consumers == 0 && pending.remove(key, flight)
            }
            if (unused) flight.work.cancel()
        }
    }
}

object LocalArtworkReader {
    private const val FULL_SIZE_THUMBNAIL_TIER = 1024
    private const val MIB = 1024L * 1024
    const val diskLimitBytes = 64L * MIB
    private val memoryLimit = (Runtime.getRuntime().maxMemory() / 12).coerceIn(4 * MIB, 32 * MIB).toInt()

    internal data class Source(val uri: Uri, val revision: ArtworkRevision?)
    private data class Request(val source: Source, val tier: Int, val cacheEpoch: Long)
    private data class Resolved(val source: Source, val sourceEpoch: Long)
    private sealed interface Embedded {
        data class Present(val bytes: ByteArray) : Embedded
        data object Missing : Embedded
        data object Failure : Embedded
    }

    internal enum class Diagnostic {
        MemoryHit, DiskHit, Extraction, Decode, SharedRequest, MissingHit, Missing, MemoryEviction, DiskEviction, Invalidation, AccentAnalysis, Failure
    }

    private val counters = AtomicLongArray(Diagnostic.entries.size)
    @Volatile private var debug = false
    internal fun count(event: Diagnostic) {
        if (debug) counters.incrementAndGet(event.ordinal)
    }
    internal fun diagnostics(): Map<Diagnostic, Long> =
        if (debug) Diagnostic.entries.associateWith { counters.get(it.ordinal) } else emptyMap()

    private val memory = object : LruCache<Request, Bitmap>(memoryLimit) {
        override fun sizeOf(key: Request, value: Bitmap): Int = value.allocationByteCount
        override fun entryRemoved(evicted: Boolean, key: Request, oldValue: Bitmap, newValue: Bitmap?) {
            if (evicted) count(Diagnostic.MemoryEviction)
        }
    }
    private val missing = LruCache<Source, Boolean>(1500)
    private val revisions = LruCache<Uri, ArtworkRevision>(2500)
    private val stateLock = Any()
    private val diskWriteLock = Any()
    @Volatile private var cacheEpoch = 0L
    private val sourceEpoch = MutableStateFlow(0L)
    internal val sourceChanges = sourceEpoch.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workers = Semaphore(2)
    private val fullSizeWrites = Semaphore(1)
    private val loads = ArtworkFlights<Request, Bitmap?>(scope) { count(Diagnostic.SharedRequest) }
    private val extractions = ArtworkFlights<Resolved, Embedded>(scope) { count(Diagnostic.SharedRequest) }
    private val revisionLoads = ArtworkFlights<Pair<Uri, Long>, ArtworkRevision?>(scope) { count(Diagnostic.SharedRequest) }
    @Volatile private var disk: ArtworkDiskCache? = null

    private fun disk(context: Context): ArtworkDiskCache = disk ?: synchronized(stateLock) {
        disk ?: run {
            val app = context.applicationContext
            debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            app.registerComponentCallbacks(object : ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: Configuration) = Unit
                override fun onLowMemory() = memory.evictAll()
                override fun onTrimMemory(level: Int) = trimMemory(level)
            })
            ArtworkDiskCache(File(app.cacheDir, "artwork-thumbnails-v1"), diskLimitBytes) {
                count(Diagnostic.DiskEviction)
            }.also { disk = it }
        }
    }

    @Suppress("DEPRECATION") // Running trim levels are still delivered on older Android versions.
    internal fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> memory.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> memory.trimToSize(memoryLimit / 2)
        }
    }

    fun cacheSizeBytes(): Long = memory.size().toLong()
    fun cacheLimitBytes(): Long = memoryLimit.toLong()
    suspend fun diskSizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        diskAccess(0L) { disk(context).sizeBytes() }
    }

    fun invalidateSources() {
        synchronized(stateLock) {
            revisions.evictAll()
            sourceEpoch.value++
            count(Diagnostic.Invalidation)
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        synchronized(diskWriteLock) {
            synchronized(stateLock) {
                cacheEpoch++
                memory.evictAll()
                missing.evictAll()
            }
            diskAccess(Unit) { disk(context).clear() }
        }
        ArtworkColorRepository.clear()
        invalidateSources()
    }

    internal fun cached(source: Source, tier: Int): Bitmap? {
        val revision = source.revision ?: revisions.get(source.uri) ?: return null
        return memoryHit(Request(source.copy(revision = revision), tier, cacheEpoch))
    }

    private fun memoryHit(request: Request): Bitmap? {
        val bitmap = memory.get(request) ?: artworkTiers.firstNotNullOfOrNull { tier ->
            if (tier > request.tier) memory.get(request.copy(tier = tier)) else null
        }
        if (bitmap != null) count(Diagnostic.MemoryHit)
        return bitmap
    }

    internal suspend fun resolve(context: Context, source: Source): Source = withContext(Dispatchers.IO) {
        if (source.revision != null) return@withContext source
        val version = sourceEpoch.value
        val revision = revisions.get(source.uri) ?: revisionLoads.load(source.uri to version) {
            val fresh = diskAccess(null) {
                if (source.uri.scheme == "file") {
                    val file = File(source.uri.path ?: return@diskAccess null)
                    if (!file.isFile) null else ArtworkRevision("file", file.lastModified(), file.length(), 0)
                } else {
                    context.contentResolver.query(source.uri, artworkRevisionColumns, null, null, null)?.use {
                        if (it.moveToFirst()) it.artworkRevision(artworkStoreVersion(context)) else null
                    }
                }
            }
            if (fresh != null) synchronized(stateLock) {
                if (version == sourceEpoch.value) revisions.put(source.uri, fresh)
            }
            fresh
        }
        source.copy(revision = revision)
    }

    internal suspend fun load(context: Context, source: Source, tier: Int): Bitmap? {
        cached(source, tier)?.let { return it }
        val app = context.applicationContext
        val revisionEpoch = sourceEpoch.value
        val request = Request(if (source.revision != null) source else resolve(app, source), tier, cacheEpoch)
        return loads.load(request) work@{
            val storage = disk(app)
            memoryHit(request)?.let { return@work it }
            val bitmap = workers.withPermit {
                memoryHit(request)?.let { return@withPermit it }
                try {
                    loadBitmap(app, storage, request, revisionEpoch)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    count(Diagnostic.Failure)
                    null
                }
            }
            if (bitmap != null && request.source.revision != null) synchronized(stateLock) {
                if (request.cacheEpoch == cacheEpoch) memory.put(request, bitmap)
            }
            bitmap
        }
    }

    private suspend fun loadBitmap(
        context: Context,
        storage: ArtworkDiskCache,
        request: Request,
        revisionEpoch: Long
    ): Bitmap? {
        val source = request.source
        val stem = source.revision?.let { revision ->
            val input = "${source.uri}\n$revision"
            MessageDigest.getInstance("SHA-256").digest(input.toByteArray()).lowerHex()
        }
        val missingKey = stem?.let { "$it.missing" }
        if (missing.get(source) == true || missingKey != null && diskAccess(false) {
                storage.read(missingKey) { true } ?: false
            }) {
            count(Diagnostic.MissingHit)
            return null
        }
        if (stem != null) {
            for (tier in artworkTiers.filter { it >= request.tier }) {
                val thumbnail = diskAccess(null) {
                    storage.read("$stem-$tier.webp") { file ->
                        decode(request.tier, fromDisk = true) { options ->
                            BitmapFactory.decodeFile(file.absolutePath, options)
                        }
                    }
                }
                if (thumbnail != null) {
                    count(Diagnostic.DiskHit)
                    if (tier != request.tier) writeThumbnail(storage, request, stem, thumbnail)
                    return thumbnail
                }
            }
        }

        return when (val embedded = extractions.load(Resolved(source, revisionEpoch)) {
            count(Diagnostic.Extraction)
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, source.uri)
                    retriever.embeddedPicture?.let(Embedded::Present) ?: Embedded.Missing
                } finally {
                    retriever.release()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                count(Diagnostic.Failure)
                Embedded.Failure
            }
        }) {
            is Embedded.Present -> decode(request.tier) { options ->
                BitmapFactory.decodeByteArray(embedded.bytes, 0, embedded.bytes.size, options)
            }?.also { bitmap ->
                if (stem != null) cacheEmbeddedThumbnail(storage, request, stem, bitmap)
            }
            Embedded.Missing -> {
                count(Diagnostic.Missing)
                if (missingKey != null) synchronized(diskWriteLock) {
                    if (request.cacheEpoch == cacheEpoch) {
                        missing.put(source, true)
                        diskAccess(Unit) { storage.write(missingKey) { true } }
                    }
                }
                null
            }
            Embedded.Failure -> null
        }
    }

    private fun cacheEmbeddedThumbnail(storage: ArtworkDiskCache, request: Request, stem: String, bitmap: Bitmap) {
        if (request.tier < FULL_SIZE_THUMBNAIL_TIER) {
            writeThumbnail(storage, request, stem, bitmap)
            return
        }

        // Encoding is optional when swipes arrive faster than the disk cache can keep up.
        if (!fullSizeWrites.tryAcquire()) return
        scope.launch {
            try {
                writeThumbnail(storage, request, stem, bitmap)
            } finally {
                fullSizeWrites.release()
            }
        }
    }

    private fun writeThumbnail(storage: ArtworkDiskCache, request: Request, stem: String, bitmap: Bitmap) {
        synchronized(diskWriteLock) {
            if (request.cacheEpoch != cacheEpoch) return
            diskAccess(Unit) {
                storage.write("$stem-${request.tier}.webp") { output ->
                    @Suppress("DEPRECATION")
                    val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS
                    else Bitmap.CompressFormat.WEBP
                    bitmap.compress(format, if (Build.VERSION.SDK_INT >= 30) 0 else 90, output)
                }
            }
        }
    }

    private fun decode(tier: Int, fromDisk: Boolean = false, decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(options)
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            if (!fromDisk) count(Diagnostic.Failure)
            return null
        }
        options.inJustDecodeBounds = false
        options.inSampleSize = artworkSampleSize(maxOf(options.outWidth, options.outHeight), tier)
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        count(Diagnostic.Decode)
        val bitmap = decode(options) ?: return null
        val edge = maxOf(bitmap.width, bitmap.height)
        if (edge <= tier) return bitmap
        val ratio = tier.toFloat() / edge
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
            (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    }

    private inline fun <T> diskAccess(fallback: T, action: () -> T): T = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        count(Diagnostic.Failure)
        if (debug) Log.d("RexyArtwork", "Artwork cache or media lookup failed", error)
        fallback
    }
}
