package com.bloop.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopNotificationListener
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.CallEvent
import com.bloop.core.system.ChatThreadEvent
import com.bloop.core.system.EmailEvent
import com.bloop.core.system.GenericAlertEvent
import com.bloop.core.system.OtpEvent

/**
 * Typed notification payload rendered above the summoned Bloop mascot.
 * Starts as an ultra-compact single-row pill (auto-hides after 6s) and expands on tap
 * to show full content + actions. Locked apps/chats never expose sender or message text.
 */
sealed interface MascotNotifItem {
    val key: String
    val packageName: String
    val appLabel: String
    val kindLabel: String
    val kindColor: Int
    val title: String
    val fullBody: String
    val timestampMs: Long
    val isLockedContent: Boolean

    data class Chat(val event: ChatThreadEvent) : MascotNotifItem {
        override val key = event.key
        override val packageName = event.packageName
        override val appLabel = event.appLabel
        override val isLockedContent = event.isLockedContent
        override val kindLabel = when {
            event.isLockedContent -> "LOCKED"
            event.isGroup -> "GROUP"
            else -> "CHAT"
        }
        override val kindColor = if (event.isLockedContent) BloopColors.GLOW_AMBER else BloopColors.HYDRATE_SKY_NIGHT
        override val title = if (event.isLockedContent) event.appLabel else event.title
        override val fullBody = when {
            event.isLockedContent -> "New notification received"
            event.lines.size > 1 -> event.lines.takeLast(4).joinToString("\n") {
                if (event.isGroup && it.sender.isNotBlank()) "${it.sender}: ${it.text}" else it.text
            }
            else -> event.latestText
        }
        override val timestampMs = event.timestampMs
    }

    data class Email(val event: EmailEvent) : MascotNotifItem {
        override val key = event.key
        override val packageName = event.packageName
        override val appLabel = "Gmail"
        override val isLockedContent = event.isLockedContent
        override val kindLabel = when {
            event.isLockedContent -> "LOCKED"
            event.isVip -> "VIP"
            else -> "MAIL"
        }
        override val kindColor = BloopColors.GLOW_AMBER
        override val title = if (event.isLockedContent) "Gmail" else event.sender
        override val fullBody = if (event.isLockedContent) "New notification received" else "${event.subject}\n${event.snippet}".trim()
        override val timestampMs = event.timestampMs
    }

    data class Otp(val event: OtpEvent) : MascotNotifItem {
        override val key = event.key
        override val packageName = ""
        override val appLabel = event.sourceApp
        override val isLockedContent = false
        override val kindLabel = "OTP"
        override val kindColor = BloopColors.FOCUS_MINT_BRIGHT
        override val title = event.code
        override val fullBody = "One-tap copy verification code ${event.code} from ${event.sourceApp}."
        override val timestampMs = event.detectedAtMs
    }

    data class Call(val event: CallEvent) : MascotNotifItem {
        override val key = event.key
        override val packageName = event.packageName
        override val appLabel = event.caller
        override val isLockedContent = false
        override val kindLabel = if (event.isIncoming) "CALL" else "ACTIVE"
        override val kindColor = BloopColors.FOCUS_MINT_BRIGHT
        override val title = event.caller
        override val fullBody = event.subtitle
        override val timestampMs = event.startedAtMs
    }

    data class Alert(val event: GenericAlertEvent) : MascotNotifItem {
        override val key = event.key
        override val packageName = event.packageName
        override val appLabel = event.appLabel
        override val isLockedContent = event.isLockedContent
        override val kindLabel = if (event.isLockedContent) "LOCKED" else "ALERT"
        override val kindColor = if (event.isLockedContent) BloopColors.GLOW_AMBER else BloopColors.NIGHT_ACCENT_VIOLET
        override val title = if (event.isLockedContent) event.appLabel else event.title
        override val fullBody = if (event.isLockedContent) "New notification received" else event.text
        override val timestampMs = event.timestampMs
    }
}

/**
 * Pure Android View bubble anchored above the summoned Bloop character.
 * Zero Compose dependencies.
 */
