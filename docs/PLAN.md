# Bloop: Product Plan & Phased Roadmap

> **Status:** v1 multi-module Android app implemented, debug build & 16 JVM unit tests passing (physical device/emulator verification pending).  
> **Target:** Android API 26–36, 100% local-first by default, zero mandatory backend.  
> **Companion docs:** [TECH_STACK.md](TECH_STACK.md) | [DESIGN_AND_MASCOT.md](DESIGN_AND_MASCOT.md) | [README.md](../README.md)

---

## 1. Reference Video Breakdown (Leaf Desk Pet → Android Bloop)

Analysis combines the offline Whisper transcript (`faster-whisper small`, 78.0s) and visual inspection of 33 scene-change frames plus 13 evenly spaced frames from the attached Leaf video.

### Spoken & Visual Highlights

| Timestamp | What Happens in the Video | Android Bloop Adaptation |
| --- | --- | --- |
| `00:00–00:06` | Introduces **Leaf**, a desk body double living on a round ESP32-S3 display inside a 3D-printed sprout-eared stand. Eats noodle/salad bowls when she eats; sits by her MacBook typing on a tiny laptop when she works. | **Context-Aware Body Doubling:** Bloop reacts to your active calendar block or focus mode inside the island and when summoned on screen (typing sprite during Work/Study, bowl sprite at Lunch/Dinner, sleeping at bedtime). |
| `00:06–00:11` | Shows a persistent `"Did you drink water?"` speech box over Leaf next to a glass of water; box stays until tapped/confirmed. Shows **radial "Follow My Day" clock** with pastel pie slices (`work`, `lunch`, `work`, `gym`, `dinner`) and Leaf centered inside. | **Persistent Hydration Nudge + Radial Day Clock:** Tiny droplet indicator or speech card that stays gently docked until tapped (`Drank!`), plus a circular 12h/day schedule wheel inside the expanded **Day** deck page. |
| `00:11–00:13` | Focus timer mode: big chunky countdown (`23:31`) framed inside a top speech card with a green circumference progress ring and a smaller Leaf working underneath. | **Island Focus Pill & Ring:** Progress arc wraps around the camera cutout while collapsed; expands to show chunky pixel timer + mini Bloop typing + Pause/+5m/Done controls. |
| `00:39–00:49` | All sprites generated from one hand sketch; companion phone app pairs to control Pet, Water, Breeze, Nap, Timer, and Calendar alerts (`5 min before`). | **Cozy Companion App + Live Preview:** One-tap `Pet`, `Water`, `Breathe`, `Nap`, `Summon`, timer presets, and `CalendarContract` picker with live animated preview inside the app. |
| Frame details (`scene_20`, `frame_10`, `frame_11`) | Seasonal background tree (spring blossoms, summer leaves, autumn foliage, bare winter branch with red cardinal + snow). Live sunrise/afternoon/sunset/night sky. Breathing-synced sleep bubble that inflates, floats, and pops. **1-minute breathing exercise** guided by Leaf. **Focus garden** grows one flower per completed timer. Walk cycle with planted steps. | **Sky, Seasons & Focus Garden:** Local astronomical sunrise/sunset sky gradients + optional Open-Meteo weather (rain umbrella, snow). Complete focus sessions plant collectible pixel flowers inside the companion app's Garden tab. |

### Key Difference From the Video
Leaf is a static desk gadget. **Bloop lives inside your phone's active workflow** as both a high-speed utility command deck around the camera cutout and a playful pixel overlay you can pull onto any screen.

---

## 2. What We Inherit From Mimo (`C:\Users\harshit\Desktop\codes\Mimo`)

Bloop is a separate app with its own identity, yet inherits Harshit's proven UI laws and architecture patterns from Mimo so both apps feel crafted by the same studio:

