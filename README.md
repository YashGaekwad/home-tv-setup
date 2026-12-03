# Home TV setup: Electricity app + Clean Your TV customisations

Everything needed to rebuild the home TVs if something breaks.

| Folder | What it is |
|---|---|
| `app/` | **Electricity** - Android TV app (`com.yashg.electricity`) that reads MGVCL smart-meter usage and estimates the bill |
| `tools/set-login.ps1` | One-time: saves the MGVCL login on the TV (typed on the PC, stored encrypted on the TV) |
| `cleanyourtv/patches/` | Local changes to the [Clean Your TV](https://github.com/Gathin23/cleanyourtv) launcher |
| `cleanyourtv/themes/` | Theme `config.json` per TV (push with `tools/theme.sh`) |
| `cleanyourtv/debloat/` | The package lists disabled on each TV (undo with `tools/restore.sh`) |

## TVs

| TV | Model | Setup |
|---|---|---|
| Main TV | Xiaomi MiTV-AXSO1 (dangalFHD, Android 9) | Debloat, launcher, Apple glass theme, **utility card**, Electricity app, AdGuard Private DNS |
| Second TV | Xiaomi MiTV-AXSO2 (dangalUHD, Android 9) | Debloat, launcher, photo wallpaper + glass theme, starts on Home (`HOME_KEY_SERVICE=1`) |
| Airtel TV | Xiaomi MiTV4I (magnolia, Android 9) | Bare debloat, opens HDMI 3 (Airtel Xstream) at power-on, one-tile Home |

## Electricity app

- Signs in to the MGVCL smart-meter portal in a hidden WebView with the saved login, opens **Usage → Daily**
  and reads the chart (the portal's own data calls need its JWT/CSRF tokens, so it reads the rendered page).
- Refreshes **every 2 hours** in the background (JobScheduler); opening the app shows the last reading at once.
  OK on the remote refreshes, Menu shows the website itself (for a sign-in problem).
- Publishes rows on `content://com.yashg.electricity.utilities/rows` for the launcher's utility card, with a
  `level` (ok / warn / alert → green / amber / red) and an `alert` line:
  - **Slab warning**: amber when the month is on course to pass 100 units, red once past it (a unit goes from
    about ₹6.97 to ₹7.71 all-in); otherwise the card says how many units are left to the next slab.
  - **Spike alert**: the latest day at 2× or more a usual day at home (median of the last 30 days, leaving out
    days under 2 kWh when the house is empty) and at least 3 kWh over it turns the card red.
  - **Time of day**: the share of units in each band (night, peaks) when the portal's chart has it. This meter's
    daily chart currently returns zeros for the bands, so the split stays hidden until the portal fills them.
- Bill estimate (`Bill.java`), MGVCL RGPU monthly, as a real bill is built:
  GERC slabs (₹3.05 first 50, ₹3.50 next 50, ₹4.15 to 250, ₹5.20 above) + ₹70 fixed (load > 6 kW)
  + FPPPA ₹2.72/unit − night discount (₹0.60 × ~27% of units) → + 15% electricity duty.
  **Update `FPPPA_PER_UNIT` when a new bill shows a different fuel adjustment.**

Build and install (JDK 17+, Android SDK 34):

```bash
./gradlew assembleRelease
adb -s <tv ip>:5555 push app/build/outputs/apk/release/app-release.apk /data/local/tmp/elec.apk
adb -s <tv ip>:5555 shell pm install -r /data/local/tmp/elec.apk
```

Save the login once (asks for username and password; nothing is stored on the PC):

```bash
powershell -ExecutionPolicy Bypass -File tools/set-login.ps1 -TvHost <tv ip>
```

The launcher asks once whether to show the Electricity card: answer **Show**.

## Launcher utility card (Clean Your TV patch)

`cleanyourtv/patches/utility-card.patch` adds `UtilityCard.java` and an off-by-default `utility_card` switch:
a glass card above the dock with one tile per app that publishes rows through a provider carrying meta-data
`com.gathin.tvhome.UTILITY_ROWS` (columns: `title`, `accent`, `primary`, `detail`, `updated`). The launcher reads
those rows only; it still has no network. Future home devices add their own provider and appear as more tiles.
Remote: Up from the dock selects the card, OK opens the source app, Down returns to the dock, Up goes to the top bar.

`cleanyourtv/patches/config-xml-dock-and-card.patch` is the local `config.xml`: 6-column dock
(Netflix, Prime Video, YouTube, JioHotstar, Sony LIV, Z5), Live TV = `com.android.tv`, `utility_card` default.

Made against cleanyourtv commit `15b3e5ac` (2026-11-09). To re-apply after pulling a newer cleanyourtv:

```bash
cd cleanyourtv
git apply --3way ../mgvcl-tv/cleanyourtv/patches/utility-card.patch
git apply --3way ../mgvcl-tv/cleanyourtv/patches/config-xml-dock-and-card.patch
cd launcher && TV_HOST=<tv ip> STOCK_LAUNCHER=none ./build-and-install.sh
cd .. && TV_HOST=<tv ip> tools/theme.sh ../mgvcl-tv/cleanyourtv/themes/axso1
```

Themes: copy a `themes/<tv>/config.json` into a folder with its wallpaper (`axso1` includes the glass wallpaper
from the cleanyourtv repo, MIT licence, © Gathin; `axso2` used a family photo that is not stored here) and push it with `tools/theme.sh`.

## TV Wellbeing app

`wellbeing/` (`com.yashg.wellbeing`) shows how the TV is used, as a second tile on the home card and in its own app:

- **Screen time** today and over 7 days, per app, from Android's own usage records (the home screen and settings
  don't count). This TV's clock restarts at 1977 after a reboot until it syncs, which upsets Android's older
  records, so the app also keeps each day itself.
- **Left on**: the TV on with no remote press for 45 min while nothing plays, or 3 h while a video plays. From
  then on each minute counts, with a rough cost (assumes about 80 W at ₹7 a unit).
- **Rest reminder**: after 2 hours of watching in one go, a note shows in the corner for 15 seconds, then again
  every 2 hours. Turning the TV off for 5 minutes starts a new stretch.

It has no internet permission. The background part is an accessibility service that only sees remote key presses,
never what's on screen, and never blocks a key. Setup, once, from the PC:

```bash
adb shell appops set com.yashg.wellbeing GET_USAGE_STATS allow
adb shell settings put secure enabled_accessibility_services com.yashg.wellbeing/com.yashg.wellbeing.Watcher
adb shell settings put secure accessibility_enabled 1
adb shell dumpsys deviceidle whitelist +com.yashg.wellbeing
```

With two sources (Electricity and Screen time) the launcher card shows two narrower tiles side by side, without the
third figure and the bar chart (see `cleanyourtv/patches/utility-card.patch`).

## Security notes

- The MGVCL password is never in this repo or on the PC: `set-login.ps1` sends it once to the TV, where it is
  encrypted with an Android Keystore key. The receiver only accepts the ADB shell (`android.permission.DUMP`).
- Close network ADB on the TVs after any change (USB debugging off, revoke authorisations, reboot,
  `tools/adb-closed.py <tv ip>`): port 5555 is plaintext.

## Gestures (shelved experiment)

> **Status: shelved (Nov 2026), not installed on any TV.** It worked in the guided test, but everyday use from the
> sofa was not good enough. The TV runs only ~2–4 recognitions a second (with two hands tracked), a hand 3 m away is
> tiny in the picture, and holding up an arm or wrist for long gets tiring. On Android 9 an app cannot send real remote keys
> without network ADB (which stays open), so moving and OK in apps that draw their own screen (YouTube) were unreliable.
> The code is kept for reference. Its last, untested state is a fingertip "joystick" (`PalmMove`: point and move the
> fingertip, the selection follows), thumbs up / down for volume, a fist to select, victory for back and "I love you"
> to mute. The table and notes below describe the earlier palm-tilt version.
> If it is picked up again, the open-source [Legvan/tv-remote](https://github.com/Legvan/tv-remote) (MIT) shows how
> to send real key presses through the TV's own ADB, using [AdbLib](https://github.com/cgutman/AdbLib).

`gestures/` is a test app for controlling the TV with hand gestures through a USB webcam (the MiTV-AXSO1 exposes
it as a standard camera). It uses Google's MediaPipe gesture recogniser (`gesture_recognizer.task`, Apache 2.0)
on the TV's CPU, about 4 recognitions a second on this 32-bit chip, and shows the camera, the hand points and the
recognised gesture. Frames stay in memory only; the app has no internet permission.

| Gesture | Meaning |
|---|---|
| Open palm tilted to your right / left, held | Scroll right / left (repeats while held) |
| Upright open palm | Rest (does nothing) |
| Thumbs up (or point up) / thumbs down, held | Up / down |
| Fist next to your face | Play / pause |
| Pinch (OK sign) | OK / open |
| Victory | Back |
| "I love you" sign | Home |

Tuned with a guided test from the sofa (press OK in the app; it logs to
`/sdcard/Android/data/com.yashg.gestures/files/diag.txt`). The webcam follows the hand with a full-resolution window
so a hand ~3 m away is big enough for the model. Flicks were dropped: at ~5 frames a second a wrist snap is one or two
frames and its direction can't be told from the pull before it; the held tilt reads cleanly. Last run: right 9/9,
left 7/7, up 29 frames, down 37 frames, no scrolls with the hand resting.

**Background control** (`GestureControl`, an accessibility service): runs the same engine while the TV screen is on,
shows a small dot top-right (grey = watching for the wake palm, green = awake) and acts: tilt / thumbs / OK move and
press the focused item through the screen's accessibility information (apps that draw their own screen may not
respond), victory / "I love you" are Back / Home, the fist sends play/pause as a media key. **Wake first**: hold an
upright open palm still for about a second; it sleeps again after 10 s without a gesture, so other people's hands do
nothing. The Gestures tile has an on/off switch and the guided test; the camera stops with the screen off.

Build: `./gradlew :gestures:assembleRelease`, install, then once:

```bash
adb shell pm grant com.yashg.gestures android.permission.CAMERA
adb shell settings put secure enabled_accessibility_services com.yashg.gestures/com.yashg.gestures.GestureControl
adb shell settings put secure accessibility_enabled 1
```

(Append with `:` if other accessibility services are already listed.)
