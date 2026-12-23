package com.bloop.overlay

import android.accessibilityservice.AccessibilityService
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.bloop.core.system.BloopSystemRegistry

/**
 * Privacy-first AccessibilityService solely used to mount TYPE_ACCESSIBILITY_OVERLAY above the
 * status bar around the camera cutout. XML sets canRetrieveWindowContent="false": zero scraping!
 */
class BloopAccessibilityService : AccessibilityService() {
    private var controller: OverlayController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        // Stop fallback overlay service if active so only one island renders
        OverlayForegroundService.stop(applicationContext)
        controller = OverlayController(
            context = this,
            hub = hub,
            windowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        ).also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Foreground package is for privacy filtering only. Opening an app does not read every thread.
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            BloopSystemRegistry.eventBus?.updateDevice { it.copy(foregroundPackage = pkg) }
        }
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.onConfigurationChanged()
    }

    override fun onDestroy() {
        controller?.stop()
        controller = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: BloopAccessibilityService? = null
            private set
    }
}
