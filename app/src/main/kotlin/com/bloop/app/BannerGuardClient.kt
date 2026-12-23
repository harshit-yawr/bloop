package com.bloop.app

import android.content.*
import android.os.*
import com.bloop.core.system.BloopNotificationListener
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.canPreviewNotifications
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class BannerGuardClient(private val app: Context, private val hub: BloopSystemHub) : ServiceConnection {
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { sync() }
    private var bound = false
    private var guard: Messenger? = null

    fun start() {
        hub.scope.launch {
            hub.eventBus.state.map { it.device.canPreviewNotifications to it.device.foregroundPackage }
                .distinctUntilChanged().collect { sync() }
        }
        hub.scope.launch {
            hub.store.settings.map { it.islandEnabled to it.privacyBlocklistPackages }
                .distinctUntilChanged().collect { handler.post(check) }
        }
    }

    private fun sync() {
        handler.removeCallbacks(check)
        val device = hub.eventBus.state.value.device
        val prefs = hub.store.current
        val ready = device.canPreviewNotifications && prefs.islandEnabled &&
            device.foregroundPackage !in prefs.privacyBlocklistPackages &&
            BloopNotificationListener.instance != null && hub.canDisplayNotifications?.invoke() == true
        if (!ready) {
            release()
        } else {
            if (!bound) {
                val intent = Intent().setClassName("com.bloop.guard", "com.bloop.guard.BannerService")
                bound = runCatching { app.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            }
            try { guard?.send(Message.obtain(null, 1)) } catch (_: RemoteException) { release() }
        }
        if (device.isScreenOn) handler.postDelayed(check, if (ready && guard != null) 3000L else 1200L)
    }

    private fun release() {
        if (bound) runCatching { app.unbindService(this) }
        bound = false
        guard = null
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        guard = Messenger(binder)
        sync()
    }
    override fun onServiceDisconnected(name: ComponentName) { guard = null }
    override fun onBindingDied(name: ComponentName) { release(); handler.postDelayed(check, 500L) }
}
