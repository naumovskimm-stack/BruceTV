<div align="center">

<img src="docs/apple-touch-icon.png" alt="Bruce TV logo" width="96">

# Bruce TV

**A fast, good-looking home screen for Google TV.**

Plain Java · zero dependencies · about 7 MB · Android 9+ (tested on Google TV with Android 12)

**Downloader code: `7951789`** · [Download the latest APK](https://github.com/bruce-tv-launcher/BruceTV/releases/latest/download/bruce-tv.apk) · [Quick start](#quick-start)

</div>

> A fork of [Bruce TV by Martin Tenovski](https://github.com/martintenovski/BruceTV), without its Game Mode.
>
> Formerly **Luna TV** (and before that, Bearacle TV). The package id is still `com.bearacle.tv`, so it replaces the original on the TV. Android only updates an app signed with the same key: if the original Bruce TV is installed, uninstall it first (its settings are lost).

## What it is

Stock Google TV home is mostly ads and a recommendations feed, and it forces its own layout. Bruce TV replaces it with a launcher that is yours: your apps first and quick controls one button away.

## Features

- **A calm Home**: round apps, and the clock stands behind the trees and mountains of the photo. Press Down for All apps, Up or Back to return.
- **A Home button that works**: Google TV normally forces its own home. Bruce TV's accessibility service puts the launcher back on top.
- **Control Center**: backlight brightness, launcher Color and Contrast, Wi-Fi, Bluetooth, inputs, light and dark, sleep, wallpaper, a Fire pit standby (loops a video of your own), updates, restarting the TV and freeing up memory.
- **Rearrange Home and Apps**: open an app's menu (hold OK) › *Move on Home* or *Move in Apps*, then use the d-pad. *Sort A to Z* brings the standard order of Apps back.
- **Art with Back**: Back on the home screen starts the TV's screensaver. On Sony TVs with the Art Gallery screensaver, left and right change the picture; OK, Back or Home end it. This uses the accessibility service, which sees the remote's buttons only while the art is on.
- **Weather and wallpaper**: a live weather scene, photos that follow the sun (morning, day, evening, night), Art (30 paintings, each with a clock of its own), a daily photo or your own images. Light and dark can follow the sun too. Up on a top button shows the wallpaper full screen: Left and Right go through the pictures, OK keeps one. A thin white line marks the selected app, and in the dark the screen stays dim.
- **Self-updating**: Control Center › Updates reads this repo's releases, shows what's new, then installs.

## Quick start

### Step 1: Install Bruce TV on the TV

Pick whichever is easier for you.

If the original Bruce TV is on the TV, uninstall it first (its settings are lost).

#### Option A: with the Downloader app, on the TV only (easiest)

1. On the TV, open the app store and install **Downloader** by **AFTVnews**. Check the maker's name: there are fakes.
2. Allow it to install apps: TV Settings › Apps › Security & restrictions › **Unknown sources** (or *Install unknown apps*) › turn on **Downloader**. The menu names differ a little per TV. You can also wait until the TV asks.
3. Open Downloader, type the code **`7951789`** in the address field and choose **Go**. It always gets the newest version.
4. When the download is done, choose **Install**. If the TV says "Unsafe app blocked", see [Troubleshooting](#troubleshooting).
5. Open **Bruce TV** and follow the [setup](#step-2-follow-the-setup-wizard-on-the-tv).

On Android 13 or newer, the TV may block the Home button until you [lift the block once from a PC](#the-home-button-switch-goes-back-to-off).

#### Option B: from your phone (no PC needed)

1. On your phone, download [**`bruce-tv.apk`**](https://github.com/bruce-tv-launcher/BruceTV/releases/latest/download/bruce-tv.apk).
2. Send it to the TV with any file-transfer app (for example **Send Files to TV**, installed on both the phone and the TV). A USB stick works too.
3. On the TV, open the file in a file manager (for example *Files by Google* or *X-plore*) and choose **Install**. If it says installs from this app are blocked, allow it for that file manager and go back.
4. Open **Bruce TV** and follow the [setup](#step-2-follow-the-setup-wizard-on-the-tv).

On Android 13 or newer, the TV may block the Home button until you [lift the block once from a PC](#the-home-button-switch-goes-back-to-off).

#### Option C: from your PC (one command, sets everything up)

**On the TV**, turn on wireless debugging (once):

1. Settings › System › About, then press OK on **Build** (or *Android TV OS build*) seven times to unlock Developer options.
2. Settings › System › Developer options › turn on **Wireless debugging**. Note the **IP address and port** shown there. (The port changes after the TV restarts.)
3. First time only: choose **Pair device with pairing code**. It shows a pairing IP:port and a 6-digit code.

**On your PC**, download this project (green **Code** button › **Download ZIP**) and extract it. Open PowerShell in that folder and run:

```powershell
winget install Google.PlatformTools                  # once; then open a new PowerShell window
adb pair <pairing-ip:pairing-port> <6-digit-code>    # first time only
.\install-tv.ps1 -Tv <ip:port>                       # the address from Wireless debugging
```

`install-tv.ps1` downloads the latest release, installs it, grants all the permissions, lifts Android's block on the Home button (Android 13 or newer), turns on the **Bruce TV Home button** accessibility service, makes it your home screen and starts it. Run it again any time to update.

<details>
<summary>Option C by hand, or on Mac/Linux</summary>

Download [`bruce-tv.apk`](https://github.com/bruce-tv-launcher/BruceTV/releases/latest/download/bruce-tv.apk), then:

```bash
adb connect <tv-ip>:<port>
adb install -r bruce-tv.apk
adb shell appops set com.bearacle.tv WRITE_SETTINGS allow
adb shell appops set com.bearacle.tv REQUEST_INSTALL_PACKAGES allow
adb shell pm grant com.bearacle.tv android.permission.READ_MEDIA_IMAGES
adb shell cmd package set-home-activity com.bearacle.tv/.MainActivity
adb shell appops set com.bearacle.tv ACCESS_RESTRICTED_SETTINGS allow   # Android 13 or newer only
adb shell settings put secure enabled_accessibility_services com.bearacle.tv/.KeyService
adb shell settings put secure accessibility_enabled 1
```

(The `enabled_accessibility_services` line replaces the list; if you use other accessibility services, turn on *Bruce TV Home button* in Settings › Accessibility instead.)
</details>

### Step 2: Follow the setup wizard on the TV

The first time Bruce TV opens, a **setup wizard** guides you through the rest. It takes about a minute, and you can run it again any time from Control Center › System › **Setup**.

1. **Make the Home button open Bruce TV**: the wizard opens Accessibility settings; pick **Bruce TV Home button** and switch it On. It also makes Sleep and Restart in Control Center work. (The wizard skips this step if it's already on.)
2. **Brightness**: when Control Center asks for it later, allow Bruce TV to *modify system settings*.

## Known bugs and planned updates

- **Settings and controls:** merge the settings into one place and make some controls more intuitive to use, for example Brightness and Backlight.
- **Daily photo:** it might not refresh automatically. To be investigated and fixed.
- **Exit Bruce TV:** add an exit button or option.

## Troubleshooting

| Problem | Fix |
|---|---|
| `adb` can't connect | Wireless debugging must be on, and the port changes after a TV restart. Re-read the IP:port on the TV. If it still refuses, pair again. |
| Home button opens the stock Google TV home | Turn on **Bruce TV Home button** in Settings › Accessibility. |
| Play Protect says "Unsafe app blocked" when you install | Bruce TV is built for an older Android version, and newer TVs warn about that. If you got the app from this page or with the Downloader code, choose **More details** › **Install anyway**. |
| **Bruce TV Home button** goes back to Off by itself | Android blocks it. [Lift the block once from a PC](#the-home-button-switch-goes-back-to-off). |

### The Home button switch goes back to Off

Android 13 and newer block Accessibility for apps that were not installed from the Play Store. If you installed Bruce TV on the TV itself (Downloader, a file or a USB stick), the TV may switch **Bruce TV Home button** off again right away, without a message. Until the block is lifted, the Home button may open the TV's own home screen, and Sleep and Restart in Control Center don't work.

You need a PC once. Your apps and settings stay.

**With the script (Windows):** follow [Option C](#option-c-from-your-pc-one-command-sets-everything-up), also if Bruce TV is already on the TV. It lifts the block and turns the switch on.

**By hand (Windows, Mac or Linux):**

1. Turn on Wireless debugging on the TV and pair the PC, as in [Option C](#option-c-from-your-pc-one-command-sets-everything-up).
2. On the PC, run:

   ```bash
   adb connect <tv-ip>:<port>
   adb shell appops set com.bearacle.tv ACCESS_RESTRICTED_SETTINGS allow
   ```

3. On the TV, open Settings › Accessibility and turn on **Bruce TV Home button**. It now stays on.

This changes Bruce TV only. To undo it, run the same `appops` line with `deny` instead of `allow`.

When you are done, turn Wireless debugging off again on the TV.

After that, update Bruce TV from Control Center › **Updates**. Installing it again with Downloader or from a file may bring the block back; then do this once more.

## Updates

Control Center › **Updates** checks this repo's [releases](https://github.com/bruce-tv-launcher/BruceTV/releases), shows what's new, then downloads and installs. Home also checks every 6 hours and shows a "What's new" note once per version.

## Build from source

Needs JDK 17+, the Android SDK and Gradle 8.14. From PowerShell:

```powershell
.\build.ps1 -NoInstall             # build only
.\build.ps1 -Tv <ip:port>          # build, install, set as home, grant permissions
```

To publish a release (also what the TV updates from):

```powershell
.\release.ps1 -Version 4.10 -NotesFile release-notes\4.10.md
```

It bumps the version in `app/build.gradle`, builds, uploads a draft, and lets GitHub's robot make the public release from it (`.github/workflows/publish.yml`, which must be on `main`). Add `-Apk <file>` to publish a file that is already built. The app is always attached as `bruce-tv.apk`: the download links and the Downloader code need that name. Updates must be signed with the same key as the installed app (the debug keystore in `~/.android`), so keep it safe.

## Repo layout

| Path | What's there |
|---|---|
| `app/` | The launcher (plain Java, no libraries) |
| `install-tv.ps1` | One-command installer for the TV |
| `docs/` | The website (GitHub Pages) and its images |
| `release-notes/` | The "What's new" text shown on the TV |

## Credits

Bruce TV was made by [Martin Tenovski](https://github.com/martintenovski/BruceTV). Bruce TV is not affiliated with Google; Google TV is a trademark of Google LLC.
