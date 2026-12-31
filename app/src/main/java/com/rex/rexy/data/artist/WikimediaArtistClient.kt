package com.rex.rexy.data.artist

import android.os.SystemClock
import androidx.core.text.HtmlCompat
import com.rex.rexy.BuildConfig
import com.rex.rexy.data.metadata.MUSICBRAINZ_ID
import com.rex.rexy.data.metadata.usefulAlbum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class WikimediaArtistClient(
    private val read: suspend (URI, Int, () -> Boolean) -> ByteArray = http::read
) {
    suspend fun fetch(request: ArtistProfileRequest, enabled: () -> Boolean): DownloadedArtistPortrait? {
        if (request.artist.length !in 1..200 || request.conflictingArtists) return null
        val verified = request.musicBrainzArtistId
        val imageClaims = if (verified != null) verifiedArtist(verified, enabled)
            else albumArtist(request, enabled)
        val (artistId, filenames) = imageClaims ?: return null
        for (filename in filenames.take(2)) {
            val (url, credits) = portrait(filename, enabled) ?: continue
            return DownloadedArtistPortrait(ArtistProfile(artistId, credits), read(url, MAX_PORTRAIT_BYTES, enabled))
        }
        return null
    }

    private suspend fun verifiedArtist(
        musicBrainzId: String,
        enabled: () -> Boolean
    ): Pair<String, List<String>>? {
        if (!MUSICBRAINZ_ID.matches(musicBrainzId)) return null
        val response = json(WIKIDATA, enabled, "action" to "query", "list" to "search",
            "srsearch" to "haswbstatement:P434=$musicBrainzId", "srnamespace" to "0",
            "srlimit" to "5", "srprop" to "")
        if (response.has("continue")) return null
        val ids = response.optJSONObject("query")?.optJSONArray("search").objects()
            .map { it.optString("title") }.filter(entityId::matches).distinct()
        if (ids.isEmpty()) return null
        val entities = json(WIKIDATA, enabled, "action" to "wbgetentities",
            "ids" to ids.joinToString("|"), "props" to "claims").getJSONObject("entities")
        val artist = ids.singleOrNull { musicBrainzId in entities.optJSONObject(it).claimValues("P434") }
            ?: return null
        return artist to entities.optJSONObject(artist).claimValues("P18").distinct()
    }

    private suspend fun albumArtist(
        request: ArtistProfileRequest,
        enabled: () -> Boolean
    ): Pair<String, List<String>>? {
        val usefulAlbums = request.albums.filter { it.length <= 200 && usefulAlbum(it) }
        if (usefulAlbums.isEmpty()) return null

        val candidates = search(request.artist, enabled)
        if (candidates.isEmpty()) return null
        val albums = usefulAlbums.flatMap { search(it, enabled) }.distinct()
        if (albums.isEmpty()) return null

        val entities = json(WIKIDATA, enabled, "action" to "wbgetentities",
            "ids" to (candidates + albums).distinct().joinToString("|"),
            "props" to "claims").getJSONObject("entities")
        val credited = albums.mapNotNull(entities::optJSONObject)
            .filter { entity -> entity.claimValues("P31").any(releaseTypes::contains) }
            .flatMap { it.claimValues("P175") }.toSet()
        val artistId = candidates.singleOrNull { it in credited } ?: return null
        val filenames = entities.optJSONObject(artistId).claimValues("P18").distinct()
        return artistId to filenames
    }

    private suspend fun search(name: String, enabled: () -> Boolean): List<String> {
        val key = artistMetadataKey(name)
        val response = json(WIKIDATA, enabled, "action" to "wbsearchentities", "search" to name,
            "language" to "en", "limit" to "12", "type" to "item")
        val results = response.getJSONArray("search").objects()
        // A truncated result containing only exact names cannot establish uniqueness.
        if (response.has("search-continue") && results.all { it.matches(key) }) return emptyList()
        return results.filter { it.matches(key) }.map { it.optString("id") }
            .filter { entityId.matches(it) }.distinct()
    }

    private fun JSONObject.matches(key: String): Boolean =
        artistMetadataKey(optString("label")) == key ||
            artistMetadataKey(optJSONObject("match")?.optString("text").orEmpty()) == key

    private suspend fun portrait(filename: String, enabled: () -> Boolean): Pair<URI, ArtistPortraitCredits>? {
        val pages = json(COMMONS, enabled, "action" to "query", "titles" to "File:$filename",
            "redirects" to "1", "prop" to "imageinfo", "iilimit" to "1",
            "iiprop" to "url|thumbmime|extmetadata", "iiurlwidth" to "512", "iiurlheight" to "512",
            "iiextmetadatafilter" to "Artist|Credit|License|LicenseShortName|LicenseUrl|Restrictions")
            .optJSONObject("query")?.optJSONArray("pages")
        val info = pages.objects().singleOrNull()?.optJSONArray("imageinfo")?.optJSONObject(0) ?: return null
        val url = trustedUri(info.optString("thumburl"), "thumb.wikimedia.org", "upload.wikimedia.org")
            ?.takeIf { it.path.startsWith("/wikipedia/commons/") } ?: return null
        val source = trustedUri(info.optString("descriptionurl"), "commons.wikimedia.org")
            ?.takeIf { it.path.startsWith("/wiki/File:") } ?: return null
        if (info.optString("thumbmime") !in setOf("image/jpeg", "image/png", "image/webp")) return null
        val metadata = info.optJSONObject("extmetadata") ?: return null
        val licenseCode = metadata.optJSONObject("License")?.optString("value").orEmpty().lowercase(Locale.ROOT)
        if (licenseCode !in setOf("pd", "public-domain", "cc0", "cc-zero", "pdm") &&
            !attributionLicense.matches(licenseCode)) return null
        if (metadata.text("Restrictions").isNotEmpty()) return null
        val license = metadata.text("LicenseShortName").ifBlank { return null }
        val author = metadata.text("Artist")
        val credit = metadata.text("Credit")
        val rawLicenseUrl = metadata.text("LicenseUrl").replaceFirst(Regex("^http:"), "https:")
        val licenseUrl = trustedUri(rawLicenseUrl, "creativecommons.org", "www.creativecommons.org")
            ?.takeIf { it.path.startsWith("/licenses/") || it.path.startsWith("/publicdomain/") }
        if (attributionLicense.matches(licenseCode) && (author.isBlank() || licenseUrl == null)) return null
        return url to ArtistPortraitCredits(author, credit, license, licenseUrl?.toString(), source.toString())
    }

    private suspend fun json(
        endpoint: String,
        enabled: () -> Boolean,
        vararg parameters: Pair<String, String>
    ): JSONObject {
        val query = (parameters.toList() + listOf("format" to "json", "formatversion" to "2"))
            .joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        val response = JSONObject(read(URI("$endpoint?$query"), 4 * 1024 * 1024, enabled).decodeToString())
        val error = response.optJSONObject("error")
        if (error != null) {
            if (error.optString("code") in setOf("maxlag", "ratelimited")) {
                http.pause(60.seconds)
                throw WikimediaBackoff()
            }
            throw IOException("Wikimedia API: ${error.optString("code")}")
        }
        return response
    }

    private fun JSONObject?.claimValues(property: String): List<String> =
        this?.optJSONObject("claims")?.optJSONArray(property).objects()
            .filter { it.optString("rank") != "deprecated" }
            .sortedByDescending { it.optString("rank") == "preferred" }
            .mapNotNull {
                val value = it.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.opt("value")
                when (value) {
                    is JSONObject -> value.optString("id").takeIf(entityId::matches)
                    is String -> value.takeIf(String::isNotBlank)
                    else -> null
                }
            }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

    private fun JSONObject.text(key: String): String =
        HtmlCompat.fromHtml(optJSONObject(key)?.optString("value").orEmpty(), HtmlCompat.FROM_HTML_MODE_LEGACY)
            .toString().trim().take(2_000)

    companion object {
        private val http = WikimediaHttp()
        private const val WIKIDATA = "https://www.wikidata.org/w/api.php"
        private const val COMMONS = "https://commons.wikimedia.org/w/api.php"
        private val releaseTypes = setOf(
            "Q482994", "Q208569", "Q209939", "Q222910", "Q723849", "Q4176708",
            "Q134556", "Q169930", "Q108352648", "Q108352496", "Q108346556", "Q1892995"
        )
        private val entityId = Regex("Q[1-9][0-9]*")
        private val attributionLicense = Regex("cc-by(?:-sa)?-[1-4]\\.[05](?:-[a-z]+)?")
    }
}