| Mimo Source | Pattern Reused in Bloop |
| --- | --- |
| `docs/mimo-opie/UI_RULES.md` | Single clear primary action per surface; preview before visual edits; rapid-tap and interruption safety; respect reduced motion; 2–3 GB phone performance discipline; zero frame-by-frame image decoding. |
| `ui/theme/Color.kt` | Cozy warm cream (`#FBF7EE`), card (`#FFFDF8`), ink (`#28233C`), muted text (`#7A758E`), violet accent (`#5D38FD` / `#8F75FF`), night navy (`#1E2640` / `#161C30`), and 12 pastel swatches for calendar blocks and tags. |
| `ui/theme/Type.kt` | `Fredoka` for expressive headings and `Montserrat` for clean controls/body text. (Bloop adds a pixel display font exclusively for retro timers and speech cards.) |
| `ui/home/RoomCompanion.kt` | Cancellable coroutine action state machine (`IDLE, WALK, SLEEP, READ, WRITE, SIP, WATCH, STRETCH, YAWN, DANCE, PAT, CELEBRATE, PEEK`), smooth turn before reversing direction, overnight nap mode, reduced-motion guard. |
| `ui/home/CompanionRoutine.kt` | 8-personality system (`Balanced, Sleepy, Playful, Shy, Curious, Bookworm, Calm, Mischievous`) controlling idle cadence, favourite actions, sleep schedules, weather reactions, and music bobbing. |
| `ui/home/RoomWeather.kt` & `RoomLight.kt` | Time-of-day sky phase model (`MORNING, AFTERNOON, SUNSET, NIGHT`) and weather overlays (`CLEAR, CLOUD, RAIN, SNOW, STORM`). |
| `ui/components/MimoBottomNavBar.kt` | Floating white/navy capsule bottom navigation bar with spring-animated active tab pill. |
| Optional cross-app synergy | Deep-link shortcut inside Bloop's **Tools** deck to open Mimo's quick journal editor (`mimo://...` or explicit intent if Mimo is installed). Zero hard dependency. |

---

## 3. The Bloop Super-Deck (Every Useful Feature & Integration)

When collapsed around the punch-hole cutout, Bloop stays slim and quiet (status icon, mini Bloop head/eyes, live progress arc, or waveform bars). Tapping or long-pressing expands it into a **Super-Deck** with 5 fast horizontal swipe pages (plus smart auto-opening to whichever card is live right now).

### Page 1: `Now` (Live Activities & Priority Triage)
- **Live Notification Queue:** Smart grouping by app with priority scoring (calls > OTP > active delivery/navigation > direct messages > calendar > email > general > muted). Duplicate/spam throttling so noisy apps never flicker the pill.
- **OTP & Verification Code Catcher:** Regex-detects 4–8 digit codes from incoming SMS, WhatsApp, and Gmail notifications. Pops a compact `Copy 482910` chip that copies in 1 tap, clears the alert cleanly, and auto-expires from memory after 60 seconds.
- **Calls & VoIP:** Incoming/ongoing cellular, WhatsApp, and Telegram call pill with caller avatar, animated waveform, live duration chronometer, and `Answer / Decline / Mute / Speaker` actions pulled directly from notification actions.
- **Deliveries, Rides & Downloads:** Parses progress bars and chronometers from Zomato, Swiggy, Blinkit, Uber, Rapido, Play Store, and browser downloads into a live progress arc around the camera cutout with ETA readout.
- **Turn-by-Turn Navigation:** Reads Google Maps ongoing notification for direction arrow icon, distance, and next turn label right beside the cutout.
- **Charging & Accessories:** Plug-in charge spark animation, battery %, charging status/temp estimate (`BatteryManager`), low-battery sleepy Bloop with quick Battery Saver chip, and Bluetooth earbuds connect/disconnect pop-up.
- **Privacy & Active Mic/Cam Indicator:** Subtle colored dot next to Bloop when mic, camera, or screen recording is active (via system `Notification`/`AppOps` safe cues where permitted, no invasive hooks).
- **Alarms & Timers:** Active Clock app alarm snooze/dismiss and countdown display.

### Page 2: `Media` (Universal Player)
- Powered by `MediaSessionManager` (Spotify, YouTube Music, Apple Music, SoundCloud, VLC, browser audio, podcasts — zero app-specific APIs).
- **Collapsed state:** Miniature spinning album art or crisp Bloop bopping with headphones + tiny animated frequency bars.
- **Expanded state:** Blurred album-art tinted card, track title + artist, interactive scrub seekbar (when session supports `ACTION_SEEK_TO`), `Prev / Play-Pause / Next`, audio output route button (opens system output switcher panel on Android 11+), like/favorite action (when exposed by `PlaybackState.CustomAction`), and quick volume slider with haptic ticks.
- **Multi-session switcher:** Swipe small pill dots if two media sessions exist (e.g. Spotify paused + YouTube active).

### Page 3: `Comms` (Messages + Gmail Peek)
Two tabs/split sections inside one swipe page so chats and emails never drown each other:

1. **Messages & Chats** (WhatsApp, Telegram, Instagram DM, Google Messages/SMS, Discord, Slack)
   - Extracted via `Notification.MessagingStyle` (`NotificationListenerService`) — gives sender name, avatar, thread history preview, and group chat title **without requesting invasive `READ_SMS` permission**.
   - **Direct inline reply (`RemoteInput`)** straight inside the island with keyboard-safe repositioning (deck shifts safely or opens sleek compact reply sheet above IME).
   - **Quick-reply chips:** `On my way`, `👍`, `❤️`, `In a bit`, editable in app.
   - **One-tap actions:** `Mark read`, `Mute 1h`, `Dismiss`, `Open chat`.
