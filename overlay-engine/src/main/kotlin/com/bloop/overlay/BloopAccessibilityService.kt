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
        // Track only foreground package name for the user's privacy blocklist & clearing seen notifications (never window content!)
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            BloopSystemRegistry.eventBus?.updateDevice { it.copy(foregroundPackage = pkg) }
            // When you open WhatsApp / Gmail / Instagram / Discord directly, clear its seen notifications from Bloop!
            if (pkg != packageName && pkg != "android" && pkg != "com.android.systemui" &&
                !pkg.contains("launcher", ignoreCase = true) && !pkg.contains("inputmethod", ignoreCase = true)
            ) {
                com.bloop.core.system.BloopNotificationListener.clearSeenForPackage(pkg)
            }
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
