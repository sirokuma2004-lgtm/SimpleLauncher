package com.example.simplelauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

/**
 * 通知へのアクセスを得るためだけのサービス。
 * これが許可されていると、他のアプリの再生セッションを読める。
 */
class MediaListener : NotificationListenerService()

fun hasNotificationAccess(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

data class NowPlaying(
    val controller: MediaController,
    val title: String,
    val artist: String,
    val appLabel: String,
    val art: ImageBitmap?,
    val playing: Boolean,
    val position: Long,
    val positionAt: Long,
    val speed: Float,
    val duration: Long,
) {
    /** 今この瞬間の再生位置（ミリ秒）。 */
    fun currentPosition(): Long {
        if (!playing) return position
        val p = position + ((SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
        return if (duration > 0) p.coerceIn(0, duration) else p
    }
}

/** 再生中のセッションを見張る。再生中のものを優先し、なければ最初のものを使う。 */
private class MediaWatcher(private val context: Context, private val onChange: (NowPlaying?) -> Unit) {
    private val msm = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, MediaListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var active: MediaController? = null
    private var artKey: String? = null
    private var art: ImageBitmap? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // 別のセッションが再生を始めたら乗り換えられるよう、選び直す
            if (state?.state != PlaybackState.STATE_PLAYING) refresh() else publish()
        }
        override fun onSessionDestroyed() = refresh()
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

    fun start(): Boolean = try {
        msm.addOnActiveSessionsChangedListener(sessions, component, handler)
        refresh()
        true
    } catch (e: SecurityException) {
        false
    }

    fun stop() {
        runCatching { msm.removeOnActiveSessionsChangedListener(sessions) }
        active?.unregisterCallback(callback)
        active = null
    }

    private fun refresh() = pick(runCatching { msm.getActiveSessions(component) }.getOrNull())

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken != active?.sessionToken) {
            active?.unregisterCallback(callback)
            active = next
            next?.registerCallback(callback, handler)
        }
        publish()
    }

    private fun publish() {
        val c = active ?: return onChange(null)
        val meta = c.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val key = "${c.packageName}/$title/$artist"
        if (key != artKey) {
            artKey = key
            art = (meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.let(::grayscale)
        }
        val state = c.playbackState
        val appLabel = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        onChange(
            NowPlaying(
                controller = c,
                title = title,
                artist = artist,
                appLabel = appLabel,
                art = art,
                playing = state?.state == PlaybackState.STATE_PLAYING,
                position = state?.position ?: 0L,
                positionAt = state?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
                speed = state?.playbackSpeed ?: 1f,
                duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            )
        )
    }

    private fun grayscale(src: Bitmap): ImageBitmap {
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        AndroidCanvas(out).drawBitmap(
            src, null, android.graphics.Rect(0, 0, size, size), paint,
        )
        return out.asImageBitmap()
    }
}

data class MediaState(val granted: Boolean, val now: NowPlaying?)

@Composable
fun rememberMediaState(): MediaState {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasNotificationAccess(context)) }
    var now by remember { mutableStateOf<NowPlaying?>(null) }
    // 設定画面で許可して戻ってきたときに気づけるよう、表示のたびに確かめる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasNotificationAccess(context) }

    DisposableEffect(granted) {
        if (!granted) {
            now = null
            return@DisposableEffect onDispose {}
        }
        val watcher = MediaWatcher(context) { now = it }
        if (!watcher.start()) granted = false
        onDispose { watcher.stop() }
    }
    return MediaState(granted, now)
}

/* ---------------- 表示 ---------------- */

@Composable
fun MusicCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state = rememberMediaState()
    val now = state.now

    Box(modifier.background(Card, RoundedCornerShape(18.dp)).padding(12.dp)) {
        when {
            !state.granted -> Column(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Label("now playing")
                Text("タップして通知へのアクセスを許可", color = Fg, fontSize = 13.sp)
                Label("SimpleLauncher をオンにしてください", color = Accent)
            }

            now == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Color.White.copy(alpha = 0.25f), CircleShape))
                Spacer(Modifier.width(8.dp))
                Label("nothing playing")
            }

            else -> NowPlayingRow(now) { openPlayer(context, now) }
        }
    }
}

private fun openPlayer(context: Context, now: NowPlaying) {
    val opened = runCatching { now.controller.sessionActivity?.send(); now.controller.sessionActivity != null }
        .getOrDefault(false)
    if (!opened) {
        context.packageManager.getLaunchIntentForPackage(now.controller.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?.let { runCatching { context.startActivity(it) } }
    }
}

@Composable
private fun NowPlayingRow(now: NowPlaying, onOpen: () -> Unit) {
    // 再生中だけ 1 秒ごとに進み具合を描き直す
    val position by produceState(now.currentPosition(), now) {
        while (now.playing) {
            value = now.currentPosition()
            delay(1_000)
        }
        value = now.currentPosition()
    }
    val controls = now.controller.transportControls

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .fillMaxHeight()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF222222))
                .clickable(onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            if (now.art != null) {
                Image(now.art, contentDescription = null, contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(8.dp).background(Accent, CircleShape))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Label("now playing · ${now.appLabel}", color = if (now.playing) Accent else Dim)
            Spacer(Modifier.height(4.dp))
            Text(now.title, color = Fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.artist, color = Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            DotProgress(
                if (now.duration > 0) position.toFloat() / now.duration else 0f,
                Modifier.fillMaxWidth().height(6.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ControlButton({ controls.skipToPrevious() }) { SkipGlyph(forward = false) }
            Box(
                Modifier
                    .size(38.dp)
                    .background(Accent, CircleShape)
                    .clickable { if (now.playing) controls.pause() else controls.play() },
                contentAlignment = Alignment.Center,
            ) { PlayPauseGlyph(now.playing) }
            ControlButton({ controls.skipToNext() }) { SkipGlyph(forward = true) }
        }
    }
}

@Composable
private fun ControlButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun DotProgress(fraction: Float, modifier: Modifier) {
    Canvas(modifier) {
        val n = 32
        val step = size.width / n
        val lit = (fraction.coerceIn(0f, 1f) * n).toInt()
        for (i in 0 until n) {
            drawCircle(
                if (i < lit) Fg else Color.White.copy(alpha = 0.15f),
                radius = minOf(step, size.height) * 0.3f,
                center = Offset(i * step + step / 2, size.height / 2),
            )
        }
    }
}

@Composable
private fun PlayPauseGlyph(playing: Boolean) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        if (playing) {
            drawRect(Color.White, Offset(w * 0.15f, 0f), androidx.compose.ui.geometry.Size(w * 0.25f, h))
            drawRect(Color.White, Offset(w * 0.6f, 0f), androidx.compose.ui.geometry.Size(w * 0.25f, h))
        } else {
            drawPath(Path().apply { moveTo(w * 0.2f, 0f); lineTo(w, h / 2); lineTo(w * 0.2f, h); close() }, Color.White)
        }
    }
}

@Composable
private fun SkipGlyph(forward: Boolean) {
    Canvas(Modifier.size(12.dp)) {
        val w = size.width
        val h = size.height
        val tri = Path().apply {
            if (forward) { moveTo(0f, 0f); lineTo(w * 0.75f, h / 2); lineTo(0f, h) }
            else { moveTo(w, 0f); lineTo(w * 0.25f, h / 2); lineTo(w, h) }
            close()
        }
        drawPath(tri, Fg)
        val barX = if (forward) w * 0.78f else 0f
        drawRect(Fg, Offset(barX, 0f), androidx.compose.ui.geometry.Size(w * 0.22f, h))
    }
}
