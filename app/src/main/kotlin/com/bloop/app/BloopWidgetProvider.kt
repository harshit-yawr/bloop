package com.bloop.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.system.BloopSystemRegistry

/**
 * Pure-black OLED Android home-screen widget showing Bloop's daily rhythm
 * (Focus, Water, Habits, Streak) with 1-tap actions: +Water, 25m Focus, Rain, Summon.
 */
class BloopWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val hub = BloopSystemRegistry.ensureInitialized(context.applicationContext)
        appWidgetIds.forEach { id ->
            manager.updateAppWidget(id, buildViews(context, hub))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (!action.startsWith("com.bloop.widget.")) return
        val hub = BloopSystemRegistry.ensureInitialized(context.applicationContext)
        when (action) {
            ACTION_WATER -> hub.timerEngine.confirmWater()
            ACTION_FOCUS -> hub.timerEngine.start(hub.repository.store.current.focus.defaultMinutes.coerceIn(5, 120), "Focus")
            ACTION_RAIN -> hub.ambientEngine.toggle(AmbientSoundMode.RAIN)
            ACTION_SUMMON -> {
                if (!hub.repository.store.current.islandEnabled) {
                    hub.repository.store.update { it.copy(islandEnabled = true) }
                }
                hub.onSummonToggleRequested?.invoke()
            }
        }
        refreshAll(context)
    }

    companion object {
        const val ACTION_WATER = "com.bloop.widget.WATER"
        const val ACTION_FOCUS = "com.bloop.widget.FOCUS"
        const val ACTION_RAIN = "com.bloop.widget.RAIN"
        const val ACTION_SUMMON = "com.bloop.widget.SUMMON"

        fun refreshAll(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val cn = ComponentName(context, BloopWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(cn)
                if (ids.isEmpty()) return
                val hub = BloopSystemRegistry.ensureInitialized(context.applicationContext)
                val views = buildViews(context, hub)
                ids.forEach { manager.updateAppWidget(it, views) }
            }
        }

        private fun buildViews(context: Context, hub: com.bloop.core.system.BloopSystemHub): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_bloop)
            val snap = hub.repository.snapshot.value
            val goal = hub.repository.store.current.water.dailyGoalGlasses
            val state = hub.eventBus.state.value
            val status = when {
                state.timer.isRunning -> "Focus ${state.timer.compactFormatted()}"
                state.ambientSound != AmbientSoundMode.OFF -> "${state.ambientSound.label} on"
                state.media?.isPlaying == true -> "♪ ${state.media?.title?.take(18).orEmpty()}"
                else -> "${snap.focusStreakDays}d streak"
            }
            rv.setTextViewText(R.id.widget_status, status)
            rv.setTextViewText(R.id.widget_stats, "${snap.todayFocusMinutes}m focus  ·  ${snap.todayWaterGlasses}/$goal water  ·  ${snap.todayHabitsDone}/${snap.habits.size} habits")
            rv.setTextViewText(R.id.widget_btn_rain, if (state.ambientSound == AmbientSoundMode.RAIN) "Mute" else "Rain")

            val openApp = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.widget_header, openApp)
            rv.setOnClickPendingIntent(R.id.widget_btn_water, actionPi(context, 11, ACTION_WATER))
            rv.setOnClickPendingIntent(R.id.widget_btn_focus, actionPi(context, 12, ACTION_FOCUS))
            rv.setOnClickPendingIntent(R.id.widget_btn_rain, actionPi(context, 13, ACTION_RAIN))
            rv.setOnClickPendingIntent(R.id.widget_btn_summon, actionPi(context, 14, ACTION_SUMMON))
            return rv
        }

        private fun actionPi(context: Context, req: Int, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context, req,
                Intent(context, BloopWidgetProvider::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
