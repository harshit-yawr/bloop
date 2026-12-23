# Bloop: Design System, Pixel Mascot & Motion Spec

> **Design DNA:** Cozy charm of **Duolingo** + frictionless speed of **Blinkit** + warm sanctuary surfaces of **Mimo** + crisp retro pixel-art soul.  
> **Companion docs:** [PLAN.md](PLAN.md) | [TECH_STACK.md](TECH_STACK.md) | [README.md](../README.md)

---

## 1. Visual Polarity: Silky Shell, Pixel Soul

Bloop balances two distinct visual registers on purpose:

| Surface | Feel | Visual Rule |
| --- | --- | --- |
| **Island Shell & Expanded Super-Deck** | Smooth, modern, iOS-grade OLED capsule | True dark OLED base (`#08090C`) with crisp hairline border (`#1F2330`), soft translucent tint only when media/sky reacts, smooth 120Hz spring curves. |
| **Bloop Mascot & Tiny Props** | Retro Tamagotchi / Leaf pixel craft | Authored on a **`48×48` logical pixel grid** with nearest-neighbor scaling (`isFilterBitmap = false`). Soft charcoal ink outline (`#1A2424`, never harsh pure black on light sky), 2-step cel shading, rosy blush pixels. |
| **Companion App Sanctuary** | Warm daylight paper / cozy midnight navy (inherited from Mimo) | Cream `#FBF7EE` day canvas, `#1E2640` night navy canvas, warm cream cards `#FFFDF8`, violet `#5D38FD` primary action. Zero tacky purple/neon AI gradients. |

---

## 2. Color Tokens

### Companion App (Day & Night — aligned with Mimo `Color.kt`)

| Token | Day | Night | Usage |
| --- | --- | --- | --- |
| `bgCanvas` | `#FBF7EE` | `#161C30` | Root scaffold background |
| `bgSurface` | `#FFFDF8` | `#252D47` | Cards, sheets, floating nav pill |
| `bgElevated` | `#F0EDFF` | `#2D395B` | Selected chips, subtle pills |
| `inkPrimary` | `#28233C` | `#F7F5FF` | Headlines, labels |
| `inkMuted` | `#7A758E` | `#A5ADC6` | Timestamps, secondary copy |
| `accentViolet` | `#5D38FD` | `#8F75FF` | Primary CTAs (`Summon Bloop`, `Save`) |
| `borderHairline` | `#EBE6DF` | `#364166` | Card and row dividers |
| `alertCoral` | `#EE5A5A` | `#FF7676` | Missed call, urgent timer, destructive |
| `hydrateSky` | `#4CC9F0` | `#66D9FF` | Water droplet & hydration progress |
| `focusMint` | `#34D399` | `#4ADE80` | Focus timer ring, completed tasks, Bloop tint |
| `glowAmber` | `#FFC86E` | `#FFD180` | Warm lamp light, streaks, OTP spark |

### Dynamic Island & Super-Deck (OLED First)

| Token | Hex | Usage |
| --- | --- | --- |
| `islandCore` | `#06070A` | Seamless blend with black camera punch-hole |
| `islandSurface` | `#101218` | Expanded deck card backing |
| `islandTile` | `#181C26` | Quick action buttons & grouped message rows |
| `islandBorder` | `#FFFFFF` @ `10%` | Ultra-thin edge catchlight so the pill reads cleanly on dark wallpapers |
| `islandText` | `#F6F7FB` | Primary readout |
| `islandTextMuted` | `#9AA3B8` | Subtitles, sender labels, timestamps |

### Calendar Pastel Wedges (Radial "Follow My Day" Clock)
Reuses Mimo's 12 pastel folder swatches (readable on both day and dark island dials):
`#E8E0FE` (Study/Deep Work), `#D2F7D6` (Meals/Health), `#D3E7FE` (Gym/Walk), `#FDE2CD` (Chores/Transit), `#FDD7E4` (Friends/Call), `#FDF2C7` (Creative/Build), `#CBF6EE` (Break/Rest), `#E2E2E6` (Busy/Other).

---

## 3. Typography

