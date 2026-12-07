/*
 * Copyright (C) 2026 The PenguinOS Project
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.media.remedia.motionart

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

object LunarisMotionArt {
    enum class Kind(val key: String, val targetWidth: Int, val suffix: String) {
        SQUARE("motionDetailSquare", 768, ""),
        TALL("motionDetailTall", 830, "-tall"),
    }

    internal data class ViviEntry(val song: String, val artist: String, val url: String)

    private const val TAG = "LunarisMotionArt"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/138.0 Mobile Safari/537.36"
    private const val MAX_BYTES = 24L * 1024 * 1024
    private const val MAX_CACHED = 40
    private const val MAX_CACHE_BYTES = 96L * 1024 * 1024
    private const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
    private const val MISS_TTL_MS = 60L * 60 * 1000
    private const val MAX_LOOKUPS = 256
    private const val MAX_APPLE_ALBUMS = 2
    private const val TIDAL_SEARCH = "https://api.tidal.com/v1/search"
    private const val TIDAL_TOKEN = "vNVdglQOjFJJGG2U"
    private const val VIVI_MANIFEST = "https://vivimusicanvas.mkmdevilmi.workers.dev/canvas.json"
    private const val FALLBACK_RETRY_MS = 30L * 60 * 1000
    private const val SAMPLE_BUFFER_BYTES = 2 * 1024 * 1024

    private val ARTIST_SEPARATORS =
        Regex(
            "\\s*[,&]\\s*|\\s+(?:x|×|feat\\.?|ft\\.?|featuring|with)\\s+",
            RegexOption.IGNORE_CASE,
        )
    private val FEATURE_TAIL =
        Regex("\\s+(?:feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)
    private val VERSION_WORDS =
        Regex(
            "\\b(?:remix|acoustic|live|instrumental|karaoke|sped up|slowed|reverb|demo)\\b",
            RegexOption.IGNORE_CASE,
        )
    private val CHANNEL_SUFFIX = Regex("(?:\\s*-\\s*topic|vevo)$", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("\\p{Mn}+")
    private val BRACKETS = Regex("\\(.*?\\)|\\[.*?]")
    private val SYMBOLS = Regex("[^\\p{L}\\p{N}]")
    private val TIDAL_COVER = Regex("[0-9a-fA-F]+(?:-[0-9a-fA-F]+){4}")
    private val COMPILATION_MARKERS = listOf("playlist", "essentials", "dj mix", "mixed by")

    private data class Lookup(val name: String?, val time: Long)

    private val lock = Mutex()
    private val lookups = LinkedHashMap<String, Lookup>(MAX_LOOKUPS, 0.75f, true)
    private var viviEntries: List<ViviEntry> = emptyList()
    private var viviRefreshTime = 0L
    private var tidalRetryTime = 0L

    suspend fun find(
        context: Context,
        artist: String,
        title: String,
        kind: Kind = Kind.SQUARE,
    ): File? =
        withContext(Dispatchers.IO) {
            if (normalise(artist).isEmpty() || normalise(title).isEmpty()) return@withContext null
            lock.withLock {
                currentCoroutineContext().ensureActive()
                val dir = File(context.createDeviceProtectedStorageContext().cacheDir, "motion_art")
                val key = "$dir\u0000$artist\u0000$title\u0000$kind"
                val now = SystemClock.elapsedRealtime()
                val known = lookups[key]
                if (known != null) {
                    if (known.name == null && now - known.time < MISS_TTL_MS)
                        return@withLock null
                    val cached = known.name?.let { File(dir, "$it.mp4") }
                    if (cached != null && isCached(cached)) {
                        cached.setLastModified(System.currentTimeMillis())
                        return@withLock cached
                    }
                }
                try {
                    val name = resolve(dir, artist, title, kind)
                    rememberLookup(key, Lookup(name, now))
                    val file = name?.let { File(dir, "$it.mp4") } ?: return@withLock null
                    file.setLastModified(System.currentTimeMillis())
                    trim(dir)
                    file
                } catch (e: IOException) {
                    Log.w(TAG, "Motion art lookup failed", e)
                    null
                } catch (e: JSONException) {
                    Log.w(TAG, "Invalid motion art response", e)
                    null
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "Invalid motion art URL", e)
                    null
                }
            }
        }

    private fun rememberLookup(key: String, lookup: Lookup) {
        lookups[key] = lookup
        if (lookups.size > MAX_LOOKUPS) lookups.remove(lookups.keys.first())
    }

    private suspend fun resolve(dir: File, artist: String, title: String, kind: Kind): String? {
        var failure: Exception? = null
        try {
            fromApple(dir, artist, title, kind)?.let { return it }
        } catch (e: Exception) {
            if (!isLookupFailure(e)) throw e
            failure = e
        }
        if (kind == Kind.SQUARE) {
            fallback("Tidal") { fromTidal(dir, artist, title) }?.let { return it }
            fallback("Vivi") { fromVivi(dir, artist, title) }?.let { return it }
        }
        failure?.let { throw it }
        return null
    }

    private suspend fun fallback(source: String, lookup: suspend () -> String?): String? {
        currentCoroutineContext().ensureActive()
        return try {
            lookup()
        } catch (e: Exception) {
            if (!isLookupFailure(e)) throw e
            Log.w(TAG, "$source motion art lookup failed", e)
            null
        }
    }

    private fun isLookupFailure(e: Exception) =
        e is IOException || e is JSONException || e is IllegalArgumentException

    private suspend fun fromApple(dir: File, artist: String, title: String, kind: Kind): String? {
        val country = Locale.getDefault().country.lowercase(Locale.ROOT).ifEmpty { "us" }
        val term = URLEncoder.encode("$artist $title", "UTF-8")
        val search =
            fetch(
                "https://itunes.apple.com/search?term=$term&entity=song&limit=10&country=$country"
            )
        for ((id, page) in parseAlbums(search, artist, title).take(MAX_APPLE_ALBUMS)) {
            val name = "$id${kind.suffix}"
            val target = File(dir, "$name.mp4")
            if (isCached(target) || downloadApple(page, kind, target)) return name
        }
        return null
    }

    internal fun parseAlbums(
        search: String,
        artist: String,
        title: String,
    ): List<Pair<String, String>> {
        val results = JSONObject(search).optJSONArray("results") ?: return emptyList()
        val albums = LinkedHashMap<String, String>()
        for (i in 0 until results.length()) {
            val song = results.optJSONObject(i) ?: continue
            val credits = listOf(song.optString("artistName"))
            if (!matches(song.optString("trackName"), credits, artist, title)) continue
            if (normalise(song.optString("collectionArtistName")) == "variousartists") continue
            val collection = song.optString("collectionName").lowercase(Locale.ROOT)
            if (COMPILATION_MARKERS.any(collection::contains)) continue
            val id = song.optLong("collectionId").takeIf { it > 0 } ?: continue
            val page = song.optString("collectionViewUrl").substringBefore('?')
            if (page.startsWith("https://")) albums.putIfAbsent(id.toString(), page)
        }
        return albums.toList()
    }

    private suspend fun fromTidal(dir: File, artist: String, title: String): String? {
        val now = SystemClock.elapsedRealtime()
        if (now < tidalRetryTime) return null
        val country = Locale.getDefault().country.uppercase(Locale.ROOT).ifEmpty { "US" }
        val query = URLEncoder.encode("$artist $title", "UTF-8")
        val search =
            try {
                fetch(
                    "$TIDAL_SEARCH?query=$query&limit=10&types=TRACKS&countryCode=$country",
                    mapOf("X-Tidal-Token" to TIDAL_TOKEN),
                )
            } catch (e: IOException) {
                tidalRetryTime = now + FALLBACK_RETRY_MS
                throw e
            }
        val cover = parseTidal(search, artist, title) ?: return null
        val name = "tidal-$cover"
        val target = File(dir, "$name.mp4")
        val url = "https://resources.tidal.com/videos/${cover.replace('-', '/')}/1280x1280.mp4"
        return name.takeIf { isCached(target) || downloadFile(url, target) }
    }

    internal fun parseTidal(search: String, artist: String, title: String): String? {
        val items = JSONObject(search).optJSONObject("tracks")?.optJSONArray("items") ?: return null
        for (i in 0 until items.length()) {
            val track = items.optJSONObject(i) ?: continue
            val credits = track.optJSONArray("artists")
            val names =
                (0 until (credits?.length() ?: 0)).mapNotNull {
                    credits?.optJSONObject(it)?.optString("name")
                }
            if (!matches(track.optString("title"), names, artist, title)) continue
            val cover = track.optJSONObject("album")?.optString("videoCover").orEmpty()
            if (TIDAL_COVER.matches(cover)) return cover
        }
        return null
    }

    private suspend fun fromVivi(dir: File, artist: String, title: String): String? {
        val now = SystemClock.elapsedRealtime()
        if (now >= viviRefreshTime) {
            try {
                viviEntries = parseVivi(fetch(VIVI_MANIFEST))
            } catch (e: Exception) {
                if (!isLookupFailure(e)) throw e
                Log.w(TAG, "Vivi motion art manifest unavailable", e)
            }
            viviRefreshTime = now + FALLBACK_RETRY_MS
        }
        val url =
            viviEntries.firstOrNull { matches(it.song, listOf(it.artist), artist, title) }?.url
                ?: return null
        val path = URL(url).path
        val name = "vivi-" + path.trim('/').replace(Regex("[^A-Za-z0-9]"), "_")
        val target = File(dir, "$name.mp4")
        if (isCached(target)) return name
        val downloaded =
            when {
                path.endsWith(".mp4") -> downloadFile(url, target, videoOnly = true)
                path.endsWith(".m3u8") -> downloadHls(url, Kind.SQUARE.targetWidth, target)
                else -> false
            }
        return name.takeIf { downloaded }
    }

    internal fun parseVivi(manifest: String): List<ViviEntry> {
        val items = JSONObject(manifest).optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val url = item.optString("url")
            if (!url.startsWith("https://")) return@mapNotNull null
            ViviEntry(item.optString("song"), item.optString("artist"), url)
        }
    }

    internal fun matches(
        gotTitle: String,
        gotArtists: List<String>,
        artist: String,
        title: String,
    ): Boolean {
        val wantedTitle = titleKey(title)
        if (wantedTitle.isEmpty() || titleKey(gotTitle) != wantedTitle) return false
        if (!versions(title).containsAll(versions(gotTitle))) return false
        val primary = artists(artist).firstOrNull() ?: return false
        return gotArtists.any { primary in artists(it) }
    }

    private fun titleKey(text: String) =
        normalise(text.substringBefore(" - ").ifBlank { text }.replace(FEATURE_TAIL, ""))

    private fun versions(text: String) =
        VERSION_WORDS.findAll(text).map { it.value.lowercase(Locale.ROOT) }.toSet()

    private fun artists(text: String) =
        text
            .trim()
            .replace(CHANNEL_SUFFIX, "")
            .split(ARTIST_SEPARATORS)
            .map(::normalise)
            .filter(String::isNotEmpty)

    private fun normalise(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(MARKS, "")
            .lowercase(Locale.ROOT)
            .replace(BRACKETS, "")
            .replace(SYMBOLS, "")

    private fun isCached(file: File) = file.isFile && file.length() in 1..MAX_BYTES

    private suspend fun downloadApple(page: String, kind: Kind, target: File): Boolean {
        val html = fetch(page)
        val key = "\"${kind.key}\""
        val start = html.indexOf(key)
        if (start < 0) return false
        val valueStart = html.indexOf(':', start + key.length)
        if (valueStart < 0) return false
        val detail =
            JSONTokener(html.substring(valueStart + 1)).nextValue() as? JSONObject ?: return false
        val video = detail.optString("video")
        if (video.isBlank() || !URL(video).path.endsWith(".m3u8")) return false
        return downloadHls(video, kind.targetWidth, target)
    }

    private suspend fun downloadHls(video: String, targetWidth: Int, target: File): Boolean {
        val best = selectVariant(fetch(video), video, targetWidth) ?: return false
        val map = completeMap(fetch(best), best) ?: return false
        return downloadFile(map, target)
    }

    private suspend fun downloadFile(
        url: String,
        target: File,
        videoOnly: Boolean = false,
    ): Boolean {
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        try {
            val connection = open(url)
            try {
                if (
                    connection.responseCode != HttpURLConnection.HTTP_OK ||
                        connection.contentLengthLong > MAX_BYTES
                )
                    return false
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_BYTES)
                                throw IOException("Motion art exceeds cache limit")
                            output.write(buffer, 0, count)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            currentCoroutineContext().ensureActive()
            if (partial.length() !in 1..MAX_BYTES) return false
            return if (videoOnly) keepVideo(partial, target) else partial.renameTo(target)
        } finally {
            partial.delete()
        }
    }

    private fun keepVideo(source: File, target: File): Boolean {
        val extractor = MediaExtractor()
        val stripped = File(target.path + ".video")
        try {
            extractor.setDataSource(source.path)
            val track =
                (0 until extractor.trackCount).firstOrNull {
                    val mime = extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    mime?.startsWith("video/") == true
                } ?: return false
            if (extractor.trackCount == 1) return source.renameTo(target)
            copyTrack(extractor, track, stripped)
            return stripped.length() in 1..MAX_BYTES && stripped.renameTo(target)
        } catch (e: IOException) {
            Log.w(TAG, "Cannot read motion art video", e)
            return false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Cannot strip motion art audio", e)
            return false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Cannot strip motion art audio", e)
            return false
        } finally {
            extractor.release()
            stripped.delete()
        }
    }

    private fun copyTrack(extractor: MediaExtractor, track: Int, output: File) {
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION))
            }
            val index = muxer.addTrack(format)
            val size =
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxOf(format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), SAMPLE_BUFFER_BYTES)
                } else {
                    SAMPLE_BUFFER_BYTES
                }
            val buffer = ByteBuffer.allocate(size)
            val info = MediaCodec.BufferInfo()
            muxer.start()
            while (true) {
                val count = extractor.readSampleData(buffer, 0)
                if (count < 0) break
                val flags =
                    if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                info.set(0, count, extractor.sampleTime, flags)
                muxer.writeSampleData(index, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
    }

    internal fun selectVariant(playlist: String, video: String, targetWidth: Int): String? {
        val master = playlist.lines()
        var best: String? = null
        var bestDistance = Int.MAX_VALUE
        for (i in master.indices) {
            val line = master[i]
            if (!line.startsWith("#EXT-X-STREAM-INF") || !line.contains("avc1")) continue
            val width =
                Regex("RESOLUTION=(\\d+)x").find(line)?.groupValues?.get(1)?.toIntOrNull()
                    ?: continue
            val uri = master.getOrNull(i + 1)?.trim().orEmpty()
            if (uri.isEmpty() || uri.startsWith("#")) continue
            val distance = abs(width - targetWidth)
            if (distance < bestDistance) {
                best = URL(URL(video), uri).toString()
                bestDistance = distance
            }
        }
        return best
    }

    internal fun completeMap(playlist: String, variant: String): String? {
        val line =
            playlist.lineSequence().firstOrNull { it.startsWith("#EXT-X-MAP:") } ?: return null
        val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return null
        val map = URL(URL(variant), uri).toString()
        if (line.contains("BYTERANGE=")) {
            val segments =
                playlist
                    .lineSequence()
                    .map(String::trim)
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toList()
            if (segments.isEmpty() || segments.any { URL(URL(variant), it).toString() != map }) {
                return null
            }
        }
        return map
    }

    private fun trim(dir: File) {
        val files = dir.listFiles { file -> file.name.endsWith(".mp4") } ?: return
        var bytes = 0L
        files
            .sortedByDescending { it.lastModified() }
            .forEachIndexed { index, file ->
                bytes += file.length()
                if (index >= MAX_CACHED || bytes > MAX_CACHE_BYTES) file.delete()
            }
    }

    private fun open(url: String, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        val parsed = URL(url)
        if (parsed.protocol != "https") throw IOException("Unsupported motion art URL")
        return (parsed.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
    }

    private suspend fun fetch(url: String, headers: Map<String, String> = emptyMap()): String {
        val connection = open(url, headers)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            if (connection.contentLengthLong > MAX_RESPONSE_BYTES) {
                throw IOException("Motion art response exceeds limit")
            }
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size().toLong() + count > MAX_RESPONSE_BYTES) {
                        throw IOException("Motion art response exceeds limit")
                    }
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}
