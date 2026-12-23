# Bloop: Tech Stack Evaluation & Performance Architecture

> **Goal:** Fastest possible 24/7 Android Dynamic Island and floating overlay pet, paired with the cleanest, coziest companion app UI.  
> **Companion docs:** [PLAN.md](PLAN.md) | [DESIGN_AND_MASCOT.md](DESIGN_AND_MASCOT.md) | [README.md](../README.md)

---

## 1. The Verdict: Hybrid Dual-Renderer Native Kotlin

Do **not** use a single renderer for both surfaces. An always-on overlay and a rich cozy app have opposite engineering constraints:

| Surface | Engine | Why |
| --- | --- | --- |
| **Always-on Island + Super-Deck + Summoned Pet** (`:overlay-engine`) | **Pure Native Android `View` + Hardware `Canvas` / `RenderNode` + `SpringAnimation`** | Zero Compose runtime/recomposer overhead sitting in RAM 24/7. Instant window resizing at 60–120Hz with zero snapshot-state allocation or GC spikes. |
| **Cozy Companion App** (`:app`) | **Kotlin + Jetpack Compose + Material 3 + Navigation 3** | Matches Harshit's existing **Mimo** stack directly. Best ergonomics for lush day/night rooms, springy sheets, live previews, and customizers. |

This split keeps the background island ultra-lean while giving the companion app full Compose polish.

---

## 2. Why Not Other Stacks?

| Candidate | Resident Overlay RAM (est.) | Idle CPU / Battery | Cutout Window Control | UI Polish | Verdict |
| --- | --- | --- | --- | --- | --- |
| **Hybrid Native Kotlin (View Overlay + Compose App)** | **~18–28 MB** (overlay engine; `<40 MB` split) | **<0.5% CPU, ~0.8–1.5% batt/day** | Direct `WindowManager` + `AccessibilityService` + AGSL | **10/10** (120Hz spring shell + crisp pixel soul) | **Recommended** |
| **Pure Jetpack Compose Overlay** (`ComposeView` in `WindowManager`) | ~45–85 MB | Medium (recomposer + `ViewTreeLifecycleOwner` hacks + resize jank) | Works, but rapid morphing triggers measure/recompose churn | 9/10 | Good for prototyping only; heavier 24/7 |
| **Flutter (Dart / Impeller)** | ~90–160 MB | High (engine stays resident for overlay) | Poor (`MethodChannel` glue; awkward `AccessibilityService` views) | 8/10 | Rejected for always-on overlay |
| **React Native / Expo** | ~100–200 MB | High (JS/Hermes bridge + UI thread contention) | Very poor (requires writing the entire island in Kotlin anyway) | 7/10 | Rejected |
| **Unity / Godot** | ~150–300+ MB | Very high (GPU loop drains battery in hours) | Broken for status-bar cutout overlays | Overkill | Rejected |
| **Rust / C++ NDK (Skia/OpenGL)** | ~12–20 MB | Ultra-low | Painful Android service/notification/IME interop for tiny gain | Harder to iterate | Unnecessary complexity for 2D pixel sprites + capsules |

---

## 3. Target Performance Budgets

These numbers are measurable gates (verified via `adb shell dumpsys meminfo`, Macrobenchmark, and Perfetto on a mid-range 4–6 GB phone plus a 2–3 GB test device/emulator):

| Metric | Target | Hard Ceiling | How We Hit It |
| --- | --- | --- | --- |
| Overlay idle CPU (no active animation) | `0.0% – 0.3%` | `1.0%` | Stop `Choreographer` callbacks when static or `ACTION_SCREEN_OFF`. |
| Overlay resident PSS RAM (app closed) | `18 – 28 MB` | `40 MB` | Pure `View`/`Canvas`, compact sprite atlases, optional `:overlay` process split (Phase 5). |
| Island expand / collapse frame time | `< 4 ms` P50, `< 8.3 ms` P95 (120Hz) | `< 16.6 ms` | `RenderNode` / clip-path morphing, zero object allocations in `onDraw()`, reused `Paint`/`Path`/`RectF`. |
| Pixel sprite playback rate | `4 – 10 FPS` stepped | `12 FPS` | Authentic retro pixel cadence; avoids redrawing pixels at 120Hz. |
| Companion app cold start (with Baseline Profile) | `< 450 ms` | `700 ms` | No Hilt graph generation, deferred non-critical init, R8 full mode + Baseline Profiles. |
| Battery drain over 24h typical use | `< 1.5%` | `3.0%` | Event-driven wakeups (`NotificationListenerService` callbacks, no polling loops!), cached astronomical daylight calc. |
| APK size (universal / split ABI) | `~4 – 8 MB` | `15 MB` | Lossless WebP sprite sheets, zero video/game-engine blobs, vector icons. |

