package com.pathtv.app.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.pathtv.app.MainActivity
import com.pathtv.app.data.Channel
import com.pathtv.app.data.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Records one channel at a time in the background, shows its progress in a notification,
 * then turns the file into an MP4 and puts it in the gallery (Movies/PathTV).
 */
class RecordService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var stopRequested = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val recordings by lazy { Recordings.get(this) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRequested = true
            ACTION_START -> if (job == null) start(intent)
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        val channelId = intent.getStringExtra(EXTRA_ID).orEmpty()
        val channel = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val url = intent.getStringExtra(EXTRA_URL) ?: return stopSelf()
        val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)
        val startedAt = System.currentTimeMillis()
        val endsAt = if (minutes > 0) startedAt + minutes * 60_000L else null

        createChannel()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIF_ID, progressNotification(channel, 0, startedAt, false), type)

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PathTV:record")
            .apply { acquire(((minutes.takeIf { it > 0 } ?: 360) + 15) * 60_000L) }

        recordings.lastError.value = null
        recordings.active.value = ActiveRecording(channelId, channel, startedAt, endsAt)
        stopRequested = false

        job = scope.launch {
            val work = File(cacheDir, "recording").apply { deleteRecursively(); mkdirs() }
            var lastNotify = 0L
            var stopReason: String? = null
            try {
                val files = HlsRecorder(
                    url = url,
                    userAgent = intent.getStringExtra(EXTRA_UA),
                    referer = intent.getStringExtra(EXTRA_REF),
                    workDir = work,
                    onProgress = { bytes ->
                        recordings.active.value = recordings.active.value?.copy(bytes = bytes)
                        val now = System.currentTimeMillis()
                        if (now - lastNotify > 2000) {
                            lastNotify = now
                            notifications.notify(NOTIF_ID, progressNotification(channel, bytes, startedAt, false))
                        }
                    },
                    shouldStop = {
                        val why = when {
                            stopRequested -> "user"
                            endsAt != null && System.currentTimeMillis() >= endsAt -> "time"
                            freeSpace() < MIN_FREE_BYTES -> "space"
                            else -> null
                        }
                        if (why != null && stopReason == null) {
                            stopReason = why
                            android.util.Log.i("PathTV", "recording stops: $why, free=${freeSpace() / 1048576} MB")
                        }
                        why != null
                    },
                ).run()
                android.util.Log.i("PathTV", "recording ended: ${stopReason ?: "stream ended"}")
                if (stopReason == "space") recordings.lastError.value = "توقف التسجيل لأن مساحة الجهاز قاربت على الامتلاء"

                val durationMs = System.currentTimeMillis() - startedAt
                recordings.active.value = recordings.active.value?.copy(saving = true)
                notifications.notify(NOTIF_ID, progressNotification(channel, files.video.length(), startedAt, true))

                // Same video and sound, just a container every phone and app can play.
                val mp4 = File(work, "out.mp4")
                val final = if (toMp4(files.video, files.audio, mp4)) mp4 else files.video
                val rec = recordings.save(final, channel, startedAt, durationMs)
                doneNotification("تم حفظ تسجيل $channel", "${formatDuration(durationMs)} · ${formatSize(rec.size)}", rec)
            } catch (e: Exception) {
                val msg = e.message ?: "حدث خطأ"
                recordings.lastError.value = "تعذّر التسجيل: $msg"
                doneNotification("تعذّر تسجيل $channel", msg, null)
            } finally {
                work.deleteRecursively()
                recordings.active.value = null
                wakeLock?.takeIf { it.isHeld }?.release()
                ServiceCompat.stopForeground(this@RecordService, ServiceCompat.STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    // Android 15+ limits background data work to a few hours a day; finish cleanly.
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopRequested = true
    }

    override fun onDestroy() {
        stopRequested = true
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun freeSpace(): Long = StatFs(cacheDir.path).availableBytes

    @OptIn(UnstableApi::class)
    private suspend fun toMp4(video: File, audio: File?, output: File): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val transformer = Transformer.Builder(this@RecordService)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(output.length() > 0)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resume(false)
                    }
                })
                .build()
            val item = { f: File -> EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f))) }
            if (audio == null) {
                transformer.start(item(video).build(), output.absolutePath)
            } else {
                // Stream sent picture and sound apart: put them together in one file.
                val composition = Composition.Builder(
                    EditedMediaItemSequence.Builder(item(video).setRemoveAudio(true).build()).build(),
                    EditedMediaItemSequence.Builder(item(audio).setRemoveVideo(true).build()).build(),
                ).build()
                transformer.start(composition, output.absolutePath)
            }
            cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { transformer.cancel() } }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(
                NotificationChannel(NOTIF_CHANNEL, "التسجيل", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "recordings")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(channel: String, bytes: Long, startedAt: Long, saving: Boolean): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, NOTIF_CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (saving) "جاري حفظ التسجيل…" else "● يسجّل: $channel")
            .setContentText(formatSize(bytes))
            .setWhen(startedAt)
            .setUsesChronometer(!saving)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .apply {
                if (saving) setProgress(0, 0, true) else addAction(0, "إيقاف وحفظ", stop)
            }
            .build()
    }

    private fun doneNotification(title: String, text: String, rec: Recording?) {
        val tap = rec?.let {
            PendingIntent.getActivity(this, 2, recordings.viewIntent(it), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        } ?: openApp()
        notifications.notify(
            NOTIF_DONE_ID,
            NotificationCompat.Builder(this, NOTIF_CHANNEL)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build(),
        )
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_URL = "url"
        private const val EXTRA_UA = "ua"
        private const val EXTRA_REF = "ref"
        private const val EXTRA_MINUTES = "minutes"
        private const val NOTIF_CHANNEL = "recording"
        private const val NOTIF_ID = 41
        private const val NOTIF_DONE_ID = 42
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024

        /** [minutes] = 0 records until stopped. */
        fun start(ctx: Context, channel: Channel, source: Source, minutes: Int) {
            val i = Intent(ctx, RecordService::class.java).setAction(ACTION_START)
                .putExtra(EXTRA_ID, channel.id)
                .putExtra(EXTRA_NAME, channel.name)
                .putExtra(EXTRA_URL, source.url)
                .putExtra(EXTRA_UA, source.ua)
                .putExtra(EXTRA_REF, source.ref)
                .putExtra(EXTRA_MINUTES, minutes)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RecordService::class.java).setAction(ACTION_STOP))
        }
    }
}
