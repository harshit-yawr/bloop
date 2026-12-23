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
    var category by remember { mutableIntStateOf(0) } // 0=Layout, 1=Comms, 2=Alerts, 3=Apps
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
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 108.dp)
    ) {
        Text("Super-Deck", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text("Sorted controls for pages, messages, Gmail, OTP, and apps.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Layout", "Comms", "Alerts", "Apps"),
            selectedIndex = category,
            onSelect = { category = it }
        )
        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = category,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn() + slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 340f)) { it / 12 * dir }) togetherWith
                    (fadeOut() + slideOutHorizontally { -it / 14 * dir })
            },
            label = "deckCategory"
        ) { cat ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (cat) {
                    0 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Deck Pages", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DeckPage.entries.forEach { page ->
                                    val enabled = page in settings.enabledPages
                                    BloopPillChip(
                                        label = page.label,
                                        selected = enabled,
                                        onClick = {
                                            hub.repository.store.update { s ->
                                                val next = if (enabled) s.enabledPages - page else s.enabledPages + page
                                                s.copy(enabledPages = next.ifEmpty { listOf(DeckPage.NOW) }.sortedBy { it.ordinal })
                                            }
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Show unread count badge on Deck tab", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.showDeckBadge,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(showDeckBadge = v) } }
                                )
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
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
                            Text("Quick Reply Chips", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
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
                                    Text("Gmail Tier 1 Triage", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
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
                                    Text("OTP 1-Tap Copy", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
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
                                    Text("Notification chime", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                                    Text("Soft 2-note pixel chime on new alerts (auto-muted in Silent / Vibrate / DND).", fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted, lineHeight = 13.sp)
                                }
                                BloopPillChip("Test", false) {
                                    hub.soundAndHaptics.previewNotifChime()
                                }
                                Spacer(Modifier.width(6.dp))
                                Switch(
                                    checked = settings.notificationSoundsEnabled,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(notificationSoundsEnabled = v) } }
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Intercept notifications into Bloop", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                                    Text("Auto-clears WhatsApp/chat/mail system banners into Bloop Deck & summoned pet (keeps calls & alarms untouched).", fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted, lineHeight = 13.sp)
                                }
                                Switch(
                                    checked = settings.interceptSystemNotifications,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(interceptSystemNotifications = v) } }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "To stop even the brief 1-frame Android heads-up flash from WhatsApp, toggle off its floating banner once inside system settings.",
                                fontFamily = MontserratFontFamily,
                                fontSize = 11.sp,
                                color = pal.inkMuted,
                                lineHeight = 15.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            BloopPillChip("Quiet WhatsApp Popups", false, Modifier.fillMaxWidth()) {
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
                            Text("Pinned Shelf (${settings.pinnedAppPackages.size}/6) & Privacy", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Pin to Tools, Lock previews (shows 'New notification' only), Block notifications, or Hide island inside banking apps.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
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
                                val pinned = pkg in settings.pinnedAppPackages
                                val lockedApp = pkg in settings.lockedContentPackages
                                val muted = pkg in settings.mutedPackages
                                val hidden = pkg in settings.privacyBlocklistPackages
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, maxLines = 1)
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
