# Bloop

An always-on, cozy pixel-mascot **Dynamic Island**, **Super-Deck**, and **summonable screen companion** for Android.

Bloop lives around your camera cutout as a quiet, dark OLED pill. It reacts to everything happening on your phone (notifications, music, calls, messages, Gmail, calendar blocks, deliveries, OTPs, charging, timers) and expands into a fast, multi-page utility deck. Drag Bloop out of the island and it drops onto your screen as a living pixel pet that body-doubles your day, walks across your apps, reminds you to drink water, and snaps back into the cutout when you are done.

> Inspired by the **Leaf** ESP32-S3 desk-pet body-double video, adapted from a dedicated hardware display into an always-on Android island, and styled with the warm cozy DNA of **Mimo**.

---

## Core Pillars

1. **Always-On Dynamic Island (`<1 ms` frame budget, near-zero idle CPU)**
   - Wraps the punch-hole camera cutout cleanly using `AccessibilityService` (`TYPE_ACCESSIBILITY_OVERLAY`) with zero screen-content scraping, or falls back to `TYPE_APPLICATION_OVERLAY`.
   - Expands into a silky 120Hz capsule shell housing crisp 8 FPS retro pixel art.
2. **Super-Deck (Expandable Command Deck)**
   - Swipeable horizontal pages right inside the expanded island: **Now** (priority alerts, calls, OTP copy, live progress, delivery/Maps), **Media** (album art, waveform, scrub seek, play/pause/skip, output switcher), **Comms** (grouped chat messages with inline reply, Gmail peek/archive/mark-read), **Day** (radial "Follow My Day" calendar clock, focus timer, persistent water prompt, 1-min breathing), and **Tools** (flashlight, DND, volume/brightness sliders, quick note, pinned app shelf).
3. **Summonable Screen Overlay Pet**
   - Drag Bloop straight out of the island (or trigger via quick tile, double-tap, or widget) to summon a floating pixel companion over any app.
   - Walks, blinks, naps with a breathing-synced bubble, eats during lunch blocks, types on a tiny laptop during focus blocks, opens an umbrella in the rain, and snaps magnetically back into the island.
4. **Cozy Companion App**
   - Built with **Kotlin + Jetpack Compose + Material 3 + Navigation 3** following the warm day/night aesthetic, Fredoka + Montserrat typography, and spring-physics rules from Mimo.
   - Manage island cutout calibration, deck cards, notification filters, focus garden flowers, wardrobe skins, and sleep schedules.

---

## Recommended Tech Stack (Summary)

Bloop uses a **Hybrid Dual-Renderer** native Android architecture so the background island stays fast and light while the companion app stays expressive:

| Layer | Technology | Why |
| --- | --- | --- |
| Always-on island + floating pet | **Pure Android `View` + hardware `Canvas`/`RenderNode` + `SpringAnimation`** | Zero Compose runtime overhead in the 24/7 overlay; ~18–28 MB resident RAM goal, 0 FPS redraw when idle |
| Pixel mascot rendering | **Lossless WebP/PNG sprite atlases (`isFilterBitmap = false`)** | Crisp pixel edges at 4–10 FPS stepped timing inside a 60–120Hz morphing shell |
| Optional liquid-glass/gooey split | **AGSL `RuntimeShader` (API 33+) with `Canvas` bezier fallback (API 26–32)** | Smooth cutout-to-mini-pill merging on modern Android without breaking older phones |
| Companion app UI | **Kotlin 2.3.x + Jetpack Compose + Material 3 + Navigation 3** | Matches Mimo's stack directly; fast development, rich animations, warm tactile polish |
| Local persistence | **DataStore (prefs/config) + Room SQLite (logs, garden, rules)** | Fast, local-first, offline by default, zero monthly server cost |
| System integrations | **`NotificationListenerService`, `MediaSessionManager`, `CalendarContract`, `BatteryManager`, `AlarmManager`, `SoundPool`** | Full command-deck access without unnecessary cloud APIs or heavy SDKs |

Read the full comparison and performance budget in [docs/TECH_STACK.md](docs/TECH_STACK.md).

---

## Architecture at a Glance

```mermaid
flowchart LR
    subgraph SYS["Android System Signals"]
        NLS["NotificationListenerService\n(Apps, Chats, Gmail T1, OTP, Maps, Delivery)"]
        MS["MediaSessionManager\n(Playback, Art, Seek)"]
        CAL["CalendarContract\n(Read-only Day Blocks)"]
        DEV["Battery / BT / Calls / Alarm"]
        GM["Gmail API (Optional T2)\nOAuth + AndroidKeyStore"]
    end

    subgraph CORE["Shared Core (:core-system, :core-data)"]
        BUS["IslandEventBus\n(Priority Queue + Dedupe + Privacy Filter)"]
        DB["DataStore + Room\n(Rules, Water, Focus Garden, Logs)"]
        CLK["Astronomical Sky & Routine Engine"]
    end

    subgraph OVL["Always-On Overlay (:overlay-engine)"]
        VIEW["Native View + Canvas + SpringAnimation\n(Cutout Island, Super-Deck, Summoned Pet)"]
        SPR["Sprite Atlas Cache\n(Nearest-Neighbor Blit, 4-10 FPS)"]
    end

    subgraph APP["Companion App (:app)"]
        UI["Jetpack Compose Sanctuary\n(Home, Deck, Day, Garden, Studio)"]
    end

    NLS & MS & CAL & DEV & GM --> BUS
    DB & CLK --> BUS
    BUS --> VIEW
    SPR --> VIEW
    UI <--> DB
    UI <--> BUS
```

