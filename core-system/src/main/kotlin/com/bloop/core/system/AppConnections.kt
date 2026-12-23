package com.bloop.core.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import com.bloop.core.data.BloopDashboardSnapshot

enum class AppConnectorGroup(val label: String) {
    MEDIA("Media"),
    NOTES("Notes & Sync"),
    SYSTEM("Tools"),
    SOCIAL("Chat")
}

data class KnownAppConnector(
    val id: String,
    val label: String,
    val packages: List<String>,
    val group: AppConnectorGroup,
    val installedPackage: String? = null
) {
    val isInstalled: Boolean get() = installedPackage != null
}

/**
 * Discovers installed Android apps and exposes safe, zero-OAuth, zero-notification-access
 * deep-action integrations (Mimo, Spotify, YT Music, Clock, Camera, Maps, Keep, Notion, etc.).
 */
object AppConnections {
    private val catalog = listOf(
        KnownAppConnector("mimo", "Mimo", listOf("com.mimo.app", "com.mimo.app.debug"), AppConnectorGroup.NOTES),
        KnownAppConnector("spotify", "Spotify", listOf("com.spotify.music"), AppConnectorGroup.MEDIA),
        KnownAppConnector("ytmusic", "YT Music", listOf("com.google.android.apps.youtube.music"), AppConnectorGroup.MEDIA),
        KnownAppConnector("applemusic", "Apple Music", listOf("com.apple.android.music"), AppConnectorGroup.MEDIA),
        KnownAppConnector("youtube", "YouTube", listOf("com.google.android.youtube"), AppConnectorGroup.MEDIA),
        KnownAppConnector("gcal", "Calendar", listOf("com.google.android.calendar"), AppConnectorGroup.NOTES),
        KnownAppConnector("keep", "Keep Notes", listOf("com.google.android.keep"), AppConnectorGroup.NOTES),
        KnownAppConnector("notion", "Notion", listOf("notion.id"), AppConnectorGroup.NOTES),
        KnownAppConnector("obsidian", "Obsidian", listOf("md.obsidian"), AppConnectorGroup.NOTES),
        KnownAppConnector("maps", "Maps", listOf("com.google.android.apps.maps"), AppConnectorGroup.SYSTEM),
        KnownAppConnector("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b"), AppConnectorGroup.SOCIAL),
        KnownAppConnector("telegram", "Telegram", listOf("org.telegram.messenger"), AppConnectorGroup.SOCIAL),
        KnownAppConnector("discord", "Discord", listOf("com.discord"), AppConnectorGroup.SOCIAL),
        KnownAppConnector("gmail", "Gmail", listOf("com.google.android.gm"), AppConnectorGroup.SOCIAL)
    )

    fun discoverInstalled(context: Context): List<KnownAppConnector> {
        val pm = context.packageManager
        return catalog.map { entry ->
            val pkg = entry.packages.firstOrNull { pm.getLaunchIntentForPackage(it) != null }
            entry.copy(installedPackage = pkg)
        }
    }

    fun launch(context: Context, packageName: String): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun openClockAlarms(context: Context): Boolean = startSafe(
        context, Intent(AlarmClock.ACTION_SHOW_ALARMS)
    )

    fun openClockTimer(context: Context, minutes: Int = 25, label: String = "Bloop Focus"): Boolean = startSafe(
        context,
        Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, (minutes.coerceIn(1, 180)) * 60)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
    )

    fun openCamera(context: Context): Boolean = startSafe(
        context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
    )

    fun openMapsSearch(context: Context, query: String = "coffee"): Boolean = startSafe(
        context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
    )

    fun shareDailySummary(context: Context, snapshot: BloopDashboardSnapshot, targetPackage: String? = null): Boolean {
        val text = buildString {
            append("Bloop Daily Check-in (${snapshot.todayDayKey})\n")
            append("• Focus: ${snapshot.todayFocusMinutes}m (${snapshot.focusStreakDays}d streak)\n")
            append("• Water: ${snapshot.todayWaterGlasses} glasses\n")
            append("• Habits: ${snapshot.todayHabitsDone}/${snapshot.habits.size}\n")
            append("• Garden blooms: ${snapshot.flowers.size}")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Bloop Check-in · ${snapshot.todayDayKey}")
            putExtra(Intent.EXTRA_TEXT, text)
            targetPackage?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchIntent = if (targetPackage != null) send else Intent.createChooser(send, "Share Bloop summary").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launchIntent); true }.getOrDefault(false)
    }

    private fun startSafe(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
