package com.bloop.app.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.PixelMascotCompose
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.system.PermissionHelper
import com.bloop.core.system.PermissionSnapshot
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.SpriteAtlasCache

@Composable
fun OnboardingScreen(
    cache: SpriteAtlasCache,
    permissions: PermissionSnapshot,
    onRequestCalendar: () -> Unit,
    onRequestPostNotif: () -> Unit,
    onFinish: () -> Unit
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    val (oemTitle, oemBody) = remember { PermissionHelper.oemBrandHint() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pal.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(8.dp))
        PixelMascotCompose(cache, MascotState.IDLE_BREATHE, CoatPalette.MINT, HatAccessory.NONE, size = 108.dp)
        Spacer(Modifier.height(10.dp))
        Text("Meet Bloop", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = pal.inkPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "Your cozy pixel Dynamic Island, ambient focus companion, and floating screen pet. Zero notification interception — everything stays on your phone.",
            fontFamily = MontserratFontFamily,
            fontSize = 13.5.sp,
            color = pal.inkMuted,
            lineHeight = 19.sp
        )
        Spacer(Modifier.height(20.dp))

        PermissionRowCard(
            title = "Music Control Access (Optional)",
            subtitle = "Required by Android solely to control Spotify, YT Music & podcasts with album art. Bloop never reads, hides, or blocks your notifications.",
            granted = permissions.notificationListener,
            buttonLabel = "Enable"
        ) { PermissionHelper.openNotificationListenerSettings(ctx) }

        Spacer(Modifier.height(12.dp))
        PermissionRowCard(
            title = "Cutout Island Overlay (Recommended)",
            subtitle = "Uses an Accessibility overlay solely to draw around your camera cutout. Never reads screen text, passwords, or window content.",
            granted = permissions.accessibilityOverlay,
            buttonLabel = "Turn on"
        ) { PermissionHelper.openAccessibilitySettings(ctx) }

        Spacer(Modifier.height(12.dp))
        PermissionRowCard(
            title = "Draw Over Apps (Fallback)",
            subtitle = "Needed for summoning Bloop across apps or running the island without Accessibility.",
            granted = permissions.drawOverApps,
            buttonLabel = "Allow"
        ) { PermissionHelper.openOverlaySettings(ctx) }

        Spacer(Modifier.height(12.dp))
        PermissionRowCard(
            title = "Calendar (Optional)",
            subtitle = "Read-only access for the radial 'Follow My Day' clock and meeting alerts.",
            granted = permissions.calendarRead,
            buttonLabel = "Grant"
        ) { onRequestCalendar() }

        Spacer(Modifier.height(12.dp))
        PermissionRowCard(
            title = "Notifications & Reminders",
            subtitle = "Allows silent keep-alive reliability and water/focus alerts.",
            granted = permissions.postNotifications,
            buttonLabel = "Allow"
        ) { onRequestPostNotif() }

        Spacer(Modifier.height(14.dp))
        CozyCard {
            Text(oemTitle, fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.inkPrimary)
            Spacer(Modifier.height(4.dp))
            Text(oemBody, fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { PermissionHelper.openBatteryOptimizationSettings(ctx) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (permissions.batteryUnrestricted) "Battery Unrestricted ✓" else "Set Battery Unrestricted")
            }
        }

        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onFinish,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = pal.accentViolet),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text(
                if (permissions.canShowIsland) "Enter Bloop Sanctuary" else "Continue to App",
                fontFamily = FredokaFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = Color.White
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    val pal = BloopTheme.palette
    CozyCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(title, fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.inkPrimary)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted, lineHeight = 16.sp)
            }
            Spacer(Modifier.width(10.dp))
            if (granted) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(pal.mint.copy(alpha = 0.22f))
                        .border(1.dp, pal.mint.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("Ready", color = pal.mint, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = pal.accentViolet),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(buttonLabel, fontFamily = MontserratFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}
