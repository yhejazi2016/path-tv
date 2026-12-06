package com.pathtv.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.pathtv.app.data.Channel
import com.pathtv.app.data.Library
import com.pathtv.app.data.Source
import com.pathtv.app.ui.ChannelLogo
import com.pathtv.app.ui.Emerald
import com.pathtv.app.ui.PathTheme
import com.pathtv.app.ui.RecRed
import com.pathtv.app.record.RecordService
import com.pathtv.app.record.Recordings
import com.pathtv.app.record.formatDuration
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json

private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

class PlayerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val channel = intent.getStringExtra(EXTRA)?.let { Json.decodeFromString<Channel>(it) } ?: return finish()

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent { PathTheme { PlayerScreen(channel, onBack = ::finish) } }
    }

    companion object {
        private const val EXTRA = "channel"
        fun intent(ctx: Context, ch: Channel): Intent =
            Intent(ctx, PlayerActivity::class.java).putExtra(EXTRA, Json.encodeToString(ch))
    }
}

private enum class Status { Loading, Playing, Error }

@OptIn(UnstableApi::class)
@Composable
private fun PlayerScreen(channel: Channel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val library = remember { Library.get(ctx) }
    val favorites by library.favorites.collectAsState()
    val isFav = favorites.any { it.id == channel.id }

    var idx by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) } // bump to retry from the start
    var status by remember { mutableStateOf(Status.Loading) }
    var controlsVisible by remember { mutableStateOf(true) }

    // Recording
    val recordings = remember { Recordings.get(ctx) }
    val activeRec by recordings.active.collectAsState()
    val recordingThis = activeRec?.channelId == channel.id
    var recDialog by remember { mutableStateOf(false) }
    var pendingMinutes by remember { mutableStateOf<Int?>(null) }
    val startRecording: (Int) -> Unit = { minutes ->
        channel.sources.getOrNull(idx)?.let { RecordService.start(ctx, channel, it, minutes) }
        recordings.noticeShown = true
        Toast.makeText(ctx, "بدأ التسجيل، يمكنك متابعته من الإشعارات", Toast.LENGTH_SHORT).show()
    }
    // Ask for notifications (Android 13+) so the recording's progress and stop button show up.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingMinutes?.let(startRecording)
        pendingMinutes = null
    }
    val onRecordClick: () -> Unit = {
        val other = activeRec
        when {
            recordingThis -> RecordService.stop(ctx)
            other != null -> Toast.makeText(ctx, "يوجد تسجيل جارٍ لقناة ${other.channel}، أوقفه أولاً", Toast.LENGTH_LONG).show()
            else -> recDialog = true
        }
    }

    val player = remember { ExoPlayer.Builder(ctx).build().apply { playWhenReady = true } }

    // Try the next source, or show the error when none are left.
    val advance: () -> Unit = {
        if (idx + 1 < channel.sources.size) idx++ else status = Status.Error
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = advance()
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) status = Status.Playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Pause in background, resume in foreground.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> player.pause()
                Lifecycle.Event.ON_START -> player.play()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(idx, attempt) {
        val src = channel.sources.getOrNull(idx) ?: run { status = Status.Error; return@LaunchedEffect }
        status = Status.Loading
        player.setMediaSource(mediaSource(ctx, src))
        player.prepare()
        player.play()
        // A source that never starts within 20s counts as failed.
        delay(20_000)
        if (player.playbackState != Player.STATE_READY) advance()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    this.player = player
                    useController = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setShowFastForwardButton(false)
                    setShowRewindButton(false)
                    controllerShowTimeoutMs = 3500
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                        controlsVisible = v == android.view.View.VISIBLE
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Top bar: shown together with the player controls.
        if (controlsVisible || status != Status.Playing) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
                ChannelLogo(channel.logo, channel.name, Modifier.size(width = 44.dp, height = 30.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    channel.name,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (channel.sources.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        channel.sources.forEachIndexed { i, s ->
                            Text(
                                s.q ?: "مصدر ${i + 1}",
                                fontSize = 12.sp,
                                color = if (i == idx) Color.Black else Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (i == idx) Emerald else Color.White.copy(alpha = 0.15f))
                                    .clickable { idx = i; attempt++ }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                if (recordingThis) {
                    RecChip(activeRec!!.startedAt, activeRec!!.saving, onClick = onRecordClick)
                } else {
                    IconButton(onClick = onRecordClick) { Icon(Icons.Filled.FiberManualRecord, "تسجيل", tint = RecRed) }
                }
                IconButton(onClick = { library.toggleFavorite(channel) }) {
                    Icon(
                        if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        "مفضلة",
                        tint = if (isFav) Color(0xFFFBBF24) else Color.White,
                    )
                }
            }
        }

        // Keep a small REC mark on screen while the controls are hidden.
        if (recordingThis && !(controlsVisible || status != Status.Playing)) {
            Box(Modifier.align(Alignment.TopEnd).padding(14.dp)) {
                RecChip(activeRec!!.startedAt, activeRec!!.saving, onClick = onRecordClick)
            }
        }

        if (recDialog) {
            AlertDialog(
                onDismissRequest = { recDialog = false },
                title = { Text("تسجيل ${channel.name}") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("يستمر التسجيل في الخلفية حتى لو أغلقت التطبيق، ويُحفظ في المعرض داخل مجلد Movies/PathTV.")
                        if (!recordings.noticeShown) {
                            Spacer(Modifier.height(8.dp))
                            Text("للاستخدام الشخصي فقط، لا تُعِد نشر ما تسجّله.", color = Color(0xFFFBBF24), fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(12.dp))
                        listOf(0 to "حتى أوقفه", 30 to "30 دقيقة", 60 to "ساعة", 120 to "ساعتان").forEach { (m, label) ->
                            OutlinedButton(
                                onClick = {
                                    recDialog = false
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        pendingMinutes = m
                                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        startRecording(m)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(label) }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { recDialog = false }) { Text("إلغاء") } },
            )
        }

        if (status == Status.Error) {
            Column(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("تعذّر تشغيل هذه القناة", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "قد يكون البث متوقفاً حالياً أو محجوباً في منطقتك. جرّب قناة أخرى.",
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { idx = 0; attempt++ }) { Text("إعادة المحاولة", color = Color.White) }
                    Button(onClick = onBack) { Text("رجوع للقنوات") }
                }
            }
        }
    }
}

@Composable
private fun RecChip(startedAt: Long, saving: Boolean, onClick: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(RecRed)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
        Spacer(Modifier.width(6.dp))
        Text(if (saving) "حفظ…" else "REC ${formatDuration(now - startedAt)}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(UnstableApi::class)
private fun mediaSource(ctx: Context, src: Source) = run {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(src.ua ?: BROWSER_UA)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)
    src.ref?.let { http.setDefaultRequestProperties(mapOf("Referer" to it, "Origin" to it.trimEnd('/'))) }

    val item = MediaItem.Builder().setUri(src.url).apply {
        val u = src.url.lowercase()
        when {
            ".m3u8" in u -> setMimeType(MimeTypes.APPLICATION_M3U8)
            ".mpd" in u -> setMimeType(MimeTypes.APPLICATION_MPD)
        }
    }.build()
    DefaultMediaSourceFactory(ctx).setDataSourceFactory(http).createMediaSource(item)
}