---

## 4. Module Layout

Lean, pragmatic Gradle modules (avoiding over-engineered Clean Architecture boilerplate):

```text
Bloop/
├── settings.gradle.kts
├── gradle/libs.versions.toml         # Shared catalog aligned with Mimo toolchain
├── docs/                             # PLAN.md, TECH_STACK.md, DESIGN_AND_MASCOT.md
├── core-design/                      # Shared color/type tokens, pixel font, spring constants, theme
├── core-data/                        # Room DB (FocusSession, HydrationLog, GardenFlower, Rules),
│                                     # DataStore config, kotlinx.serialization models, Backup JSON
├── core-system/                      # IslandEventBus, NotificationParser, MessagingStyleExtractor,
│                                     # GmailTier1Parser, OtpDetector, MediaBridge, CalendarReader,
│                                     # DeviceStatusMonitor, AstronomicalSky, WeatherClient (Open-Meteo)
├── mascot-sprites/                   # Sprite sheet assets (lossless WebP), atlas metadata JSON,
│                                     # SpriteAtlasCache (nearest-neighbor Bitmap, trimMemory aware)
├── overlay-engine/                   # Pure Android Views (zero Compose dep!):
│                                     # IslandAccessibilityService, OverlayForegroundService,
│                                     # IslandCapsuleView, SuperDeckPagerView, RadialClockView,
│                                     # FloatingMascotView, PhysicsController (SpringAnimation),
│                                     # LiquidPillShader (AGSL API 33+ + Canvas fallback)
├── app/                              # Jetpack Compose companion app (Home, Deck, Day, Garden, Studio),
│                                     # Onboarding + Cutout Calibration + OEM Reliability Guide,
│                                     # QuickSettings Tile (SummonBloopTileService), manual AppContainer
└── benchmark/                        # Macrobenchmark + Baseline Profile generator
```

### Why Separate `:overlay-engine` With Zero Compose Dependency?
1. Enforces compile-time guarantee that zero Compose runtime classes sneak into the overlay views.
2. Keeps incremental builds fast.
3. Lets Phase 5 flip `android:process=":overlay"` in one manifest line (plus swapping `DataStore` to `MultiProcessDataStore` / `Messenger` IPC) if profiling shows Compose heap retention hurting low-RAM devices.

---

## 5. Exact Library & Android API Matrix

Aligned directly with Harshit's existing `Mimo` versions (`AGP 9.0.1`, `Kotlin 2.3.20`, `Compose BOM 2026.03.01`, `minSdk 26`, `targetSdk 35/36`, `JDK 17`):

| Concern | Choice | Notes / Trade-off |
| --- | --- | --- |
| **Build & Compiler** | Kotlin `2.3.x`, AGP `9.x`, R8 full mode, `shrinkResources = true` | Fast compilation, smallest APK, matches Mimo setup. |
| **Dependency Injection** | Manual `AppContainer` | Zero KSP/Hilt build tax for a solo project; clean constructor injection. |
| **Companion App UI** | Jetpack Compose + Material 3 + **Navigation 3** | Proven in Mimo; springy transitions and declarative customizer previews. |
| **Overlay Window & Physics** | Android `View` + `Canvas` + `RenderNode` + `androidx.dynamicanimation` (`SpringAnimation`, `SpringForce`) | Hardware-accelerated 120Hz capsule morphing, rubber-band drag, magnetic cutout snap. |
| **Liquid-Glass / Gooey Merge** | **AGSL `RuntimeShader` (API 33+)** | Optional metaball bridge when a mini-pill splits from the cutout (e.g. music on left + timer on right). Clean `Path` bezier fallback on API 26–32. |
| **Pixel Sprite Assets** | Lossless WebP sprite sheets + `BitmapFactory` (`inScaled = false`) + `Paint.isFilterBitmap = false` | Tiny APK footprint; razor-sharp nearest-neighbor pixel art at any screen DPI. |
| **Preferences & Rules** | `androidx.datastore:datastore-preferences` (or JSON `kotlinx.serialization`) | Atomic writes, coroutine `Flow`, supports `MultiProcessDataStore` later if needed. |
| **Structured History** | **Room SQLite** | Indexed local queries for Focus Garden flowers, daily hydration counts, focus minutes, and notification rule overrides. |
| **Notifications / Chats / Gmail T1 / OTP** | `NotificationListenerService` + `Notification.MessagingStyle` + `RemoteInput` | Instant access to messages, inline replies, Gmail actions, OTPs, calls, maps, deliveries; zero SMS/Gmail OAuth wall for v1. |
| **Media Control** | `MediaSessionManager` + `MediaController` | Universal across Spotify, YT Music, Apple Music, podcasts, Chrome. |
| **Calendar** | `CalendarContract` (`READ_CALENDAR`) | Read-only local query; supports Google, Samsung, Outlook, CalDAV/ICS. |
| **Weather & Sky** | Pure local sunrise/sunset math + optional **Open-Meteo** HTTPS (`HttpURLConnection` / OkHttp) | Zero API key, cached 2–3 hrs via `WorkManager`, works 100% offline. |
| **Audio & Haptics** | `SoundPool` (tiny `.ogg` SFX) + `HapticFeedbackConstants` / `VibrationEffect` primitives (API 30+) | Sub-5ms sound playback on pet tap, water confirm, flower bloom, and magnetic snap. |
| **Optional Gmail Tier 2** | Google Sign-In (`Credential Manager`) + Gmail REST API + `AndroidKeyStore` encryption | Phase 5 opt-in only; avoid shipping unused OAuth deps in v1. |
| **Startup & Smoothness** | `androidx.profileinstaller` + `androidx.benchmark:benchmark-macro-junit4` | Eliminates first-frame JIT jank on launch and first island expansion. |

