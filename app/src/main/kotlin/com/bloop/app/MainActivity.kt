package com.bloop.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bloop.app.ui.components.AppTab
import com.bloop.app.ui.components.HoldableLiquidCapsuleNav
import com.bloop.app.ui.day.DayScreen
import com.bloop.app.ui.deck.DeckScreen
import com.bloop.app.ui.garden.GardenScreen
import com.bloop.app.ui.home.HomeScreen
import com.bloop.app.ui.onboarding.OnboardingScreen
import com.bloop.app.ui.studio.StudioScreen
import com.bloop.app.ui.theme.BloopAppTheme
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.core.system.BloopSystemRegistry
import com.bloop.core.system.PermissionHelper
import com.bloop.overlay.BloopAccessibilityService
import com.bloop.overlay.OverlayForegroundService

class MainActivity : ComponentActivity() {
    private val permissionsTrigger = mutableIntStateOf(0)

    private val calendarLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionsTrigger.intValue++
        BloopSystemRegistry.ensureInitialized(applicationContext).refreshContext()
    }

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionsTrigger.intValue++
    }

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(hub.repository.exportBackupJson().toByteArray(Charsets.UTF_8))
            }
        }.onSuccess {
            Toast.makeText(this, "Backup exported", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        runCatching {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            hub.repository.importBackupJson(raw).getOrThrow()
        }.onSuccess { count ->
            Toast.makeText(this, "Restored $count records", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Restore failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun autoDetectAndApplyCutout() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val rect = window.decorView.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull()
        val dp = resources.displayMetrics.density
        if (rect != null) {
            val screenCenterX = resources.displayMetrics.widthPixels * 0.5f
            val cutoutGap = ((rect.width() / dp) + 12f).coerceIn(32f, 84f)
            val totalW = (cutoutGap + 112f).coerceIn(144f, 220f)
            val offsetY = ((rect.top / dp) + 5f).coerceIn(4f, 14f)
            val offsetX = ((rect.centerX() - screenCenterX) / dp).coerceIn(-120f, 120f)
            val pillH = ((rect.height() / dp) - 6f).coerceIn(30f, 40f)
            hub.repository.store.update { s ->
                s.copy(
                    cutout = s.cutout.copy(
                        placementMode = com.bloop.core.data.IslandPlacementMode.WRAP_CUTOUT,
                        offsetXdp = offsetX,
                        offsetYdp = offsetY,
                        collapsedWidthDp = totalW,
                        collapsedHeightDp = pillH,
                        cameraGapDp = cutoutGap,
                        cornerRadiusDp = pillH * 0.52f,
                        autoSeededFromInsets = true
                    )
                )
            }
            Toast.makeText(this, "Matched display cutout (${rect.width()}×${rect.height()}px)", Toast.LENGTH_SHORT).show()
        } else {
            hub.repository.store.update { s ->
                s.copy(
                    cutout = s.cutout.copy(
                        placementMode = com.bloop.core.data.IslandPlacementMode.BELOW_CUTOUT,
                        offsetXdp = 0f,
                        offsetYdp = 8f,
                        collapsedWidthDp = 148f,
                        collapsedHeightDp = 32f,
                        cameraGapDp = 0f,
                        autoSeededFromInsets = true
                    )
                )
            }
            Toast.makeText(this, "No camera cutout reported · centered cleanly", Toast.LENGTH_SHORT).show()
        }
        hub.onOverlayRefreshRequested?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)

        // Auto-seed exact physical DisplayCutout geometry ONCE so the compact pill hugs the lens cleanly!
        if (!hub.repository.store.current.cutout.autoSeededFromInsets && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.decorView.post { autoDetectAndApplyCutout() }
        }

        setContent {
            val settings by hub.repository.settings.collectAsStateWithLifecycle()
            val state by hub.eventBus.state.collectAsStateWithLifecycle()
            val snapshot by hub.repository.snapshot.collectAsStateWithLifecycle()
            val ctx = LocalContext.current
            val permTick = permissionsTrigger.intValue
            val permissions = remember(permTick) { PermissionHelper.snapshot(ctx) }
            var showPermissions by remember { mutableStateOf(!settings.onboardingComplete) }
            var activeTab by remember { mutableStateOf(AppTab.HOME) }
            var gardenInitialCat by remember { mutableIntStateOf(0) }

            BloopAppTheme(themeMode = settings.themeMode) {
                val pal = BloopTheme.palette
                if (showPermissions) {
                    OnboardingScreen(
                        cache = hub.spriteCache,
                        permissions = permissions,
                        onRequestCalendar = { calendarLauncher.launch(Manifest.permission.READ_CALENDAR) },
                        onRequestPostNotif = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onFinish = {
                            hub.repository.store.update { it.copy(onboardingComplete = true) }
                            showPermissions = false
                            ensureOverlayBackendRunning()
                        }
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(pal.canvas)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                (fadeIn(spring(stiffness = 380f)) +
                                    scaleIn(initialScale = 0.96f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 340f)) +
                                    slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 340f)) { it / 14 * dir }) togetherWith
                                    (fadeOut(spring(stiffness = 460f)) +
                                        scaleOut(targetScale = 0.97f) +
                                        slideOutHorizontally(spring(stiffness = 420f)) { -it / 16 * dir })
                            },
                            label = "tabTransition"
                        ) { tab ->
                            when (tab) {
                                AppTab.HOME -> HomeScreen(
                                    hub = hub,
                                    settings = settings,
                                    state = state,
                                    snapshot = snapshot,
                                    permissions = permissions,
                                    onOpenPermissions = { showPermissions = true },
                                    onNavigateToDay = { activeTab = AppTab.DAY },
                                    onNavigateToAnalytics = {
                                        gardenInitialCat = 0
                                        activeTab = AppTab.GARDEN
                                    }
                                )
                                AppTab.DAY -> DayScreen(
                                    hub = hub,
                                    settings = settings,
                                    state = state,
                                    hasCalendarPerm = permissions.calendarRead,
                                    onRequestCalendar = { calendarLauncher.launch(Manifest.permission.READ_CALENDAR) }
                                )
                                AppTab.ISLAND -> DeckScreen(
                                    hub = hub,
                                    settings = settings,
                                    focusTimer = state.timer,
                                    onAutoDetectCutout = { autoDetectAndApplyCutout() }
                                )
                                AppTab.GARDEN -> GardenScreen(
                                    hub = hub,
                                    settings = settings,
                                    snapshot = snapshot,
                                    initialCategory = gardenInitialCat
                                )
                                AppTab.STUDIO -> StudioScreen(
                                    hub = hub,
                                    settings = settings,
                                    state = state,
                                    onExportBackup = { exportLauncher.launch("bloop_backup.json") },
                                    onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                                )
                            }
                        }

                        HoldableLiquidCapsuleNav(
                            activeTab = activeTab,
                            onSelect = { activeTab = it },
                            cache = hub.spriteCache,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        permissionsTrigger.intValue++
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        hub.refreshContext()
        BloopWidgetProvider.refreshAll(applicationContext)
        ensureOverlayBackendRunning()
    }

    private fun ensureOverlayBackendRunning() {
        val perms = PermissionHelper.snapshot(this)
        // If Accessibility overlay is enabled in system settings, wait for Android to bind it —
        // never race-start the fallback foreground service!
        if (!perms.accessibilityOverlay && BloopAccessibilityService.instance == null && perms.drawOverApps &&
            BloopSystemRegistry.ensureInitialized(applicationContext).repository.store.current.islandEnabled
        ) {
            OverlayForegroundService.start(applicationContext)
        }
    }
}