2. **Gmail & Email (Two-Tier Privacy Architecture)**
   - **Tier 1 — Instant, Local-First (MVP, Zero OAuth):** Uses `NotificationListenerService` on `com.google.android.gm` (plus Outlook/Spark/etc.). Shows sender, subject, snippet, unread badge, and native notification actions (`Mark Read`, `Archive`, `Delete`, `Reply`). Zero cloud credentials, zero Google Play restricted-scope friction.
   - **Tier 2 — Optional Deep Inbox View (Phase 5 Opt-In):** Google Sign-In + Gmail API (`gmail.readonly` + optional `gmail.modify`) with `AndroidKeyStore`-encrypted session storage. Unlocks full unread inbox list inside the deck, VIP sender priority, smart local filters (OTP, Delivery, Exam/College, Newsletters), `Star / Archive / Trash`, and thread preview without leaving your current app. *(Note: public Play Store distribution of `gmail.*` requires Google OAuth restricted-scope verification and a privacy policy; keep it strictly opt-in or sideload/dev build friendly.)*

### Page 4: `Day` (Leaf Body-Double Hub)
- **Radial "Follow My Day" Clock:** Draws today's events from `CalendarContract` (read-only: works with Google Calendar, Samsung Calendar, Outlook, CalDAV/ICS) as pastel pie wedges around a 12h clock with Bloop in the center. Current time hand sweeps softly; tapping a wedge shows event title, time remaining, and location/meet link.
- **Upcoming Event Alert:** Configurable `5 / 10 / 15 min before` heads-up sign held by Bloop (`"Maths revision in 5m"`).
- **Focus Timer + Pomodoro:** Presets (`15 / 25 / 45 / 60m` or custom). While running, collapses to a tiny green progress ring + pixel countdown (`23:31`) with mini Bloop working on a laptop. Completing a session blooms a pixel **Focus Garden** flower and plays a soft chime + haptic pop.
- **Persistent Water Reminder:** Configurable interval (`30 / 45 / 60 / 90m`) and active window (e.g. `9 AM – 9 PM`). When due, shows a gentle droplet chip or speech bubble `"Did you drink water?"` that persists (non-blocking, tiny!) until tapped (`Drank` logs to today's count and resets the interval, `Snooze 15m` defers).
- **1-Minute Guided Breathing:** Bloop smoothly inhales/expands (4s), holds (4s), exhales/squashes (4s) with gentle haptic pulses and calming sky gradient.
- **Daily Mini-Check:** One-tap mood face pick (`Happy / Cozy / Focused / Tired / Stressed`) that updates Bloop's resting expression and logs locally.

### Page 5: `Tools` (Power Utility Strip & Pinned Shelf)
- **System Quick Toggles:** Flashlight (with torch strength slider on API 33+), Ringer/Vibrate/DND cycle, Screen rotation lock, Quick Settings / Wi-Fi / Bluetooth panel triggers (`Settings.Panel.ACTION_*` — modern Android compliant!).
- **Sliders:** Smooth springy **Media Volume** and **Brightness** mini-bars (using `WRITE_SETTINGS` opt-in for brightness).
- **Quick Capture:** Instant 1-line sticky note / reminder saved locally (or sent to Mimo journal via deep link if installed).
- **Pinned App Shelf:** 4–6 customizable app icons + shortcuts (e.g. Camera, Calculator, Notes, Mimo, Spotify, WhatsApp) for blink-fast switching.
- **Summon / Hide Bloop Button:** Instantly pops Bloop out onto the screen or calls it back home to the island.
- **Optional Mini Stats Row:** Today's water count (`5/8`), focus minutes (`75m`), unread VIP mail count, battery %.

### Smart Gesture Grammar

| Gesture | Collapsed Island | Expanded Super-Deck | Summoned Overlay Pet |
| --- | --- | --- | --- |
| **Single tap** | Expands active live card (configurable: open app instead) | Interacts with control or opens source app | Plays cute reaction (`PAT`, heart/bloop chirp, mood bubble) |
| **Long press** | Opens full **Super-Deck** on last/smart page | Enters quick edit / dismiss / mute menu | Picks Bloop up into **drag mode** (dangles!) |
| **Swipe left / right** | Switches between stacked live pills (e.g. Music ↔ Timer) | Switches Deck pages (`Now ↔ Media ↔ Comms ↔ Day ↔ Tools`) | Walks/tosses gently along screen edge |
| **Swipe up / tap outside** | Dismisses peeked banner (keeps ongoing activity quiet) | Collapses deck smoothly back to cutout | Drag upward into cutout = magnetic dock with snap haptic! |
| **Drag downward from island** | Summons Bloop straight out onto the screen! | Collapses & summons Bloop | Drops Bloop onto bottom bar or keyboard top edge |
| **Double tap** | Summon Bloop / Play-Pause Media (user-configurable) | Closes deck | Opens compact pet radial menu (`Water / Focus / Breathe / Nap / Dock`) |

---

## 4. Summonable Character Overlay Mode

Bloop is never trapped at the top bar. Users can summon it onto any screen from:
1. Dragging straight down out of the Dynamic Island.
2. Quick Settings Tile (`Summon Bloop`) in the Android shade.
3. Double-tap shortcut on the island (configurable).
4. "Summon" button inside the Bloop companion app or Tools deck.

### Behaviors & Physics
- **Entry:** Pops out of the cutout with downward gravity + slight squash-and-stretch on landing against the bottom bar, IME keyboard top (`WindowInsets` aware where readable), or chosen side perch.
- **Auto-docking:** Dragging within ~80dp of the camera cutout triggers a subtle glow ring and haptic tick; releasing snaps Bloop into the pill with a spring overshoot.
- **Perch & Edge Awareness:** Walks along bottom/side edges so it never blocks typing, video subtitles, or navigation gestures. Tap-through hitbox stays tightly bound to Bloop's sprite (`~56–72dp`), never blocking touches outside the character.
- **Context Reactions:** Switches to headphones when music plays, tiny laptop during focus timer, umbrella when raining, sleeping with rising bubble after 5 min idle or during sleep schedule, waving heart on pat.
- **Smart Auto-Hide Rules:** Auto-hides (or peeks minimally) during:
  - Landscape fullscreen games / video apps (user allow/deny app list)
  - Lock screen (toggleable)
  - Password / banking apps (`FLAG_SECURE` / user privacy blocklist)
  - Low-power / Battery Saver mode (drops to static icon)

---

## 5. Privacy, Permissions & Play Store Guardrails

Permissions are requested **incrementally via clear visual cards inside onboarding**, never as a scary wall of system popups.

| Permission | Needed For | Privacy Rule / Fallback |
| --- | --- | --- |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Live notifications, Media, Messages (`MessagingStyle`), Gmail T1, OTP, Maps, Delivery | 100% on-device; zero upload, zero telemetry. Core deck requires it. |
| `AccessibilityService` (optional, recommended) | Drawing **above** status bar right around the camera cutout (`TYPE_ACCESSIBILITY_OVERLAY`) | **Never reads window content or text** (`canRetrieveWindowContent="false"` in XML!). Prominent in-app disclosure. Falls back to `TYPE_APPLICATION_OVERLAY` if declined. |
| `SYSTEM_ALERT_WINDOW` | Summonable overlay pet & fallback island | Used solely for Bloop views; tiny hitboxes, never intercepts outside touches. |
| `READ_CALENDAR` | Radial "Follow My Day" clock & meeting alerts | Read-only local query via `CalendarContract`. |
| `POST_NOTIFICATIONS` | Foreground keep-alive notification & local reminders | Silent low-priority persistent channel for service reliability. |
| `CAMERA` (torch only, no capture) / `WRITE_SETTINGS` | Flashlight & brightness slider in Tools deck | Strictly optional; requested only when user taps those toggles. |
| `INTERNET` + `ACCESS_COARSE_LOCATION` | Optional live weather (Open-Meteo, no API key) | Strictly optional; user can pick a manual city or stay 100% offline with astronomical sunrise/sunset only! |
| Gmail API OAuth (`gmail.readonly` / `modify`) | Optional Phase 5 deep inbox peek | Opt-in only; `AndroidKeyStore` encrypted tokens. Documented separately for Play Store restricted-scope review. |

---

## 6. Phased Implementation Roadmap

### Phase 0: Foundation & Sprite Pipeline (Week 1)
- Initialize multi-module Gradle project matching Mimo's AGP/Kotlin/Compose toolchain (`minSdk 26`, `targetSdk 35/36`, R8 config, Version Catalog).
- Build `mascot-sprites` asset loader: lossless pixel sprite sheet packer + nearest-neighbor `Bitmap` atlas cache with frame-timed playback (`4–10 FPS`).
- Ship core Bloop sprites (`idle`, `blink`, `sleep_bubble`, `walk`, `work_laptop`, `eat`, `drink_water`, `music_bop`, `drag_dangle`, `fall_squash`).

### Phase 1: Always-On Island Engine + Cutout Calibration (Weeks 2–3)
- Implement `:overlay-engine` using pure Android `View` + `Canvas` + `SpringAnimation`.
- Dual overlay backend: `AccessibilityService` (`TYPE_ACCESSIBILITY_OVERLAY`, zero content retrieval) + `TYPE_APPLICATION_OVERLAY` fallback.
- Interactive cutout calibration wizard in the companion app (`X`, `Y`, `Width`, `Height`, `Corner Radius` with live drag preview).
- Core `NotificationListenerService` + `IslandEventBus` (priority queue, spam throttling, deduplication).
- Live cards for **Media** (`MediaSessionManager`), **Notifications**, **Calls**, **Charging/Battery**, and **OTP 1-tap copy**.
- Screen-off callback pause (`ACTION_SCREEN_OFF` → 0 FPS) and per-app fullscreen auto-hide list.

### Phase 2: Summonable Bloop Overlay + Body-Double Physics (Week 4)
- Drag-from-island gesture → spawn floating Bloop window with gravity, edge snapping, squash-and-stretch, and magnetic re-dock to cutout.
- Quick Settings Tile (`Summon Bloop`).
- Autonomous mini routine (adapted from Mimo's `RoomCompanion.kt` + `CompanionRoutine.kt`): idle, blink, walk along bottom edge, sleep bubble, pat reaction, `SoundPool` soft chimes + haptics.

### Phase 3: Super-Deck Pages (Weeks 5–6)
- Horizontal spring-paged Super-Deck inside the expanded island (`Now`, `Media`, `Comms`, `Day`, `Tools`).
- **Comms:** `MessagingStyle` grouped chats + inline `RemoteInput` reply + quick-reply chips + **Gmail Tier 1** notification triage (`Archive`, `Mark Read`, `Delete`, `Reply`).
- **Day:** Radial `CalendarContract` "Follow My Day" clock + `5 min before` meeting sign + **Focus Timer** (countdown ring + mini Bloop) + **Persistent Water Reminder** + **1-min Breathing Guide**.
- **Tools:** Flashlight, DND/Ringer, Rotation, Volume/Brightness sliders, Quick Note capture, Pinned App Shelf, Mimo deep-link slot.
- Maps navigation + delivery/download progress ring parsing.

### Phase 4: Cozy Sanctuary App, Focus Garden & Weather (Weeks 7–8)
- Full 5-tab Jetpack Compose companion app (`Home`, `Deck`, `Day`, `Garden`, `Studio`) styled with Mimo's day/night palette and floating capsule bottom nav.
- Live animated Bloop sanctuary room preview (time-of-day sky + seasonal tree + optional Open-Meteo weather).
- **Focus Garden** (Room SQLite history + collectible pixel flowers grown per completed timer + daily hydration chart + streaks).
- **Studio:** Bloop color skins, mini pixel hats/scarves, personality selector (8 modes), notification filter rules, quick-reply chip editor, backup/export JSON.

### Phase 5: Speed Hardening & Optional Gmail Tier 2 (Week 9+)
- **Baseline Profiles** + Macrobenchmark (measure cold launch, island expand jank, P95 frame time).
- Profile PSS RAM (`dumpsys meminfo`); if Compose heap pushes resident RAM above ~40 MB after closing the app, isolate `:overlay-engine` into `android:process=":overlay"` with `MultiProcessDataStore` / bound `Messenger` IPC.
- OEM reliability guide inside Settings (Xiaomi/HyperOS, Samsung OneUI, OnePlus/Realme ColorOS, Vivo FuntouchOS auto-start & battery exemption deep links).
- Optional **Gmail Tier 2** opt-in module (Google Sign-In + Gmail REST API + encrypted token storage + VIP sender rules).

---

## 7. Open Questions to Lock Before Coding Starts

1. **Bloop's exact silhouette:** Pure mint/cream droplet creature with a tiny sprout/antennae (nod to Leaf + Mimo), or a chunky little pixel mochi blob / ghost / cat?
2. **Default collapsed island look:** Ultra-minimal black OLED pill with subtle Bloop peeking only on events, or always showing Bloop's blinking pixel eyes inside the pill?
3. **Gmail scope for v1:** Ship Gmail Tier 1 (notification actions, zero OAuth, fast & Play-safe) first and gate Gmail Tier 2 behind an optional toggle? *(Recommended: yes.)*
4. **Repository setup:** Initialize Git under `harshit-yawr` and create the Android scaffold (`settings.gradle.kts`, `libs.versions.toml`, modules) next?
