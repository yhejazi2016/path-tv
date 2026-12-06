package com.pathtv.app.record

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class Recording(
    val uri: String,
    val title: String,
    val channel: String,
    val createdAt: Long,
    val durationMs: Long,
    val size: Long,
    val mime: String,
)

/** What the recorder is doing right now; null when idle. */
data class ActiveRecording(
    val channelId: String,
    val channel: String,
    val startedAt: Long,
    val endsAt: Long?,
    val bytes: Long = 0,
    val saving: Boolean = false,
)

/** Saved recordings (kept in the phone's Movies/PathTV folder) and the live recording state. */
class Recordings private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("recordings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _items = MutableStateFlow(read())
    val items: StateFlow<List<Recording>> = _items.asStateFlow()

    val active = MutableStateFlow<ActiveRecording?>(null)

    /** Last error message from the recorder, shown once by the UI. */
    val lastError = MutableStateFlow<String?>(null)

    var noticeShown: Boolean
        get() = prefs.getBoolean("notice", false)
        set(v) = prefs.edit().putBoolean("notice", v).apply()

    /** Copies a finished file into the gallery and lists it. */
    fun save(file: File, channel: String, startedAt: Long, durationMs: Long): Recording {
        val mp4 = file.extension == "mp4"
        val mime = if (mp4) "video/mp4" else "video/mp2t"
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(startedAt))
        val safe = channel.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifEmpty { "channel" }
        val name = "PathTV_${safe}_$stamp.${file.extension}"

        val uri: Uri = if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/PathTV")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val r = context.contentResolver
            val u = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذّر الحفظ في المعرض")
            r.openOutputStream(u)!!.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            r.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            u
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "PathTV").apply { mkdirs() }
            val dest = File(dir, name)
            file.copyTo(dest, overwrite = true)
            FileProvider.getUriForFile(context, "${context.packageName}.files", dest)
        }
        val rec = Recording(uri.toString(), name, channel, startedAt, durationMs, file.length(), mime)
        _items.value = listOf(rec) + _items.value
        write()
        return rec
    }

    fun delete(rec: Recording) {
        runCatching { context.contentResolver.delete(Uri.parse(rec.uri), null, null) }
        _items.value = _items.value.filterNot { it.uri == rec.uri }
        write()
    }

    /** Drops entries whose file was removed outside the app (e.g. from the gallery). */
    fun prune() {
        val alive = _items.value.filter { rec ->
            runCatching { context.contentResolver.openFileDescriptor(Uri.parse(rec.uri), "r")?.close() != null }.getOrDefault(false)
        }
        if (alive.size != _items.value.size) {
            _items.value = alive
            write()
        }
    }

    fun viewIntent(rec: Recording): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(rec.uri), rec.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun shareIntent(rec: Recording): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType(rec.mime)
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(rec.uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        "مشاركة التسجيل",
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun read(): List<Recording> =
        prefs.getString("items", null)?.let { runCatching { json.decodeFromString<List<Recording>>(it) }.getOrNull() }
            ?: emptyList()

    private fun write() = prefs.edit().putString("items", json.encodeToString(_items.value)).apply()

    companion object {
        @Volatile private var instance: Recordings? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Recordings(context.applicationContext).also { instance = it }
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}
