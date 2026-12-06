package com.pathtv.app.record

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

/** What was recorded: the video (usually with sound), plus separate audio when the stream sends it apart. */
data class RecordedFiles(val video: File, val audio: File?)

/** Thrown for streams we must not or cannot record (DRM / unsupported encryption). */
class NotRecordableException(message: String) : Exception(message)

/**
 * Saves a live stream to a file by downloading its pieces as they are published.
 * HLS (.m3u8): picks the best variant, follows the live playlist and appends each new
 * segment (AES-128 segments are decrypted, as any player does; DRM is refused).
 * Anything else is treated as a continuous stream and written as it arrives.
 */
class HlsRecorder(
    private val url: String,
    private val userAgent: String?,
    private val referer: String?,
    private val workDir: File,
    private val onProgress: (bytes: Long) -> Unit,
    private val shouldStop: () -> Boolean,
) {
    private val bytes = AtomicLong()
    private val keys = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** Records until [shouldStop] or the stream ends. */
    suspend fun run(): RecordedFiles {
        val first = open(url)
        val finalUrl = first.url.toString()
        val type = first.contentType.orEmpty()
        val looksHls = type.contains("mpegurl", true) || Regex("\\.m3u8?(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(finalUrl)
        if (!looksHls) {
            val out = File(workDir, "rec.ts")
            first.inputStream.use { input ->
                FileOutputStream(out).use { o -> copyStream(input, o) }
            }
            return RecordedFiles(out, null)
        }
        val text = first.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        first.disconnect()
        if (!text.contains("#EXT-X-STREAM-INF")) return RecordedFiles(followPlaylist(finalUrl, text, null, "rec"), null)

        val (videoUrl, audioUrl) = bestVariant(text, finalUrl)
        if (audioUrl == null) return RecordedFiles(followPlaylist(videoUrl, null, null, "rec"), null)

        // Sound comes as its own stream: record both from the same piece so they line up.
        val videoText = getText(videoUrl)
        val audioText = getText(audioUrl)
        val v = parseMedia(videoText, videoUrl)
        val a = parseMedia(audioText, audioUrl)
        val start = v.mediaSequence + v.segments.size - 1 - 3
        val aStart = if (start in a.mediaSequence until a.mediaSequence + a.segments.size) start
            else a.mediaSequence + a.segments.size - 1 - 3
        return coroutineScope {
            val audio = async { runCatching { followPlaylist(audioUrl, audioText, aStart, "audio") }.getOrNull() }
            val video = followPlaylist(videoUrl, videoText, start, "rec")
            RecordedFiles(video, audio.await())
        }
    }

    /** Appends each new piece of a live playlist to "[name].ts" (or .mp4), starting after [startAfter]. */
    private suspend fun followPlaylist(mediaUrl: String, firstText: String?, startAfter: Long?, name: String): File {
        var out: File? = null
        var stream: OutputStream? = null
        var lastSeq = startAfter ?: -1L
        var lastNew = System.currentTimeMillis()
        var pending = firstText
        try {
            while (coroutineContext.isActive && !shouldStop()) {
                val text = pending ?: getText(mediaUrl)
                pending = null
                val pl = parseMedia(text, mediaUrl)

                // A restarted stream numbers its pieces from scratch.
                if (pl.mediaSequence + pl.segments.size - 1 < lastSeq) lastSeq = pl.mediaSequence - 1
                // Start near the live edge, not minutes back.
                if (lastSeq < 0) lastSeq = pl.mediaSequence + pl.segments.size - 1 - 3

                for ((i, seg) in pl.segments.withIndex()) {
                    val seq = pl.mediaSequence + i
                    if (seq <= lastSeq) continue
                    if (shouldStop()) break
                    if (out == null) {
                        out = File(workDir, if (seg.map != null) "$name.mp4" else "$name.ts")
                        stream = FileOutputStream(out).buffered(256 * 1024)
                        seg.map?.let { write(stream!!, fetch(it)) }
                    }
                    val data = try {
                        fetch(seg.uri)
                    } catch (e: IOException) {
                        null // skip one missing piece rather than stopping the recording
                    }
                    if (data != null) write(stream!!, decrypt(data, seg, seq))
                    lastSeq = seq
                    lastNew = System.currentTimeMillis()
                }
                if (pl.ended) break
                if (System.currentTimeMillis() - lastNew > 60_000) throw IOException("البث توقف عن إرسال الصورة")
                delay((pl.targetDuration * 500L).coerceIn(1000, 6000))
            }
        } finally {
            stream?.close()
        }
        return out ?: throw IOException("لم يُسجَّل أي جزء من البث")
    }

    private fun write(o: OutputStream, data: ByteArray) {
        o.write(data)
        onProgress(bytes.addAndGet(data.size.toLong()))
    }

    private fun copyStream(input: java.io.InputStream, o: OutputStream) {
        val buf = ByteArray(64 * 1024)
        while (!shouldStop()) {
            val n = input.read(buf)
            if (n < 0) break
            o.write(buf, 0, n)
            onProgress(bytes.addAndGet(n.toLong()))
        }
    }

    // --- playlist parsing ---

    private data class Segment(val uri: String, val keyMethod: String?, val keyUri: String?, val iv: ByteArray?, val map: String?)
    private data class Media(val targetDuration: Int, val mediaSequence: Long, val segments: List<Segment>, val ended: Boolean)

    /** Highest-quality variant, plus its separate audio playlist if it has one. */
    private fun bestVariant(text: String, base: String): Pair<String, String?> {
        var best: String? = null
        var bestGroup: String? = null
        var bestBw = -1L
        val lines = text.lines()
        for ((i, line) in lines.withIndex()) {
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("[:,]BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
            if (bw > bestBw) {
                bestBw = bw
                best = uri.trim()
                bestGroup = attr(line, "AUDIO")
            }
        }
        val b = URL(base)
        val video = URL(b, best ?: throw IOException("قائمة البث فارغة")).toString()
        val renditions = lines.filter {
            it.startsWith("#EXT-X-MEDIA:") && attr(it, "TYPE") == "AUDIO" && attr(it, "GROUP-ID") == bestGroup && attr(it, "URI") != null
        }
        val audio = (renditions.firstOrNull { attr(it, "DEFAULT") == "YES" } ?: renditions.firstOrNull())
            ?.let { URL(b, attr(it, "URI")!!).toString() }
        return video to audio
    }

    private fun parseMedia(text: String, base: String): Media {
        if (!text.trimStart().startsWith("#EXTM3U")) throw IOException("رد غير متوقع من الخادم")
        var target = 6
        var seq = 0L
        var ended = false
        var keyMethod: String? = null
        var keyUri: String? = null
        var iv: ByteArray? = null
        var map: String? = null
        val segs = ArrayList<Segment>()
        val b = URL(base)
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> target = line.substringAfter(':').toDoubleOrNull()?.toInt() ?: target
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = line.substringAfter(':').toLongOrNull() ?: 0
                line.startsWith("#EXT-X-ENDLIST") -> ended = true
                line.startsWith("#EXT-X-KEY:") -> {
                    keyMethod = attr(line, "METHOD")
                    when (keyMethod) {
                        null, "NONE" -> { keyMethod = null; keyUri = null; iv = null }
                        "AES-128" -> {
                            keyUri = attr(line, "URI")?.let { URL(b, it).toString() }
                            iv = attr(line, "IV")?.let(::hex)
                        }
                        else -> throw NotRecordableException("هذه القناة محمية ولا يمكن تسجيلها")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> map = attr(line, "URI")?.let { URL(b, it).toString() }
                line.isNotEmpty() && !line.startsWith("#") -> segs += Segment(URL(b, line).toString(), keyMethod, keyUri, iv, map)
            }
        }
        return Media(target, seq, segs, ended)
    }

    private fun attr(line: String, name: String): String? =
        Regex("[:,]$name=(\"([^\"]*)\"|[^,]*)").find(line)?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[1] } }

    private fun hex(s: String): ByteArray {
        val h = s.removePrefix("0x").removePrefix("0X").padStart(32, '0')
        return ByteArray(16) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun decrypt(data: ByteArray, seg: Segment, seq: Long): ByteArray {
        if (seg.keyMethod != "AES-128" || seg.keyUri == null) return data
        val key = keys.getOrPut(seg.keyUri) { fetch(seg.keyUri) }
        val iv = seg.iv ?: ByteArray(16).also { for (i in 0 until 8) it[15 - i] = (seq shr (8 * i)).toByte() }
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c.doFinal(data)
    }

    // --- networking ---

    private fun open(u: String): HttpURLConnection {
        var current = URL(u)
        repeat(6) {
            val c = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", userAgent ?: BROWSER_UA)
                referer?.let {
                    setRequestProperty("Referer", it)
                    setRequestProperty("Origin", it.trimEnd('/'))
                }
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("HTTP $code")
                c.disconnect()
                current = URL(current, loc) // also handles http <-> https
                return@repeat
            }
            if (code !in 200..299) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            return c
        }
        throw IOException("تحويلات كثيرة")
    }

    private fun fetch(u: String): ByteArray = open(u).let { c -> c.inputStream.use { it.readBytes() }.also { c.disconnect() } }

    private fun getText(u: String) = fetch(u).toString(Charsets.UTF_8)
}
