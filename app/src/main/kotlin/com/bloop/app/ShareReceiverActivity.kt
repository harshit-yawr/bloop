package com.bloop.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.bloop.core.system.BloopSystemRegistry
import com.bloop.core.system.DeepLinkRouter

/**
 * Headless router for:
 *  1. Android Share Sheet (`ACTION_SEND` text/plain) from ANY app → saves straight to Bloop Quick Notes.
 *  2. `bloop://` automation deep links (Tasker, MacroDroid, NFC tags, Samsung Routines, Shortcuts).
 */
class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                val text = listOf(subject, shared).filter { it.isNotEmpty() }.joinToString(" · ")
                if (text.isNotEmpty()) {
                    hub.repository.addQuickNote(text.take(280))
                    hub.soundAndHaptics.playSnap()
                    BloopWidgetProvider.refreshAll(applicationContext)
                    Toast.makeText(this, "Saved to Bloop Notes", Toast.LENGTH_SHORT).show()
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.dataString.orEmpty()
                val cmd = DeepLinkRouter.parse(uri)
                if (cmd != null) {
                    val msg = DeepLinkRouter.execute(hub, cmd)
                    BloopWidgetProvider.refreshAll(applicationContext)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        finish()
    }
}
