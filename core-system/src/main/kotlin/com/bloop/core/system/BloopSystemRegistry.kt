package com.bloop.core.system

import android.content.Context
import com.bloop.core.data.BloopDatabase
import com.bloop.core.data.BloopRepository
import com.bloop.core.data.BloopStore
import com.bloop.sprites.SpriteAtlasCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Process-safe lazy registry so overlay services, QS Tile, AlarmReceiver, and Compose app
 * share one live event bus, repository, ambient sound engine, media bridge, and sprite cache.
 */
class BloopSystemHub(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val store = BloopStore(appContext)
    val db = BloopDatabase(appContext)
    val repository = BloopRepository(store, db)
    val spriteCache = SpriteAtlasCache(appContext)
    val eventBus = IslandEventBus()
    val soundAndHaptics = BloopSoundAndHaptics(appContext, store)
    val calendarReader = CalendarReader(appContext)
    val weatherClient = WeatherClient()
    val mediaBridge = MediaBridge(appContext, eventBus)
    val ambientEngine = AmbientSoundEngine(store) { mode ->
        eventBus.setAmbientSound(mode)
    }
    val timerEngine = FocusTimerEngine(
        repository = repository,
        eventBus = eventBus,
        soundAndHaptics = soundAndHaptics,
        scope = scope,
        onSleepTimerFinished = {
            mediaBridge.pause()
            ambientEngine.stop()
        }
    )

    @Volatile var onScreenStateChanged: ((Boolean) -> Unit)? = null
    @Volatile var onSummonToggleRequested: (() -> Unit)? = null
    @Volatile var onOverlayRefreshRequested: (() -> Unit)? = null
    @Volatile var onPreviewExpandRequested: (() -> Unit)? = null
    @Volatile var onExpandToPageRequested: ((com.bloop.core.data.DeckPage) -> Unit)? = null
    @Volatile var onMascotResizeRequested: (() -> Unit)? = null
    private val _isBloopSummoned = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isBloopSummoned: kotlinx.coroutines.flow.StateFlow<Boolean> = _isBloopSummoned
    fun setSummonedState(summoned: Boolean) { _isBloopSummoned.value = summoned }
    private val _calibrationGuide = kotlinx.coroutines.flow.MutableStateFlow(false)
    val calibrationGuide: kotlinx.coroutines.flow.StateFlow<Boolean> = _calibrationGuide
    fun setCalibrationGuide(enabled: Boolean) {
        _calibrationGuide.value = enabled
        onOverlayRefreshRequested?.invoke()
    }

    val deviceMonitor = DeviceStatusMonitor(appContext, eventBus) { screenOn ->
        onScreenStateChanged?.invoke(screenOn)
    }

    init {
        deviceMonitor.start()
        refreshContext()
        startMinuteHousekeeper()
        startExactTransitionScheduler()
    }

    private fun startExactTransitionScheduler() {
        var timerJob: kotlinx.coroutines.Job? = null
        scope.launch {
            eventBus.state.collect { st ->
                timerJob?.cancel()
                if (!st.device.isScreenOn) return@collect
                val delayMs = eventBus.nextTransitionDelayMs() ?: return@collect
                timerJob = scope.launch {
                    delay(delayMs)
                    eventBus.pruneExpired()
                }
            }
        }
    }

    fun refreshContext(forceWeather: Boolean = false) {
        scope.launch {
            val s = store.current
            val blocks = calendarReader.readTodayBlocks(s.calendar)
            val (cur, up) = calendarReader.findCurrentAndUpcoming(blocks, s.calendar.meetingLeadMinutes)
            eventBus.setCalendar(blocks, cur, up)
            val sky = weatherClient.fetchSky(s.weather, forceWeather)
            eventBus.setSky(sky)
            timerEngine.evaluateWaterDue()
            eventBus.pruneExpired()
        }
    }

    private fun startMinuteHousekeeper() {
        scope.launch {
            while (isActive) {
                delay(60_000L)
                if (eventBus.state.value.device.isScreenOn) {
                    refreshContext(forceWeather = false)
                }
            }
        }
    }
}

object BloopSystemRegistry {
    @Volatile private var hub: BloopSystemHub? = null

    val current: BloopSystemHub? get() = hub
    val eventBus: IslandEventBus? get() = hub?.eventBus
    val mediaBridge: MediaBridge? get() = hub?.mediaBridge

    fun ensureInitialized(context: Context): BloopSystemHub =
        hub ?: synchronized(this) {
            hub ?: BloopSystemHub(context.applicationContext).also { hub = it }
        }
}
