# ThorHUD

A tiny (**65 KB**), zero-dependency performance HUD overlay built specifically for the **AYN Thor** dual-screen Android handheld — **no Shizuku, no root/Magisk, no Wireless Debugging pairing, no ads, and no tracking**.

**Why I built this:** Other apps for the same job were either cumbersome to set up (requiring Shizuku and Wireless Debugging pairing) or didn't offer a simple, customizable way to show just the stats I wanted. I also wanted a **consistent** overlay across everything I play, since each game, emulator, and native port comes with its own built-in counter and layout. ThorHUD was vibe-coded with Gemini in an interactive back-and-forth, taking inspiration from tools like [PULSE](https://github.com/keiretrogaming/pulse), [FPS-Meter-Android](https://github.com/rdevz-ph/FPS-Meter-Android), [Peanuts Native](https://github.com/igawa6/peanuts-native), and [Wayfinder](https://github.com/Thor-Wayfinder/thor-wayfinder) to put everything I needed into one tiny, hassle-free overlay.

> **How it works without Shizuku:** AYN's Thor firmware ships a built-in vendor service called `PServerBinder` (the same backend used by stock handheld tuning tools). ThorHUD calls `PServerBinder` directly to pull real `SurfaceFlinger` game FPS and sysfs thermal/clock/load/power metrics in **one lightweight shell call per tick**.

---

## Screenshots

### In-Game Examples
| Dark Glass (`30 FPS` — *Persona 3 Reload*) | RTSS (`60 FPS` — *BioShock*) |
| :---: | :---: |
| ![In-game Dark Glass 30 FPS](docs/screenshots/ingame-top.png) | ![In-game RTSS 60 FPS](docs/screenshots/ingame-top-2.png) |

### Settings App
| Presets, Layout & Live Preview | Custom Items & Reordering |
| :---: | :---: |
| ![Presets and layout](docs/screenshots/01-presets-layout.png) | ![Items and ordering](docs/screenshots/02-items-order.png) |

| 7 Live-Switchable Themes | Setup & Live Diagnostics |
| :---: | :---: |
| ![Themes](docs/screenshots/03b-themes.png) | ![Setup and diagnostics](docs/screenshots/04-setup-diagnostics.png) |

| Size, Opacity & Edge Margin |
| :---: |
| ![Size and opacity](docs/screenshots/03-themes-size.png) |

---

## Features

### 14 Toggleable & Reorderable Metrics
Enable any combination and arrange them in any order with instant **▲ / ▼** buttons:
- **FPS** — Real on-screen game FPS via `SurfaceFlinger --timestats` (`present2present` histogram), using a **dual-panel per-layer fix** so Screen-2 UI updates never skew a 30 fps game's reading; freezes count toward the number
- **FPS Graph** — Smooth mini sparkline graph drawn right inside the pill
- **1% Low** (`1%L`) — Average FPS over the slowest 1% of frames in the last 60 seconds, tracked per game
- **Frame Time** (`ms`)
- **CPU Temp** — The same `cpu-0-1` sensor AYN's own TEMP tile uses, so the two agree to within about a degree (they refresh at different moments). Shown in `°C` or `°F`; individual cores can run several degrees hotter
- **GPU Temp** — Peak across the Thor's 8 `gpuss` thermal zones
- **Battery Temp** — From Android `BatteryManager`
- **CPU Load %** — Computed from `/proc/stat` deltas
- **GPU Load %** — From `/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage`
- **CPU Clock** — Peak across `cpufreq/policy*/scaling_cur_freq`
- **GPU Clock** — From `/sys/class/kgsl/kgsl-3d0/clock_mhz`
- **Power Draw (`W`)** — Live `current_now × voltage_now` from battery sysfs *(shows `--` while plugged in, when the battery current is charging rather than usage)*
- **RAM Usage** — Used / Total GB via `ActivityManager`
- **Battery %** — Sticky broadcast (zero root calls) with charging bolt icon

Smart labels keep the pill clean: when only CPU temp is enabled it renders `54°`; when multiple temps are enabled it automatically prefixes `C 54° | G 51° | B 28°`.

