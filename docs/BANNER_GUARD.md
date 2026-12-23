# Bloop Banner Guard handoff

Harshit wants Android heads-up banners to return when Bloop stops, crashes, loses notification access or hides the island. Keep Android shade copies by default. The earlier permanent ADB override was undone, including the separate WhatsApp Banner switch. The Realme owner approved installing the guard and granting WRITE_SECURE_SETTINGS to the guard alone.

- The release apps use the same signing identity. Only the signature-protected bound service in banner-guard writes heads_up_notifications_enabled. It has no network or notification access.
- BannerGuardClient in app binds while the overlay is attached, visible and enabled, the screen is unlocked, and the listener is connected. A foreground privacy block releases the binding. Bloop sends an empty heartbeat every 3 s.
- Android unbinds on Bloop process death. BannerService restores 1 on unbind or after 9 s without heartbeats. RestoreReceiver recovers a saved override after boot or helper replacement. If both apps are killed or the guard itself is force-stopped, a global setting can remain disabled. This is not an OS guarantee.
- Do not disable individual apps' Banner switches. Global ON cannot undo those. Confirm the connected phone before deployment. Keep uncommitted work intact.

## Release and verify in PowerShell

Use the Android SDK platform-tools adb executable. Install the guard first. The main app and guard need matching signatures.

```powershell
.\gradlew.bat assembleRelease testDebugUnitTest --max-workers=2
adb install -r banner-guard/build/outputs/apk/release/banner-guard-release.apk
adb shell pm grant com.bloop.guard android.permission.WRITE_SECURE_SETTINGS
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.bloop.app/.MainActivity
adb shell settings get global heads_up_notifications_enabled
```

Expected 0 when unlocked and fully ready. After force-stopping only com.bloop.app expect 1. Launch the main app again and confirm 0 after both services connect. Check that OEM battery restrictions do not prevent recovery. Avoid clearing app data.

## Emergency recovery

Restore before removing the guard. If the main app is running, first stop its binding by switching off the island.

```powershell
adb shell settings put global heads_up_notifications_enabled 1
adb shell pm revoke com.bloop.guard android.permission.WRITE_SECURE_SETTINGS
```