| Role | Font Family | Notes |
| --- | --- | --- |
| App expressive headings | **Fredoka** (variable, 500–700) | Warm, rounded, matches Mimo |
| UI controls, body, notifications, emails | **Montserrat** (400–700) | Crisp legibility at small sizes inside the Super-Deck |
| Retro pixel timer, speech bubble, clock ticks | **Pixelify Sans** or **Silkscreen** (bundled TTF) | Used *only* on tiny retro surfaces (`23:31`, `"Drank?"`, pixel badges) for authentic Leaf-style charm |

Minimum touch target inside Super-Deck: **`40–48dp`** (forgiving for one-handed top-of-screen thumb reach).

---

## 4. Mascot Spec: **Bloop**

### Character Direction
- **Shape:** Soft chubby seafoam-mint mochi droplet (`#8CF2C4` base, `#5EDB9E` bottom shade, `#D6FFEC` top-left highlight pixel arc) with stubby rounded feet, tiny expressive pixel eyes, rosy blush cheeks (`#F9A8B8`), and a signature **dual-leaf sprout / bobble antenna** (sways on walk and reacts to breeze/music).
- **Grid:** Base canvas `48×48` logical pixels; rendered at integer or crisp nearest-neighbor scales (`32dp` mini-island peek, `56–72dp` summoned screen pet, `120–160dp` companion app sanctuary).
- **Unlockable Coats (Free Local Collection):** Seafoam Mint (default), Matcha Cream, Peach Mochi, Lavender Cloud, Midnight Ink, Sakura Blush, Lemon Butter.
- **Layered Pixel Props (Drawn Over Base Sprite):** Tiny round headphones (music), miniature laptop (focus/work), noodle bowl (lunch/dinner), water glass (hydration), open umbrella (rain), tiny nightcap (sleep), sunglasses (summer/bright), graduation/study scarf.

### Sprite Animation Matrix (Target v1 Pack)

| State ID | FPS | Loop? | Trigger | Visual Cue |
| --- | --- | --- | --- | --- |
| `idle_breathe` | 4 | Yes | Default rest | Gentle 1px vertical squash + leaf bob |
| `blink` | 8 | One-shot | Every 3–7s random | Eyes snap to flat pixel lines for 2 frames |
| `walk_right` / `walk_left` | 8 | Yes | Summoned roam | Alternating planted stubby foot steps + sprout sway |
| `turn_pivot` | 10 | One-shot | Before changing walk dir | Quick front-facing squash transition |
| `sleep_bubble` | 4 | Yes | Idle >5m / bedtime / `Nap` | Squashed wide body, closed eyes, glossy bubble inflates, lifts, drifts, pops |
| `eat_bowl` | 6 | Yes | Meal calendar block | Tiny noodle/rice bowl + happy chewing + blush |
| `work_laptop` | 6 | Yes | Focus timer / Work block | Miniature glowing laptop, bobbing focus eyes, occasional sparkle |
| `drink_water` | 8 | One-shot | User confirms water prompt | Holds droplet glass, gulps, happy `^ ^` eyes + hearts |
| `water_nudge` | 4 | Yes | Persistent hydration reminder | Points upward at `"Did you drink water?"` speech card |
| `breathe_guide` | 6 | Yes | 1-min breathing exercise | Synced 4s inhale expand / 4s hold / 4s exhale squash |
| `music_bop` | 8 | Yes | Active `MediaSession` playing | Wears pixel headphones, rhythmic head bob + floating eighth notes |
| `call_ring` | 10 | Yes | Incoming / active call | Holds tiny ringing phone, excited bounce |
| `mail_peek` | 8 | One-shot | New VIP/Gmail notification | Envelopes pop beside Bloop with subtle tilt |
| `msg_wave` | 8 | One-shot | Incoming chat DM | Waves stubby arm + mini speech dot |
| `otp_sparkle` | 10 | One-shot | OTP detected | Tiny key/sparkle hops up to invite 1-tap copy |
| `charge_zap` | 8 | Yes (3s) | Charger plugged in | Happy wiggle + floating yellow pixel bolt |
| `focus_celebrate` | 10 | One-shot | Timer completes | High spring jump + pixel flower pops + confetti dots |
| `rain_umbrella` | 6 | Yes | Live rain weather | Opens tiny pastel umbrella with slanted rain pixels |
| `drag_dangle` | 8 | Yes | User drags Bloop | Eyes wide `o o`, legs dangle with slight velocity lag |
| `fall_squash` | 12 | One-shot | Released onto screen edge | Drops via gravity, wide horizontal squash → spring rebound |

