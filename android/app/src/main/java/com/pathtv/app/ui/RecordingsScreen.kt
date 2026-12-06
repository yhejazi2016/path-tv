package com.pathtv.app.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pathtv.app.record.ActiveRecording
import com.pathtv.app.record.RecordService
import com.pathtv.app.record.Recording
import com.pathtv.app.record.Recordings
import com.pathtv.app.record.formatDuration
import com.pathtv.app.record.formatSize
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val RecRed = Color(0xFFEF4444)

@Composable
fun RecordingsScreen() {
    val ctx = LocalContext.current
    val store = remember { Recordings.get(ctx) }
    val items by store.items.collectAsState()
    val active by store.active.collectAsState()
    val error by store.lastError.collectAsState()
    var toDelete by remember { mutableStateOf<Recording?>(null) }

    LaunchedEffect(Unit) { store.prune() }

    Column(Modifier.fillMaxSize()) {
        Text(
            "تسجيلاتي",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        active?.let { ActiveCard(it) { RecordService.stop(ctx) } }
        error?.let {
            Text(
                it,
                color = RecRed,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).clickable { store.lastError.value = null },
            )
        }
        if (items.isEmpty() && active == null) {
            Box(Modifier.weight(1f)) {
                EmptyView("لا توجد تسجيلات بعد.\nاضغط زر ● أثناء مشاهدة أي قناة لتسجيلها.")
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.uri }) { rec ->
                    RecordingRow(
                        rec,
                        onPlay = {
                            try {
                                ctx.startActivity(store.viewIntent(rec))
                            } catch (e: ActivityNotFoundException) {
                                Toast.makeText(ctx, "لا يوجد تطبيق لتشغيل هذا الملف", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onShare = { ctx.startActivity(store.shareIntent(rec)) },
                        onDelete = { toDelete = rec },
                    )
                }
            }
        }
    }

    toDelete?.let { rec ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("حذف التسجيل؟") },
            text = { Text("سيُحذف «${rec.channel}» من الجهاز نهائياً.") },
            confirmButton = {
                TextButton(onClick = { store.delete(rec); toDelete = null }) { Text("حذف", color = RecRed) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun ActiveCard(a: ActiveRecording, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(a.startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RecRed.copy(alpha = 0.15f))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(RecRed))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(if (a.saving) "جاري حفظ: ${a.channel}" else "يسجّل الآن: ${a.channel}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val left = a.endsAt?.let { " · يتبقى ${formatDuration((it - now).coerceAtLeast(0))}" } ?: ""
            Text("${formatDuration(now - a.startedAt)} · ${formatSize(a.bytes)}$left", fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
        }
        if (!a.saving) {
            Button(onClick = onStop, colors = ButtonDefaults.buttonColors(containerColor = RecRed)) {
                Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إيقاف")
            }
        }
    }
}

@Composable
private fun RecordingRow(rec: Recording, onPlay: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val date = remember(rec.createdAt) { SimpleDateFormat("d MMM yyyy · HH:mm", Locale("ar")).format(Date(rec.createdAt)) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .clickable(onClick = onPlay)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Emerald.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.PlayArrow, "تشغيل", tint = Emerald) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(rec.channel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "$date\n${formatDuration(rec.durationMs)} · ${formatSize(rec.size)}" + if (rec.mime != "video/mp4") " · TS" else "",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.6f),
                textAlign = TextAlign.Start,
            )
        }
        IconButton(onClick = onShare) { Icon(Icons.Filled.Share, "مشاركة", tint = Color.White.copy(alpha = 0.8f)) }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "حذف", tint = Color.White.copy(alpha = 0.8f)) }
    }
}
