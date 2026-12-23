package com.bloop.app.ui.deck

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.keepsAndroidCopy
import com.bloop.core.data.IslandActivity
import com.bloop.app.ui.components.PixelIconCompose
import com.bloop.sprites.BloopPixelIcon
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.bloop.core.data.DeckPage
import com.bloop.core.data.TapGestureAction
import com.bloop.core.system.BloopSystemHub

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    var category by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) } // 0=Layout, 1=Comms, 2=Alerts, 3=Apps
    var newReply by remember { mutableStateOf("") }
    var newVip by remember { mutableStateOf("") }
    var newBlockedKw by remember { mutableStateOf("") }
    var appQuery by remember { mutableStateOf("") }

    val installedApps = remember(category) {
        if (category != 3) emptyList()
        else runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            ctx.packageManager.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName to it.loadLabel(ctx.packageManager).toString() }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp)
    ) {
        Text("Deck", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text(listOf("Page layout, activity priority and gestures", "Quick replies and mail actions", "Codes, filters and lock screen privacy", "App priority, pinned apps and previews")[category], fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Layout", "Replies", "Alerts", "Apps"),
            selectedIndex = category,
            onSelect = { category = it }
        )
        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            modifier = Modifier.weight(1f),
            targetState = category,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn() + slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 340f)) { it / 12 * dir }) togetherWith
                    (fadeOut() + slideOutHorizontally { -it / 14 * dir })
            },
            label = "deckCategory"
        ) { cat ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 116.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (cat) {
                    0 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Deck Pages · Now opens first", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DeckPage.entries.forEach { page ->
                                    val enabled = page in settings.enabledPages
                                    BloopPillChip(
                                        label = page.label,
                                        selected = enabled,
                                        onClick = {
                                            hub.repository.store.update { s ->
                                                val next = if (enabled && page != DeckPage.NOW) s.enabledPages - page else s.enabledPages + page
                                                s.copy(enabledPages = next.ifEmpty { listOf(DeckPage.NOW) }.sortedBy { it.ordinal })
                                            }
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Show inbox badge on island and Deck", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.showDeckBadge,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(showDeckBadge = v) } }
                                )
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Island priority", Modifier.weight(1f), fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                                BloopPillChip("Reset", false) {
                                    hub.repository.store.update { it.copy(priority = it.priority.copy(activities = IslandActivity.entries)) }
                                }
                            }
                            Text("Drag the handles to rank activities. Calls, alarms and codes always come first.",
                                fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            PriorityRows(settings.priority.activities, settings.reducedMotion,
                                label = { it.label },
                                icon = { activity ->
                                    PixelIconCompose(hub.spriteCache, when (activity) {
                                        IslandActivity.CHAT -> BloopPixelIcon.CHAT
                                        IslandActivity.NAVIGATION -> BloopPixelIcon.HOME
                                        IslandActivity.EMAIL -> BloopPixelIcon.MAIL
                                        IslandActivity.GENERAL -> BloopPixelIcon.DECK
                                        IslandActivity.FOCUS_TIMER -> BloopPixelIcon.FOCUS
                                        IslandActivity.MEDIA -> BloopPixelIcon.MUSIC
                                        IslandActivity.PROGRESS -> BloopPixelIcon.PALETTE
                                        IslandActivity.CALENDAR_UPCOMING -> BloopPixelIcon.CLOCK
                                        IslandActivity.DEVICE_ALERT -> BloopPixelIcon.TORCH
                                        IslandActivity.WATER -> BloopPixelIcon.WATER
                                    }, size = 21.dp)
                                },
                                onStep = { hub.soundAndHaptics.playTick() }
                            ) { order -> hub.repository.store.update { it.copy(priority = it.priority.copy(activities = order)) } }
                        }
                        CozyCard(Modifier.staggeredReveal(2, cat)) {
                            Text("Single Tap", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TapGestureAction.entries.forEach { act ->
                                    BloopPillChip(
                                        label = act.label,
                                        selected = settings.singleTapAction == act,
                                        onClick = { hub.repository.store.update { it.copy(singleTapAction = act) } }
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Double Tap", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TapGestureAction.entries.forEach { act ->
                                    BloopPillChip(
                                        label = act.label,
                                        selected = settings.doubleTapAction == act,
                                        onClick = { hub.repository.store.update { it.copy(doubleTapAction = act) } }
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Quick replies", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                settings.quickReplies.forEach { chip ->
                                    BloopPillChip(
                                        label = "$chip ×",
                                        selected = false,
                                        onClick = { hub.repository.store.update { s -> s.copy(quickReplies = s.quickReplies - chip) } }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newReply, onValueChange = { newReply = it },
                                    placeholder = { Text("Add quick reply", fontSize = 12.sp) },
                                    singleLine = true, shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    val t = newReply.trim()
                                    if (t.isNotEmpty()) {
                                        hub.repository.store.update { s -> s.copy(quickReplies = (s.quickReplies + t).take(8)) }
                                        newReply = ""
                                    }
                                }, shape = RoundedCornerShape(16.dp)) { Text("Add") }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Gmail actions", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                                    Text("Zero-OAuth cards: Read, Archive, Delete, Open.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                }
                                Switch(
                                    checked = settings.gmail.tier1Enabled,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(gmail = it.gmail.copy(tier1Enabled = v)) } }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Mute newsletters & promos", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.gmail.muteNewsletters,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(gmail = it.gmail.copy(muteNewsletters = v)) } }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newVip, onValueChange = { newVip = it },
                                    placeholder = { Text("VIP sender email/name", fontSize = 12.sp) },
                                    singleLine = true, shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    val v = newVip.trim()
                                    if (v.isNotEmpty()) {
                                        hub.repository.store.update { s -> s.copy(gmail = s.gmail.copy(vipSenders = (s.gmail.vipSenders + v).distinct())) }
                                        newVip = ""
                                    }
                                }, shape = RoundedCornerShape(16.dp)) { Text("Add") }
                            }
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                settings.gmail.vipSenders.forEach { vip ->
                                    BloopPillChip(
                                        label = "★ $vip ×", selected = true, accentColor = pal.amber,
                                        onClick = { hub.repository.store.update { s -> s.copy(gmail = s.gmail.copy(vipSenders = s.gmail.vipSenders - vip)) } }
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Verification codes", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                                    Text("Clears automatically from memory after ${settings.otpAutoClearSeconds}s.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                }
                                Switch(
                                    checked = settings.otpCatcherEnabled,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(otpCatcherEnabled = v) } }
                                )
                            }
                            Slider(
                                value = settings.otpAutoClearSeconds.toFloat(),
                                onValueChange = { sec -> hub.repository.store.update { it.copy(otpAutoClearSeconds = sec.toInt()) } },
                                valueRange = 15f..180f
                            )
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Blocked Notifications", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Skip alerts containing these words or from apps marked Block in Apps tab. Calls & alarms are never blocked.", fontFamily = MontserratFontFamily, fontSize = 11.sp, color = pal.inkMuted, lineHeight = 14.sp)
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Also clear blocked from phone shade", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.cancelBlockedSystemNotifications,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(cancelBlockedSystemNotifications = v) } }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newBlockedKw,
                                    onValueChange = { newBlockedKw = it },
                                    placeholder = { Text("Block word (e.g. offer, promo)", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    val kw = newBlockedKw.trim()
                                    if (kw.isNotEmpty()) {
                                        hub.repository.store.update { s ->
                                            s.copy(blockedKeywords = (s.blockedKeywords + kw).distinctBy { it.lowercase() }.take(30))
                                        }
                                        newBlockedKw = ""
                                    }
                                }, shape = RoundedCornerShape(16.dp)) { Text("Block") }
                            }
                            if (settings.blockedKeywords.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    settings.blockedKeywords.forEach { kw ->
                                        BloopPillChip(
                                            label = "$kw ×",
                                            selected = true,
                                            accentColor = pal.coral,
                                            onClick = { hub.repository.store.update { s -> s.copy(blockedKeywords = s.blockedKeywords - kw) } }
                                        )
                                    }
                                }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(2, cat)) {
                            Text("Lock-Screen Privacy", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Redact OTP, chats & mail while locked", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.redactSensitiveOnLockScreen,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(redactSensitiveOnLockScreen = v) } }
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Hide entire island on lock screen", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.hideOnLockScreen,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(hideOnLockScreen = v) } }
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Keep in Android by default", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                                    Text("Keep alerts in the swipe-down list. Choose exceptions in Deck → Apps.",
                                        fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted, lineHeight = 13.sp)
                                }
                                Switch(checked = !settings.interceptSystemNotifications, onCheckedChange = { keep ->
                                    hub.repository.store.update { it.copy(interceptSystemNotifications = !keep) }
                                })
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Locked or screen off? Android keeps the original. Bloop shows a private catch-up after unlock.",
                                fontFamily = MontserratFontFamily,
                                fontSize = 11.sp,
                                color = pal.inkMuted,
                                lineHeight = 15.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            BloopPillChip("WhatsApp banner settings", false, Modifier.fillMaxWidth()) {
                                val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, "com.whatsapp")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { ctx.startActivity(intent) }
                            }
                        }
                    }

                    else -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Priority apps", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text("Star up to six apps below. Drag to rank their messages in Now and previews.",
                                fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(8.dp))
                            if (settings.priority.apps.isNotEmpty()) {
                                PriorityRows(settings.priority.apps, settings.reducedMotion,
                                    label = { pkg -> installedApps.firstOrNull { it.first == pkg }?.second ?: pkg },
                                    icon = { pkg -> BloopPillChip("×", false) {
                                        hub.repository.store.update { it.copy(priority = it.priority.copy(apps = it.priority.apps - pkg)) }
                                    } },
                                    onStep = { hub.soundAndHaptics.playTick() }
                                ) { apps -> hub.repository.store.update { it.copy(priority = it.priority.copy(apps = apps)) } }
                                Spacer(Modifier.height(14.dp))
                            }
                            Text("Pinned Shelf (${settings.pinnedAppPackages.size}/6) & Privacy", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Keep in Android saves a swipe-down copy. Turn off Banner in phone settings for just the Bloop popup. With copies off, unlocked previews are lost if Bloop restarts.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            if ("com.instagram.android" in settings.lockedContentPackages) {
                                Text("Instagram previews are private. Turn off Lock below to see new DMs.",
                                    fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkPrimary)
                                Spacer(Modifier.height(8.dp))
                                BloopPillChip("Find Instagram", false) { appQuery = "Instagram" }
                                Spacer(Modifier.height(8.dp))
                            }
                            OutlinedTextField(
                                value = appQuery,
                                onValueChange = { appQuery = it },
                                placeholder = { Text("Search apps...", fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                trailingIcon = if (appQuery.isNotEmpty()) {
                                    {
                                        Text(
                                            "×",
                                            color = pal.inkMuted,
                                            fontSize = 18.sp,
                                            modifier = Modifier.bounceClick(0.85f) { appQuery = "" }.padding(horizontal = 8.dp)
                                        )
                                    }
                                } else null,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            val q = appQuery.trim().lowercase()
                            val filteredApps = remember(installedApps, q, settings.pinnedAppPackages, settings.lockedContentPackages, settings.mutedPackages, settings.privacyBlocklistPackages) {
                                val base = if (q.isEmpty()) installedApps else installedApps.filter { (pkg, lbl) ->
                                    lbl.lowercase().contains(q) || pkg.lowercase().contains(q)
                                }
                                if (q.isEmpty()) {
                                    base.sortedByDescending { (pkg, _) ->
                                        when {
                                            pkg in settings.pinnedAppPackages -> 3
                                            pkg in settings.lockedContentPackages -> 2
                                            pkg in settings.mutedPackages || pkg in settings.privacyBlocklistPackages -> 1
                                            else -> 0
                                        }
                                    }
                                } else base
                            }
                            if (filteredApps.isEmpty()) {
                                Text("No matching apps found.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, modifier = Modifier.padding(vertical = 8.dp))
                            }
                            filteredApps.take(50).forEach { (pkg, label) ->
                                val keepCopy = settings.keepsAndroidCopy(pkg)
                                val pinned = pkg in settings.pinnedAppPackages
                                val lockedApp = pkg in settings.lockedContentPackages
                                val muted = pkg in settings.mutedPackages
                                val hidden = pkg in settings.privacyBlocklistPackages
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val starred = pkg in settings.priority.apps
                                    Text(if (starred) "★" else "☆", fontSize = 23.sp, color = if (starred) pal.amber else pal.inkMuted,
                                        modifier = Modifier.bounceClick {
                                            when {
                                                starred -> hub.repository.store.update { it.copy(priority = it.priority.copy(apps = it.priority.apps - pkg)) }
                                                settings.priority.apps.size < 6 -> hub.repository.store.update { it.copy(priority = it.priority.copy(apps = it.priority.apps + pkg)) }
                                                else -> android.widget.Toast.makeText(ctx, "Remove a priority app first", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }.padding(6.dp))
                                    Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, maxLines = 1)
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Keep in Android", Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 11.sp, color = pal.inkPrimary)
                                    Switch(checked = keepCopy, onCheckedChange = { keep ->
                                        hub.repository.store.update {
                                            it.copy(keepAndroidByApp = it.keepAndroidByApp + (pkg to keep))
                                        }
                                    })
                                    BloopPillChip("Banner ↗", false) {
                                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pkg)
                                        runCatching { ctx.startActivity(intent) }.onFailure {
                                            android.widget.Toast.makeText(ctx, "Open app notifications in Android settings", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    BloopPillChip("Pin", pinned, accentColor = pal.mint, onClick = {
                                        hub.repository.store.update { s ->
                                            s.copy(pinnedAppPackages = if (pinned) s.pinnedAppPackages - pkg else (s.pinnedAppPackages + pkg).take(6))
                                        }
                                    })
                                    Spacer(Modifier.width(3.dp))
                                    BloopPillChip("Lock", lockedApp, accentColor = pal.accentViolet, onClick = {
                                        hub.repository.store.update { s ->
                                            s.copy(lockedContentPackages = if (lockedApp) s.lockedContentPackages - pkg else s.lockedContentPackages + pkg)
                                        }
                                    })
                                    Spacer(Modifier.width(3.dp))
                                    BloopPillChip("Block", muted, accentColor = pal.amber, onClick = {
                                        hub.repository.store.update { s ->
                                            s.copy(mutedPackages = if (muted) s.mutedPackages - pkg else s.mutedPackages + pkg)
                                        }
                                    })
                                    Spacer(Modifier.width(3.dp))
                                    BloopPillChip("Hide", hidden, accentColor = pal.coral, onClick = {
                                        hub.repository.store.update { s ->
                                            s.copy(privacyBlocklistPackages = if (hidden) s.privacyBlocklistPackages - pkg else s.privacyBlocklistPackages + pkg)
                                        }
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Keep the dragged row in the same composition until release. Only commit one settings write.
@Composable
private fun <T : Any> PriorityRows(
    items: List<T>, reduced: Boolean, label: (T) -> String,
    icon: @Composable (T) -> Unit, onStep: () -> Unit, commit: (List<T>) -> Unit
) {
    val pal = BloopTheme.palette
    val step = with(LocalDensity.current) { 52.dp.toPx() }
    var active by remember(items) { mutableStateOf<T?>(null) }
    var y by remember { mutableFloatStateOf(0f) }
    val target = (y / step).roundToInt().coerceIn(0, items.lastIndex)
    fun moved(item: T, index: Int) = items.toMutableList().apply { remove(item); add(index, item) }
    val preview = active?.let { moved(it, target) } ?: items
    Box(Modifier.fillMaxWidth().height(52.dp * items.size)) {
        items.forEachIndexed { original, item ->
            key(item) {
                val held = active == item
                val slot = preview.indexOf(item)
                val position by animateFloatAsState(
                    if (held) y else slot * step,
                    if (reduced || held) snap() else spring(dampingRatio = 0.83f, stiffness = 540f),
                    label = "priorityPosition"
                )
                val lift by animateFloatAsState(if (held && !reduced) 1f else 0f,
                    spring(dampingRatio = 0.8f, stiffness = 480f), label = "priorityLift")
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier.fillMaxWidth().height(48.dp).zIndex(if (held) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (held) y else position
                            scaleX = 1f + 0.022f * lift
                            scaleY = scaleX
                            shadowElevation = 9.dp.toPx() * lift
                            this.shape = shape
                        }
                        .background(if (held) pal.accentViolet else pal.elevated, shape)
                        .semantics {
                            customActions = buildList {
                                if (original > 0) add(CustomAccessibilityAction("Move up") { commit(moved(item, original - 1)); true })
                                if (original < items.lastIndex) add(CustomAccessibilityAction("Move down") { commit(moved(item, original + 1)); true })
                            }
                        }.padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val ink = if (held) androidx.compose.ui.graphics.Color.White else pal.inkPrimary
                    Text("${slot + 1}", Modifier.width(26.dp), color = if (held) ink else pal.inkMuted, fontFamily = FredokaFontFamily, fontSize = 13.sp)
                    icon(item)
                    Text(label(item), Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, color = ink, fontSize = 14.sp, fontFamily = FredokaFontFamily)
                    Box(Modifier.size(48.dp).pointerInput(items, step) {
                        detectVerticalDragGestures(
                            onDragStart = { y = original * step; active = item; onStep() },
                            onDragCancel = { active = null },
                            onDragEnd = {
                                val dest = (y / step).roundToInt().coerceIn(0, items.lastIndex)
                                active = null
                                if (dest != original) commit(moved(item, dest))
                            }
                        ) { change, dy ->
                            change.consume()
                            val before = (y / step).roundToInt()
                            y = (y + dy).coerceIn(0f, items.lastIndex * step)
                            if (before != (y / step).roundToInt()) onStep()
                        }
                    }, contentAlignment = Alignment.Center) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(3) {
                                Box(Modifier.size(17.dp, 2.dp).background(ink.copy(alpha = 0.65f), RoundedCornerShape(1.dp)))
                            }
                        }
                    }
                }
            }
        }
    }
}