---

## 6. Hard Android Engineering Problems & Mitigations

| Risk | Why It Happens | Mitigation |
| --- | --- | --- |
| **Cannot draw around camera cutout** | `TYPE_APPLICATION_OVERLAY` is clamped below the status bar on Android 12+ on most OEMs. | Use opt-in `AccessibilityService` with `TYPE_ACCESSIBILITY_OVERLAY` and `canRetrieveWindowContent="false"`. Provide graceful fallback below status bar if user declines. |
| **OEM aggressive background killing** | HyperOS, ColorOS, FuntouchOS, and OneUI kill services despite foreground notification. | Build a clean per-brand **Keep Bloop Alive** wizard (auto-start, unrestricted battery, lock-in-recents) triggered only on supported OEMs detected via `Build.MANUFACTURER`. |
| **Window resize jank during morph** | Calling `WindowManager.updateViewLayout()` every frame triggers costly SurfaceFlinger IPC. | Allocate one **bounding overlay window** for the active state (or snap window size once on expand start to max card height + transparent pass-through margins / `Region` touchable insets via `ViewTreeObserver` / `setTouchableInsets`!) and animate only `Canvas` / `RenderNode` bounds inside it at 120Hz! |
| **Cutout alignment varies per phone** | Punch-hole left, center, pill, teardrop, different DPIs. | Auto-seed coordinates from `WindowInsets.displayCutout` (`boundingRects`), then offer a 10-second drag/slider calibration screen with live overlay preview. |
| **Touch blocking in fullscreen games/apps** | Transparent overlay window eats clicks if `FLAG_NOT_TOUCHABLE` isn't scoped precisely. | Keep window `WRAP_CONTENT` tightly around the collapsed pill / pet sprite (`FLAG_NOT_FOCUSABLE \| FLAG_NOT_TOUCH_MODAL`). Only take focus temporarily when user opens inline Reply input! |
| **Battery drain from 24/7 loop** | Running `ValueAnimator` continuously or polling sensors kills battery. | Event-driven state bus; pause `Choreographer` immediately on `ACTION_SCREEN_OFF` and static idle frames; use `AlarmManager` only for explicit water/timer deadlines; zero GPS polling. |
| **Sensitive data leaks** | OTPs, DMs, or Gmail snippets showing on lock screen or over banking apps. | Auto-redact or hide on `KeyguardManager.isKeyguardLocked` (configurable); blocklist for banking/password managers; never log notification text; clear OTP from RAM after 60s. |
| **Play Store policy rejection** | Accessibility API and Gmail `gmail.*` scopes face strict review. | Ship Gmail T1 (notifications) by default; prominent in-app Accessibility disclosure before system toggle; zero data transmission (`android:canRetrieveWindowContent="false"`). |

---

## 7. Golden Rule for `overlay-engine` Code

Before merging any overlay change:
1. Zero `androidx.compose.*` imports inside `:overlay-engine`.
2. Zero allocations (`Paint`, `RectF`, `Path`, `String` concatenation loops) inside `onDraw()`.
3. Calling `ACTION_SCREEN_OFF` stops **every** running animator and sprite handler immediately.
4. Rapidly tapping the island 20 times in 2 seconds never flashes, leaks a duplicate window, or drops input focus.