class MascotNotifBubbleView(
    context: Context,
    private val hub: BloopSystemHub,
    private val onSizeChanged: () -> Unit,
    private val onExpandStateChanged: (expanded: Boolean) -> Unit,
    private val onCloseBubbleOnly: (key: String) -> Unit,
    private val onDismissBubble: (key: String) -> Unit
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val iconCache = HashMap<String, Drawable?>()

    private var currentItem: MascotNotifItem? = null
    private var expanded = false
    private var dragStartX = 0f
    private var draggingHorizontal = false
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    init {
        orientation = VERTICAL
        elevation = 10 * dp
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                dragStartX = ev.rawX
                draggingHorizontal = false
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(ev.rawX - dragStartX) > touchSlop * 1.4f) {
                    draggingHorizontal = true
                    return true
                }
            }
        }
        return false
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - dragStartX
                translationX = dx
                alpha = (1f - kotlin.math.abs(dx) / (180f * dp)).coerceIn(0.25f, 1f)
                return true
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                val dx = ev.rawX - dragStartX
                val key = currentItem?.key
                if (ev.actionMasked == android.view.MotionEvent.ACTION_UP && draggingHorizontal && kotlin.math.abs(dx) > 68f * dp && key != null) {
                    val exitX = if (dx > 0) 320f * dp else -320f * dp
                    animate().translationX(exitX).alpha(0f).setDuration(160L).withEndAction {
                        expanded = false
                        translationX = 0f
                        alpha = 1f
                        onCloseBubbleOnly(key)
                    }.start()
                } else {
                    animate().translationX(0f).alpha(1f).setDuration(180L).start()
                }
                draggingHorizontal = false
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    fun isExpanded(): Boolean = expanded
    fun currentKey(): String? = currentItem?.key

    fun bind(item: MascotNotifItem, locked: Boolean, animatePop: Boolean) {
        val prevKey = currentItem?.key
        currentItem = item
        if (prevKey != item.key) {
            expanded = false
        }
        rebuildUi(item, locked)
        if (animatePop) {
            scaleX = 0.65f
            scaleY = 0.65f
            alpha = 0f
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(240L)
                .setInterpolator(OvershootInterpolator(1.4f))
                .start()
        }
    }

    private fun toggleExpand() {
        val item = currentItem ?: return
        expanded = !expanded
        val locked = (hub.eventBus.state.value.device.isLocked && hub.repository.store.current.redactSensitiveOnLockScreen) ||
            item.isLockedContent
        rebuildUi(item, locked)
        scaleX = 0.90f
        scaleY = 0.90f
        animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
        onExpandStateChanged(expanded)
        onSizeChanged()
    }

    private fun rebuildUi(item: MascotNotifItem, screenLocked: Boolean) {
        removeAllViews()
        val hideDetails = item.isLockedContent || (screenLocked && item !is MascotNotifItem.Call)

        if (!expanded) {
            // ULTRA-COMPACT SINGLE-ROW PILL: [Icon] [Short label] [KIND]
            val padH = (8 * dp).toInt()
            val padV = (5 * dp).toInt()
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(0xF50B0C11.toInt())
                cornerRadius = 18 * dp
                setStroke((1 * dp).toInt().coerceAtLeast(1), BloopColors.withAlpha(item.kindColor, 0.44f))
            }

            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { toggleExpand() }
            }
            row.addView(makeIcon(item, 17f))

            val shortLabel = TextView(context).apply {
                text = if (hideDetails) item.appLabel else item.title
                setTextColor(Color.WHITE)
                textSize = 10.2f
                typeface = BloopTypefaces.montserratBold(context)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = (104 * dp).toInt()
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (5 * dp).toInt()
                }
            }
            row.addView(shortLabel)
            row.addView(makeKindBadge(item.kindLabel, item.kindColor, 7.6f))
            // Dedicated compact close button (hides bubble immediately, keeps thread in Comms!)
            row.addView(TextView(context).apply {
                text = "×"
                setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding((7 * dp).toInt(), (1 * dp).toInt(), (3 * dp).toInt(), (1 * dp).toInt())
                setOnClickListener {
                    onCloseBubbleOnly(item.key)
                }
            })
            addView(row)
            return
        }

        // EXPANDED FULL CARD
        val padH = (13 * dp).toInt()
        val padV = (11 * dp).toInt()
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            setColor(0xF70B0C11.toInt())
            cornerRadius = 22 * dp
            setStroke((1.1f * dp).toInt().coerceAtLeast(1), BloopColors.withAlpha(item.kindColor, 0.52f))
        }

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { toggleExpand() }
        }
        topRow.addView(makeIcon(item, 22f))

        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (7 * dp).toInt() }
        }
        val titleLine = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLine.addView(TextView(context).apply {
            text = if (hideDetails) item.appLabel else item.title
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = BloopTypefaces.montserratBold(context)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        titleLine.addView(makeKindBadge(item.kindLabel, item.kindColor, 8.2f))
        textCol.addView(titleLine)
        textCol.addView(TextView(context).apply {
            text = "${item.appLabel} · ${formatAge(item.timestampMs)}"
            setTextColor(BloopColors.ISLAND_TEXT_MUTED)
            textSize = 9.5f
            typeface = BloopTypefaces.montserratMedium(context)
        })
        topRow.addView(textCol)
        topRow.addView(TextView(context).apply {
            text = "×"
            setTextColor(BloopColors.ISLAND_TEXT_MUTED)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding((10 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (2 * dp).toInt())
            setOnClickListener {
                expanded = false
                onCloseBubbleOnly(item.key)
            }
        })
        addView(topRow)

        addView(TextView(context).apply {
            text = if (hideDetails) "New notification received" else item.fullBody
            setTextColor(if (hideDetails) BloopColors.ISLAND_TEXT_MUTED else 0xFFE7EAF2.toInt())
            textSize = 11.5f
            maxLines = 6
            ellipsize = TextUtils.TruncateAt.END
            typeface = BloopTypefaces.montserratMedium(context)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (8 * dp).toInt()
            }
            setOnClickListener { toggleExpand() }
        })

        val actionRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * dp).toInt()
            }
        }

        if (hideDetails) {
            actionRow.addView(makeChip("Dismiss", 0x22FFFFFF, BloopColors.ISLAND_TEXT_MUTED) {
                expanded = false
                BloopNotificationListener.dismissNotification(item.key)
                onDismissBubble(item.key)
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
            val pi = when (item) {
                is MascotNotifItem.Chat -> item.event.contentIntent
                is MascotNotifItem.Email -> item.event.contentIntent
                is MascotNotifItem.Alert -> item.event.contentIntent
                else -> null
            }
            actionRow.addView(makeChip("Open", BloopColors.DAY_ACCENT_VIOLET, Color.WHITE) {
                expanded = false
                if (!BloopNotificationListener.sendPendingIntent(context, pi)) {
                    Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                    return@makeChip
                }
                BloopNotificationListener.clearAfterAction(item.key)
                onDismissBubble(item.key)
            })
            addView(actionRow)
            return
        }

        when (item) {
            is MascotNotifItem.Chat -> {
                val c = item.event
                if (c.replyAction != null) {
                    hub.repository.store.current.quickReplies.firstOrNull()?.takeIf { it.isNotBlank() }?.let { chip ->
                        actionRow.addView(makeChip(chip, 0x22FFFFFF, Color.WHITE) {
                            if (!BloopNotificationListener.sendInlineReply(context, c.replyAction, chip)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@makeChip
                            }
                            BloopNotificationListener.clearAfterAction(c.key)
                            Toast.makeText(context, "Sent: $chip", Toast.LENGTH_SHORT).show()
                            onDismissBubble(c.key)
                        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
                    }
                }
                actionRow.addView(View(context).apply { layoutParams = LayoutParams(0, 1, 1f) })
                if (c.replyAction != null) {
                    actionRow.addView(makeChip("Reply", BloopColors.DAY_ACCENT_VIOLET, Color.WHITE) {
                        InlineReplyActivity.launchReply(context, c.key, c.title)
                        onDismissBubble(c.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
                }
                c.markReadAction?.let { mr ->
                    actionRow.addView(makeChip("Read", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.28f), BloopColors.FOCUS_MINT_BRIGHT) {
                        if (!BloopNotificationListener.sendAction(context, mr)) {
                            Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                            return@makeChip
                        }
                        BloopNotificationListener.clearAfterAction(c.key)
                        onDismissBubble(c.key)
                    })
                } ?: actionRow.addView(makeChip("Open", 0x26FFFFFF, Color.WHITE) {
                    if (!BloopNotificationListener.sendPendingIntent(context, c.contentIntent)) {
                        Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                        return@makeChip
                    }
                    BloopNotificationListener.clearAfterAction(c.key)
                    onDismissBubble(c.key)
                })
            }
            is MascotNotifItem.Email -> {
                val m = item.event
                m.archiveAction?.let { ar ->
                    actionRow.addView(makeChip("Archive", 0x24FFFFFF, Color.WHITE) {
                        if (!BloopNotificationListener.sendAction(context, ar)) {
                            Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                            return@makeChip
                        }
                        BloopNotificationListener.clearAfterAction(m.key)
                        onDismissBubble(m.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (5 * dp).toInt() })
                }
                m.markReadAction?.let { mr ->
                    actionRow.addView(makeChip("Read", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.28f), BloopColors.FOCUS_MINT_BRIGHT) {
                        if (!BloopNotificationListener.sendAction(context, mr)) {
                            Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                            return@makeChip
                        }
                        BloopNotificationListener.clearAfterAction(m.key)
                        onDismissBubble(m.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (5 * dp).toInt() })
                }
                m.deleteAction?.let { del ->
                    actionRow.addView(makeChip("Delete", BloopColors.withAlpha(BloopColors.ALERT_CORAL, 0.34f), Color.WHITE) {
                        if (!BloopNotificationListener.sendAction(context, del)) {
                            Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                            return@makeChip
                        }
                        BloopNotificationListener.clearAfterAction(m.key)
                        onDismissBubble(m.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (5 * dp).toInt() })
                }
                actionRow.addView(makeChip("Open", BloopColors.DAY_ACCENT_VIOLET, Color.WHITE) {
                    if (!BloopNotificationListener.sendPendingIntent(context, m.contentIntent)) {
                        Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                        return@makeChip
                    }
                    BloopNotificationListener.clearAfterAction(m.key)
                    onDismissBubble(m.key)
                })
            }
            is MascotNotifItem.Otp -> {
                actionRow.addView(makeChip("Copy ${item.event.code}", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OTP", item.event.code))
                    hub.eventBus.clearOtp()
                    Toast.makeText(context, "Copied ${item.event.code}", Toast.LENGTH_SHORT).show()
                    onDismissBubble(item.key)
                })
            }
            is MascotNotifItem.Call -> {
                item.event.answerAction?.let { ans ->
                    actionRow.addView(makeChip("Answer", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE) {
                        BloopNotificationListener.sendAction(context, ans)
                        onDismissBubble(item.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
                }
                item.event.declineAction?.let { dec ->
                    actionRow.addView(makeChip("End", BloopColors.ALERT_CORAL, Color.WHITE) {
                        BloopNotificationListener.sendAction(context, dec)
                        onDismissBubble(item.key)
                    })
                }
            }
            is MascotNotifItem.Alert -> {
                if (item.packageName.isNotEmpty()) {
                    actionRow.addView(makeChip("Block", BloopColors.withAlpha(BloopColors.ALERT_CORAL, 0.28f), BloopColors.ALERT_CORAL) {
                        expanded = false
                        hub.repository.store.update { s -> s.copy(mutedPackages = s.mutedPackages + item.packageName) }
                        BloopNotificationListener.dismissNotification(item.key)
                        Toast.makeText(context, "Blocked ${item.appLabel}", Toast.LENGTH_SHORT).show()
                        onDismissBubble(item.key)
                    }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
                }
                actionRow.addView(makeChip("Dismiss", 0x22FFFFFF, BloopColors.ISLAND_TEXT_MUTED) {
                    expanded = false
                    BloopNotificationListener.dismissNotification(item.key)
                    onDismissBubble(item.key)
                }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
                actionRow.addView(makeChip("Open", BloopColors.DAY_ACCENT_VIOLET, Color.WHITE) {
                    expanded = false
                    if (!BloopNotificationListener.sendPendingIntent(context, item.event.contentIntent)) {
                        Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                        return@makeChip
                    }
                    BloopNotificationListener.clearAfterAction(item.key)
                    onDismissBubble(item.key)
                })
            }
        }
        addView(actionRow)
    }

    private fun makeIcon(item: MascotNotifItem, sizeDp: Float): ImageView = ImageView(context).apply {
        val sz = (sizeDp * dp).toInt()
        layoutParams = LayoutParams(sz, sz)
        val appDrawable = if (item.packageName.isNotEmpty()) loadAppIcon(item.packageName) else null
        if (appDrawable != null) {
            setImageDrawable(appDrawable)
        } else {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(item.kindColor)
            }
        }
    }

    private fun makeKindBadge(label: String, color: Int, textSizeSp: Float): TextView = TextView(context).apply {
        text = label
        setTextColor(color)
        textSize = textSizeSp
        typeface = BloopTypefaces.montserratBold(context)
        background = GradientDrawable().apply {
            setColor(BloopColors.withAlpha(color, 0.22f))
            cornerRadius = 8 * dp
        }
        setPadding((5 * dp).toInt(), (1.5f * dp).toInt(), (5 * dp).toInt(), (1.5f * dp).toInt())
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = (5 * dp).toInt()
        }
    }

    private fun makeChip(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextColor(fg)
        textSize = 10.5f
        typeface = BloopTypefaces.montserratBold(context)
        background = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = 14 * dp
        }
        setPadding((11 * dp).toInt(), (5 * dp).toInt(), (11 * dp).toInt(), (5 * dp).toInt())
        setOnClickListener { onClick() }
    }

    private fun formatAge(tsMs: Long): String {
        val diff = ((System.currentTimeMillis() - tsMs) / 1000L).coerceAtLeast(0L)
        return when {
            diff < 60L -> "now"
            diff < 3600L -> "${diff / 60}m"
            else -> "${diff / 3600}h"
        }
    }

    private fun loadAppIcon(pkg: String): Drawable? {
        if (iconCache.containsKey(pkg)) return iconCache[pkg]
        val d = runCatching {
            context.packageManager.getApplicationIcon(
                context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            )
        }.getOrElse {
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationIcon(pkg)
            }.getOrNull()
        }
        iconCache[pkg] = d
        return d
    }
}