---

## Project Documentation

- [docs/PLAN.md](docs/PLAN.md): Master product plan, Leaf video analysis (with full transcript insights), Mimo reuse map, full **Super-Deck** feature spec, summonable overlay behavior, privacy guardrails, and phased roadmap.
- [docs/TECH_STACK.md](docs/TECH_STACK.md): Why native hybrid Kotlin beats pure-Compose overlays, Flutter, React Native, and game engines; RAM/CPU/battery targets; module layout; API matrix; and Android/OEM risk mitigations.
- [docs/DESIGN_AND_MASCOT.md](docs/DESIGN_AND_MASCOT.md): Bloop's pixel character spec, 20-state sprite sheet plan, seasonal sky system, color/typography tokens (day, night, OLED island), spring physics table, and 5-tab companion app map.

---

## Build & Install Commands (Windows PowerShell)

Make sure `JAVA_HOME` points to **JDK 17** and your phone is connected with USB debugging enabled (`adb devices`).

### Make Debug APK
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat assembleDebug --no-daemon
```
Output: `app\build\outputs\apk\debug\app-debug.apk`

### Install Debug APK (safe reinstall — keeps Accessibility enabled)
```powershell
adb install -r "app\build\outputs\apk\debug\app-debug.apk"
adb shell am start -n com.bloop.app.debug/com.bloop.app.MainActivity
```

### Run Unit Tests
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat testDebugUnitTest --no-daemon
```

### One-Time Release Keystore Setup
1. Generate your private keystore (outside the repo, prompts for password locally):
```powershell
& "C:\Program Files\Java\jdk-17\bin\keytool.exe" -genkeypair -v `
  -keystore "$HOME\.android\bloop-release.jks" `
  -alias bloop `
  -keyalg RSA -keysize 2048 -validity 10000
```
2. Copy `keystore.properties.example` to `keystore.properties` (already gitignored) and fill in your local values.

### Make Release APK (R8 minified & resource-shrunk)
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat assembleRelease --no-daemon
```
Output: `app\build\outputs\apk\release\app-release.apk` when `keystore.properties` is configured, or `app-release-unsigned.apk` otherwise.

### Install Release APK (once signed)
```powershell
adb install -r "app\build\outputs\apk\release\app-release.apk"
adb shell am start -n com.bloop.app/com.bloop.app.MainActivity
```

---

## Current Status

All 6 Android modules (`:core-design`, `:mascot-sprites`, `:core-data`, `:core-system`, `:overlay-engine`, `:app`) and pixel-art assets/logo/SFX are implemented and compiling cleanly:
- **Assets**: `tools/generate_assets.py` + `tools/generate_expansion_assets.py` produce **28 multi-frame `48×48` pixel sprite sheets**, 8 FX particles, 16 pixel UI icons, 6 room diorama props, 4 seasonal trees (including winter cardinal), 7 Focus Garden flowers, 7 hats, brand logo, adaptive/round/monochrome icons, and 4 softened `.wav` SFX (77 PNGs total).
- **Verified locally**: `gradlew.bat assembleDebug testDebugUnitTest --no-daemon` passed with zero errors, zero Kotlin warnings, zero `androidx.compose` dependencies inside `:overlay-engine`, and **17/17 JVM unit tests** passing (`StreakAndBackupTest`, `OtpDetectorTest`, `CompanionBrainAndSkyTest`, `IslandEventBusTest`).
- **Live-verified on device (Realme RMX3780, Android 15)**: Camera-safe `WRAP_CUTOUT` / `BELOW_CUTOUT` placement, Camera Fit Studio with live alignment guide & 1 dp steppers, zero-jitter expand/collapse, `ACCESSIBILITY_OVERLAY` above `StatusBar`, WhatsApp interception + orphaned summary clearing, locked-app/chat redaction, keyword & per-app blocking, compact auto-hiding mascot bubble with working `×`/`Dismiss`, IME-safe reply dialog, steady `Charging` state return, and pure `#000000` OLED dark theme (`Midnight Cozy`).
- **Planned next**: Phase 5 optional Gmail Tier 2 OAuth inbox, release keystore signing, Baseline Profiles/Macrobenchmark, and 24-hour battery measurement.

Target platform: **Android 8.0+ (API 26 to API 36)**, local-first, offline-capable, zero mandatory backend.
