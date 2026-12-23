package com.bloop.app

import android.app.Application
import android.content.ComponentCallbacks2
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.BloopSystemRegistry

class BloopApplication : Application() {
    lateinit var hub: BloopSystemHub
        private set

    override fun onCreate() {
        super.onCreate()
        hub = BloopSystemRegistry.ensureInitialized(this)
        if (packageName == "com.bloop.app") BannerGuardClient(this, hub).start()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            hub.spriteCache.trimMemory()
        }
    }
}