### Presets, Layouts & Themes
- **Presets:** `Minimal` (FPS · CPU Temp · Battery), `Normal`, `Full`, and `Custom`
- **2 Layout Modes:** **1-Line Pill** or compact **2-Line Card**
- **7 Themes:** `Dark Glass`, `OLED Black`, `MangoHUD`, `RTSS` (monospace), `Crimson`, `Text Only` (outlined, zero background box), and `Light Frost`
- **Live Interactive Preview** pinned at the top of the app using the exact same `HudPillView` renderer as the real overlay
- **Color Cues** (toggleable) — calm cyan/teal for locked 30 fps games, green for 50+, amber/red for low FPS, hot temps, high wattage, or low battery

### Dual-Screen Placement & Controls
- **Screen selector:** **Top Screen** (`displayId 0`) or **Bottom Screen** (`Screen-2`)
- **6 Anchor Positions:** `Top-Left`, `Top-Center`, `Top-Right`, `Bot-Left`, `Bot-Center`, `Bot-Right` — completely **click-through** (`FLAG_NOT_TOUCHABLE` / `FLAG_NOT_FOCUSABLE`) when locked
- **Free Drag Mode:** Unlock to drag the pill anywhere, then turn off to lock & restore click-through
- **Size (`60–160%`)**, **Opacity (`20–100%`, shown at just under 80% at most while locked, because Android 12+ blocks taps through anything more solid)**, **Edge Margin (`2–36 dp`)**, **Refresh Rate (`0.5s` / `1.0s`)**, **Temp Unit (`°C` / `°F`)**
- **Quick Settings Tile** (with 1-tap *Add Quick Settings Tile* button inside the app)
- **Notification Controls:** `Hide / Show` and `Stop`
- **Update alerts:** one silent notification per new version plus a banner in the app; tapping either opens the GitHub release page
- **Sleeps with the screen:** all polling stops while the screen is off
- **Optional toggles:** `Auto-hide on home screen` (off by default — always shows everywhere when ON) and `Start on boot`

---

## Requirements & Permissions

- **Device:** Tested on **AYN Thor** (`QCS8550` / Snapdragon 8 Gen 2, Adreno 740, Android 13). Other AYN/Retroid devices that expose `PServerBinder` should work too; devices without it gracefully fall back to `Choreographer` + readable sysfs.
- **Permissions requested:**
  - `SYSTEM_ALERT_WINDOW` — draw the overlay pill over games
  - `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` — keep the overlay alive
  - `POST_NOTIFICATIONS` — show the ongoing `Hide/Show` + `Stop` notification on Android 13+
  - `RECEIVE_BOOT_COMPLETED` — optional *Start on boot*
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — optional *Unrestricted* battery prompt
  - `INTERNET` — used only for the update check, which asks GitHub for the latest release about once a day (hourly at most while GitHub is unreachable). Nothing is downloaded or installed for you, and you can turn it off under *Setup & Diagnostics*. With it off, ThorHUD only goes online if you tap *Check for Updates*.

---

## Install

1. Download `ThorHUD-v1.2.1.apk` from [Releases](../../releases/latest) and install it on your AYN Thor.
2. Open **ThorHUD** → tap **Grant Overlay Permission**.
3. *(Recommended)* Tap **Set Battery to Unrestricted** and **Add Quick Settings Tile**.
4. Flip the top-right switch **On** (or toggle the **ThorHUD** tile in Quick Settings).

---

## Build from Source

No Gradle or Maven downloads required — builds cleanly with pure Android SDK tools (`aapt2`, `javac`, `d8`, `zipalign`, `apksigner`):

```bash
export ANDROID_HOME=/path/to/Android/Sdk   # needs platforms;android-34 and build-tools;35.0.0
export JAVA_HOME=/path/to/jdk-21
./build.sh
```

Output: `ThorHUD-v1.2.1.apk` (a local signing keystore `thorhud.keystore` is generated on first build and ignored by git).

---

## Credits & License

- `PServerBinder` invocation pattern and dual-panel `SurfaceFlinger --timestats` per-layer measurement approach inspired by [keiretrogaming/pulse](https://github.com/keiretrogaming/pulse).
- Released into the public domain under [The Unlicense](LICENSE) — completely unrestricted; fork, modify, or use it however you like.
