package com.bloop.overlay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopNotificationListener
import com.bloop.core.system.BloopSystemRegistry

/**
 * Minimal transparent IME-safe overlay Activity for:
 *  1. Direct RemoteInput reply to any chat/email notification from the Super-Deck or mascot bubble
 *  2. Fast 1-line Quick Note capture saved straight into local SQLite
 *
 * Explicitly applies WindowInsets.Type.ime() + navigationBars() padding so the dialog ALWAYS
 * sits cleanly above the soft keyboard on Android 15+ mandatory edge-to-edge displays.
 */
class InlineReplyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.R..34) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        }
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_REPLY
        val threadKey = intent.getStringExtra(EXTRA_THREAD_KEY).orEmpty()
        val targetTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val dp = resources.displayMetrics.density
        val padH = (16 * dp).toInt()
        val baseTop = (16 * dp).toInt()
        val baseBottom = (18 * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setBackgroundColor(0x66000000)
            setPadding(padH, baseTop, padH, baseBottom)
            setOnClickListener { finish() }
        }

        // CRITICAL ANDROID 15+ FIX: Keep card permanently above the soft keyboard!
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.ime() or WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            val topInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.statusBars()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            v.setPadding(padH, baseTop + topInset, padH, bottomInset + baseBottom)
            insets
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(BloopColors.ISLAND_SURFACE)
                cornerRadius = 24 * dp
                setStroke((1 * dp).toInt().coerceAtLeast(1), BloopColors.ISLAND_BORDER_STRONG)
            }
            setPadding((18 * dp).toInt(), (16 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
            isClickable = true
            isFocusable = true
            alpha = 0f
            translationY = 28 * dp
        }

        val chat = if (mode == MODE_REPLY) hub.eventBus.state.value.chats.firstOrNull { it.key == threadKey } else null
        val mail = if (mode == MODE_REPLY) hub.eventBus.state.value.emails.firstOrNull { it.key == threadKey } else null

        val header = TextView(this).apply {
            text = when {
                mode == MODE_NOTE -> "Quick Note"
                chat != null -> "Reply · ${chat.appLabel} · ${chat.title}"
                mail != null -> "Reply · Gmail · ${mail.sender}"
                else -> "Reply to ${targetTitle.ifEmpty { "message" }}"
            }
            setTextColor(BloopColors.ISLAND_TEXT)
            textSize = 15f
            typeface = BloopTypefaces.fredokaBold(this@InlineReplyActivity)
        }
        card.addView(header)

        // Show message preview right inside reply sheet so you have context while typing
        val previewMsg = when {
            chat != null -> chat.latestText
            mail != null -> mail.subject
            else -> null
        }
        if (!previewMsg.isNullOrBlank()) {
            val preview = TextView(this).apply {
                text = previewMsg
                setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                textSize = 12f
                maxLines = 2
                typeface = BloopTypefaces.montserratMedium(this@InlineReplyActivity)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4 * dp).toInt() }
            }
            card.addView(preview)
        }

        val input = EditText(this).apply {
            hint = if (mode == MODE_NOTE) "Jot a thought..." else "Type a reply..."
            setHintTextColor(BloopColors.ISLAND_TEXT_MUTED)
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = BloopTypefaces.montserratMedium(this@InlineReplyActivity)
            background = GradientDrawable().apply {
                setColor(BloopColors.ISLAND_TILE)
                cornerRadius = 16 * dp
            }
            setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 3
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * dp).toInt() }
        }
        card.addView(input)

        fun sendText(txt: String) {
            val clean = txt.trim()
            if (clean.isEmpty()) {
                finish()
                return
            }
            if (mode == MODE_NOTE) {
                hub.repository.addQuickNote(clean)
                hub.soundAndHaptics.playSnap()
                Toast.makeText(this, "Saved note", Toast.LENGTH_SHORT).show()
            } else {
                val action = chat?.replyAction ?: mail?.replyAction
                val ok = BloopNotificationListener.sendInlineReply(this, action, clean)
                if (ok) {
                    BloopNotificationListener.clearAfterAction(threadKey)
                    hub.soundAndHaptics.playSnap()
                    Toast.makeText(this, "Reply sent", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Couldn't send inline reply", Toast.LENGTH_SHORT).show()
                }
            }
            finish()
        }

        // Quick-reply chips strip inside reply dialog too!
        if (mode == MODE_REPLY && (chat?.replyAction != null || mail?.replyAction != null)) {
            val chips = hub.repository.store.current.quickReplies
            if (chips.isNotEmpty()) {
                val scroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (10 * dp).toInt() }
                }
                val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (chip in chips) {
                    val tv = TextView(this).apply {
                        text = chip
                        setTextColor(Color.WHITE)
                        textSize = 11.5f
                        typeface = BloopTypefaces.montserratSemiBold(this@InlineReplyActivity)
                        background = GradientDrawable().apply {
                            setColor(0x28FFFFFF)
                            cornerRadius = 14 * dp
                        }
                        setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginEnd = (6 * dp).toInt() }
                        setOnClickListener { sendText(chip) }
                    }
                    chipRow.addView(tv)
                }
                scroll.addView(chipRow)
                card.addView(scroll)
            }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * dp).toInt() }
        }

        val cancelBtn = Button(this).apply {
            text = "Cancel"
            setTextColor(BloopColors.ISLAND_TEXT_MUTED)
            background = null
            typeface = BloopTypefaces.montserratSemiBold(this@InlineReplyActivity)
            setOnClickListener { finish() }
        }
        val sendBtn = Button(this).apply {
            text = if (mode == MODE_NOTE) "Save" else "Send"
            setTextColor(Color.WHITE)
            typeface = BloopTypefaces.montserratBold(this@InlineReplyActivity)
            background = GradientDrawable().apply {
                setColor(BloopColors.DAY_ACCENT_VIOLET)
                cornerRadius = 18 * dp
            }
            setPadding((20 * dp).toInt(), (6 * dp).toInt(), (20 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener { sendText(input.text?.toString().orEmpty()) }
        }
        row.addView(cancelBtn)
        row.addView(sendBtn)
        card.addView(row)

        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendText(input.text?.toString().orEmpty())
                true
            } else false
        }

        root.addView(card)
        setContentView(root)
        root.requestApplyInsets()

        card.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .start()

        input.post {
            input.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_THREAD_KEY = "thread_key"
        const val EXTRA_TITLE = "title"
        const val MODE_REPLY = "reply"
        const val MODE_NOTE = "note"

        fun launchReply(context: android.content.Context, threadKey: String, title: String) {
            val i = Intent(context, InlineReplyActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_REPLY)
                putExtra(EXTRA_THREAD_KEY, threadKey)
                putExtra(EXTRA_TITLE, title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
            }
            runCatching { context.startActivity(i) }
        }

        fun launchNote(context: android.content.Context) {
            val i = Intent(context, InlineReplyActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_NOTE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
            }
            runCatching { context.startActivity(i) }
        }
    }
}