### Dynamic Sky & Seasonal Tree (Sanctuary + Expanded `Day` Card)
- **Sky phases (computed offline from local latitude/timezone or user override):** Dawn (`05:30–07:30` peach-lilac), Day (`07:30–17:00` soft sky blue), Sunset (`17:00–19:30` warm apricot-rose), Night (`19:30–05:30` deep indigo + crescent moon + twinkling pixel stars).
- **Weather layers:** Clear, Cloudy (drifting pixel clouds), Rain (diagonal soft streaks + umbrella), Snow (drifting flakes + snow on tree), Storm (rare muted lightning flash).
- **Seasonal background tree:** Spring pink blossoms, Summer lush green, Autumn golden orange, Winter bare branches with snow cap and a tiny red pixel bird (direct nod to Leaf).

---

## 5. Motion & Spring Physics Laws

All shell transitions run via `androidx.dynamicanimation.animation.SpringAnimation` at native display refresh rate (60–120Hz):

| Interaction | Stiffness | Damping Ratio | Notes |
| --- | --- | --- | --- |
| Island collapse → expand (Super-Deck) | `380f` | `0.78f` | Crisp bloom with tiny organic bounce, zero sluggish lag |
| Super-Deck → collapse | `460f` | `0.86f` | Snappier retreat so it clears screen content immediately |
| Deck horizontal page swipe | `340f` | `0.82f` | Momentum-aware velocity handoff |
| Split mini-pill pop out/in | `420f` | `0.72f` | Playful elastic detach from cutout |
| Summoned Bloop magnetic snap to cutout | `500f` | `0.74f` | Triggered inside ~80dp radius + `CLOCK_TICK` haptic |
| Bloop landing squash-and-stretch | `320f` | `0.62f` | `scaleX 1.24 / scaleY 0.78` → settles to `1.0` |
| Button press feedback | `600f` | `0.85f` | Scale `0.94f` while held, instant spring release |

### Interruption & Reduced-Motion Rules (from Mimo `UI_RULES.md`)
- Every spring re-targets in flight rather than restarting from zero (`animateToFinalPosition()`), so rapid taps never flash or jump.
- When Android's `Settings.Global.ANIMATOR_DURATION_SCALE == 0` or Bloop's **Calm / Reduced Motion** toggle is on: disable idle wandering, umbrella/rain drift, and bounce overshoot; cross-fade cleanly in `<= 120ms`.

---

## 6. Companion App Screen Map (5 Floating Capsule Tabs)

Matches Mimo's floating bottom capsule pill aesthetic with a single clear primary action per screen:

| Tab | Name | Purpose |
| --- | --- | --- |
| **0** | **Home** | Live sanctuary room preview (sky, seasonal tree, animated Bloop), `Summon Bloop` hero pill CTA, quick action row (`Pet`, `Water`, `Breathe`, `Nap`), active island status badge (Online / Permission needed). |
| **1** | **Deck** | Visual configurator for the Super-Deck: reorder/toggle pages (`Now`, `Media`, `Comms`, `Day`, `Tools`), pinned app shelf picker, quick-reply chips, OTP/notification priority & blocklist, Gmail Tier 1 / optional Tier 2 settings. |
| **2** | **Day** | Full-screen radial **"Follow My Day"** calendar clock, `CalendarContract` calendar checkboxes, meeting alert lead time (`5/10/15m`), water interval + active hours, sleep schedule, focus timer defaults. |
| **3** | **Garden** | Cozy **Focus Garden** pixel terrace displaying one flower per completed focus timer, daily hydration progress, focus streak, mood check-in calendar, and lightweight local stats. |
| **4** | **Studio** | Bloop coat skins & pixel props, 8 personality modes, island cutout calibration wizard (`X, Y, W, H, Radius` live preview), fullscreen game/banking auto-hide list, OEM battery-keeper guide, sound/haptic toggles, JSON export/import backup. |
