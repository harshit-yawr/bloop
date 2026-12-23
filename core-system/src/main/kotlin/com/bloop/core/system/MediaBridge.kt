package com.bloop.core.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import com.bloop.core.design.BloopColors

/**
 * Universal media deck powered by MediaSessionManager.
 * Supports Spotify, YouTube Music, Apple Music, podcasts, browsers, and multi-session switching.
 */
class MediaBridge(
    private val context: Context,
    private val eventBus: IslandEventBus
) {
    private val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private var currentSessions: List<MediaController> = emptyList()
    private var selectedIndex: Int = 0
    private var listenerComponent: ComponentName? = null

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        onControllersUpdated(controllers.orEmpty())
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishSnapshot()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishSnapshot()
        override fun onSessionDestroyed() = refreshSessions()
    }

    fun attachListener(listener: BloopNotificationListener) {
        val cn = ComponentName(context, BloopNotificationListener::class.java)
        listenerComponent = cn
        runCatching {
            sessionManager.addOnActiveSessionsChangedListener(sessionsChanged, cn)
            onControllersUpdated(sessionManager.getActiveSessions(cn))
        }
    }

    fun detachListener() {
        runCatching { sessionManager.removeOnActiveSessionsChangedListener(sessionsChanged) }
        currentSessions.forEach { runCatching { it.unregisterCallback(controllerCallback) } }
        currentSessions = emptyList()
        listenerComponent = null
    }

    fun refreshSessions() {
        val cn = listenerComponent ?: return
        runCatching { onControllersUpdated(sessionManager.getActiveSessions(cn)) }
    }

    private fun onControllersUpdated(controllers: List<MediaController>) {
        currentSessions.forEach { runCatching { it.unregisterCallback(controllerCallback) } }
        currentSessions = controllers.sortedByDescending {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        if (selectedIndex >= currentSessions.size) selectedIndex = 0
        currentSessions.forEach { runCatching { it.registerCallback(controllerCallback) } }
        publishSnapshot()
    }

    fun cycleSession(delta: Int = 1) {
        if (currentSessions.size <= 1) return
        selectedIndex = (selectedIndex + delta + currentSessions.size) % currentSessions.size
        publishSnapshot()
    }

    fun togglePlayPause() {
        val c = activeController() ?: return
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        runCatching {
            if (playing) c.transportControls.pause() else c.transportControls.play()
        }
    }

    fun pause() {
        runCatching { activeController()?.transportControls?.pause() }
    }

    fun next() {
        runCatching { activeController()?.transportControls?.skipToNext() }
    }

    fun previous() {
        runCatching { activeController()?.transportControls?.skipToPrevious() }
    }

    fun seekTo(positionMs: Long) {
        runCatching { activeController()?.transportControls?.seekTo(positionMs.coerceAtLeast(0L)) }
    }

    fun openSourceApp(): Boolean {
        val c = activeController() ?: return false
        val pi = c.sessionActivity
        if (pi != null && BloopNotificationListener.sendPendingIntent(context, pi)) return true
        val launch = context.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch); true }.getOrDefault(false)
    }

    fun openOutputSwitcher() {
        val intents = listOf(
            Intent("com.android.settings.panel.action.MEDIA_OUTPUT"),
            Intent(Settings.Panel.ACTION_VOLUME),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        )
        for (i in intents) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(i); true }.getOrDefault(false)) return
        }
    }

    private fun activeController(): MediaController? =
        currentSessions.getOrNull(selectedIndex) ?: currentSessions.firstOrNull()

    private fun publishSnapshot() {
        val snapshots = currentSessions.mapNotNull { toSnapshot(it) }
        val active = snapshots.getOrNull(selectedIndex) ?: snapshots.firstOrNull()
        eventBus.setMedia(active, snapshots)
    }

    private fun toSnapshot(controller: MediaController): MediaSnapshot? {
        val meta = controller.metadata ?: return null
        val pb = controller.playbackState
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: controller.packageName.substringAfterLast('.')
        val rawArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val art = rawArt?.let { downscaleSquare(it, 128) }
        val accent = art?.let { extractAccentColor(it) } ?: BloopColors.NIGHT_ACCENT_VIOLET
        val playing = pb?.state == PlaybackState.STATE_PLAYING
        val canSeek = ((pb?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO) != 0L
        return MediaSnapshot(
            sessionTag = controller.tag.ifEmpty { controller.packageName },
            packageName = controller.packageName,
            title = title,
            artist = artist,
            isPlaying = playing,
            positionMs = pb?.position ?: 0L,
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L),
            sampledAtMs = System.currentTimeMillis(),
            canSeek = canSeek,
            accentColor = accent,
            albumArt = art,
            controller = controller
        )
    }

    private fun downscaleSquare(src: Bitmap, maxDim: Int): Bitmap = runCatching {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) src
        else {
            val scale = maxDim.toFloat() / maxOf(w, h)
            Bitmap.createScaledBitmap(src, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
        }
    }.getOrDefault(src)

    private fun extractAccentColor(bmp: Bitmap): Int = runCatching {
        val w = bmp.width
        val h = bmp.height
        val hsv = FloatArray(3)
        var bestScore = -1f
        var bestColor = BloopColors.NIGHT_ACCENT_VIOLET
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val step = (minOf(w, h) / 10).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = bmp.getPixel(x, y)
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val lum = r + g + b
                if (lum in 90..690) {
                    rSum += r; gSum += g; bSum += b; count++
                    android.graphics.Color.colorToHSV(p, hsv)
                    val sat = hsv[1]
                    val valB = hsv[2]
                    if (sat >= 0.22f && valB in 0.24f..0.96f) {
                        val valWeight = 1f - kotlin.math.abs(valB - 0.68f)
                        val score = sat * 1.45f + valWeight * 0.55f
                        if (score > bestScore) {
                            bestScore = score
                            bestColor = p
                        }
                    }
                }
                x += step
            }
            y += step
        }
        val picked = when {
            bestScore >= 0f -> bestColor
            count > 0L -> (0xFF shl 24) or
                (((rSum / count).toInt().coerceIn(60, 235)) shl 16) or
                (((gSum / count).toInt().coerceIn(60, 235)) shl 8) or
                ((bSum / count).toInt().coerceIn(60, 235))
            else -> BloopColors.NIGHT_ACCENT_VIOLET
        }
        android.graphics.Color.colorToHSV(picked, hsv)
        hsv[1] = hsv[1].coerceAtLeast(0.42f).coerceAtMost(0.90f)
        hsv[2] = hsv[2].coerceIn(0.62f, 0.94f)
        android.graphics.Color.HSVToColor(hsv)
    }.getOrDefault(BloopColors.NIGHT_ACCENT_VIOLET)
}
