package com.bloop.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopSystemRegistry

/**
 * Minimal IME-safe translucent Quick Note capture sheet launched from the Dynamic Island Tools/Pulse deck.
 * Saves directly to local SQLite with zero network traffic.
 */
class InlineReplyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.R..34) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        }
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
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

        card.addView(TextView(this).apply {
            text = "Quick Note"
            setTextColor(BloopColors.ISLAND_TEXT)
            textSize = 15.5f
            typeface = BloopTypefaces.fredokaBold(this@InlineReplyActivity)
        })

        val input = EditText(this).apply {
            hint = "Jot a thought, idea, or reminder..."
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

        fun saveNote() {
            val clean = input.text?.toString()?.trim().orEmpty()
            if (clean.isNotEmpty()) {
                hub.repository.addQuickNote(clean)
                hub.soundAndHaptics.playSnap()
            }
            finish()
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * dp).toInt() }
        }
        row.addView(Button(this).apply {
            text = "Cancel"
            setTextColor(BloopColors.ISLAND_TEXT_MUTED)
            background = null
            typeface = BloopTypefaces.montserratSemiBold(this@InlineReplyActivity)
            setOnClickListener { finish() }
        })
        row.addView(Button(this).apply {
            text = "Save"
            setTextColor(Color.WHITE)
            typeface = BloopTypefaces.montserratBold(this@InlineReplyActivity)
            background = GradientDrawable().apply {
                setColor(BloopColors.DAY_ACCENT_VIOLET)
                cornerRadius = 18 * dp
            }
            setPadding((20 * dp).toInt(), (6 * dp).toInt(), (20 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener { saveNote() }
        })
        card.addView(row)

        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                saveNote()
                true
            } else false
        }

        root.addView(card)
        setContentView(root)
        root.requestApplyInsets()
        card.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        input.post {
            input.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    companion object {
        fun launchNote(context: Context) {
            val i = Intent(context, InlineReplyActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
            }
            runCatching { context.startActivity(i) }
        }
    }
}