private fun trustedUri(url: String, vararg hosts: String): URI? = runCatching { URI(url) }.getOrNull()
    ?.takeIf { it.scheme == "https" && it.host in hosts && it.userInfo == null && it.port == -1 }

internal class WikimediaBackoff : IOException("Wikimedia requested a pause")

internal class WikimediaHttp(
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val openConnection: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
) {
    // The repository serializes lookups, including their individual HTTP requests.
    private var nextRequestAt = 0L
    @Volatile private var blockedUntil = Duration.ZERO

    fun pause(duration: Duration) {
        blockedUntil = maxOf(blockedUntil, elapsedMs().milliseconds + duration)
    }

    suspend fun read(uri: URI, limit: Int, enabled: () -> Boolean): ByteArray {
        if (elapsedMs().milliseconds < blockedUntil) throw WikimediaBackoff()
        delay((nextRequestAt - elapsedMs()).coerceAtLeast(0))
        coroutineContext.ensureActive()
        if (!enabled()) throw CancellationException("Artist downloads are disabled")
        nextRequestAt = elapsedMs() + 1_200
        return suspendCancellableCoroutine { continuation ->
            Dispatchers.IO.dispatch(continuation.context) {
                if (!continuation.isActive) return@dispatch
                val connection = try {
                    openConnection(uri)
                } catch (error: IOException) {
                    continuation.resumeWith(Result.failure(error))
                    return@dispatch
                }
                continuation.invokeOnCancellation {
                    Dispatchers.IO.dispatch(continuation.context) { connection.disconnect() }
                }
                try {
                    if (!continuation.isActive || !enabled()) throw CancellationException()
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 7_000
                    connection.readTimeout = 7_000
                    connection.setRequestProperty(
                        "User-Agent",
                        "Rexy/${BuildConfig.VERSION_NAME} (https://github.com/piggyxyzz/Rexy)"
                    )
                    val code = connection.responseCode
                    val retryAfter = connection.retryDelay()
                    if (code == 429 || code == 503) {
                        pause(retryAfter ?: 60.seconds)
                        throw WikimediaBackoff()
                    }
                    // The Action API can return maxlag with HTTP 200 and a Retry-After header.
                    if (retryAfter != null) pause(retryAfter)
                    if (code != 200) throw IOException("Wikimedia HTTP $code")
                    val bytes = connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (!continuation.isActive || !enabled()) throw CancellationException()
                            if (output.size() + count > limit) throw IOException("Wikimedia response too large")
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    continuation.resumeWith(Result.success(bytes))
                } catch (error: Exception) {
                    continuation.resumeWith(Result.failure(error))
                } finally {
                    connection.disconnect()
                }
            }
        }
    }

    private fun HttpURLConnection.retryDelay(): Duration? {
        val header = getHeaderField("Retry-After")?.trim() ?: return null
        val seconds = header.toLongOrNull()
        if (seconds != null) return if (seconds >= 0) seconds.coerceAtLeast(1).seconds else null

        val retryAt = getHeaderFieldDate("Retry-After", -1L)
        if (retryAt < 0) return null
        val serverTime = getHeaderFieldDate("Date", System.currentTimeMillis())
        return (retryAt - serverTime).coerceAtLeast(1_000).milliseconds
    }
}
