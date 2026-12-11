<p align="center">
  <img src="icon.png" alt="Farside" width="140">
</p>
<h1  align="center">Farside</h1>

<p  align="center">
  <a href="./README.md">中文</a> · <a href="https://github.com/chuan2033/Farside">Project</a>
</p>

<p  align="center">
 A rear-screen enhancement module for the Xiaomi 17 Pro series, built on Modern Xposed (LSPosed).<br>
 Rear-screen widgets, live lyrics, screen recording and app casting, plus the 18 Pro Max rear-screen personalization and app cards.
</p>

<p  align="center">
  <a href="https://github.com/chuan2033/Farside/releases"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/chuan2033/Farside?display_name=release"></a>
 <a href="https://github.com/chuan2033/Farside/stargazers"><img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/chuan2033/Farside?style=flat"></a>
 <a href="https://github.com/chuan2033/Farside/issues"><img alt="GitHub Issues" src="https://img.shields.io/github/issues/chuan2033/Farside"></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Android-16%2B-3DDC84?logo=android&logoColor=white" alt="Android"></a>
 <a href="https://github.com/LSPosed/LSPosed"><img src="https://img.shields.io/badge/Framework-LSPosed%20%2F%20Xposed-5C6BC0" alt="Framework"></a>
</p>

## Features and defaults

**Screen on and off**

| Feature | Default | Behavior |
| --- | --- | --- |
| Rear screen sleep timer | System default | Sleep after 1 / 3 / 5 / 10 / 30 minutes or stay always on; rear screen only, front-screen timeout unchanged |
| Keep rear screen always on while gaming | Off | The system turns the rear screen off in landscape games; keeps it always on when enabled. Increases power use and heat |
| Rear screen schedule | Off | Keeps the rear screen off (black) or dozing in a daily window, ignoring notifications and double taps, and restores it afterwards |
| Block double-tap wake / sleep per app | Off, empty lists | Double tap does not wake the rear screen while a listed app is in front on the main screen, and does not put it to sleep while a listed app runs on the rear screen |

**Rear wallpaper**

| Feature | Default | Behavior |
| --- | --- | --- |
| Disable long-press wallpaper editing | On | Prevents entering the rear-screen editor |
| Timed rear-screen wallpaper rotation | Off | Every 1, 5 or 15 minutes or a custom interval, in order or at random; counts while the rear screen is visible |
| Remove wallpaper limit | On | Removes Theme Manager's 15-wallpaper limit |
| Fix wallpaper application | Off | Repairs resource access and application state |
| Video wallpapers | Off | Resume playback after the screen turns on; lift limits (no trimming to 6 seconds, no downscaling to 30 fps 1080p); keep audio, following media volume |

**Rear content**

| Feature | Default | Behavior |
| --- | --- | --- |
| Farside music card | On | Takes over the stock rear music card: blurred cover background, flowing colors taken from the cover, word-by-word lyrics with translations; tap the cover for cover mode, drag the progress bar to seek, long-press the lyrics and drag to browse |
| Rear live lyrics | Off | Lyrics come from SuperLyric; optionally keep showing them while the rear screen dozes |
| Rear music widget allowlist | Built-in list | Adds apps that may show the rear music card |
| Rear widgets | None | Swipe down from the top of the rear screen; placed clear of the camera, up to 6 |
| Rear live notifications | — | Checks whether Rear Screen Center supports live notifications and posts a two-minute demo |
| Remove app-card limit | On | Removes the rear app-card count limit |
| Disable rear-screen protection prompt | Off | Blocks the prompt asking users to turn off the front screen first |
| Face enrollment compatibility | Off | Turn on when AI Companion asks you to enroll a face |

**Rear apps**

| Feature | Default | Behavior |
| --- | --- | --- |
| Rear desktop | — | Tap the Farside card on the rear screen to open the quick panel, tap an app to launch it on the rear screen, long-press to pin (up to 8). Unlock the main screen first |
| Cast apps to the rear screen | — | The "Cast to rear" Control Center tile or the quick panel's cast card moves the current app between the main and rear screens |
| Rear density | 280 dpi | Unchanged / 320 / 280 / 240 / 220 / 200 dpi; lower values give wider layouts, restored when the app leaves the rear screen |
| Apply rear density to cast apps | On | Apps cast to the rear screen also use the rear density, restored when pulled back |
| Restore stock rear density | Button | Closes or moves back the apps open on the rear screen, clears any custom rear density (including values set with `wm density`) and restarts the rear screen center |
| Keep rear apps clear of the camera | Off | Full-screen videos, games and other apps no longer extend under the camera; usable width becomes narrower. Reboot once after updating the module |
| Rear screen recording | — | Requires root, can pause, saves to `Movies/Farside` |

When the rear screen sleeps on timeout, apps opened from the rear desktop or cast to the rear screen are kept; they return to the rear screen when it turns on again and the phone is unlocked.

**Battery and more**

| Feature | Default | Behavior |
| --- | --- | --- |
| Rear-screen battery ring | Off | Shows battery level around the camera contour in 1% steps; separate colors for normal, charging and low battery; adjustable percentage text, line size and width, charging sweep and low-battery threshold |
| Follow the cover color while playing music | On | The battery ring uses the song cover color during playback; charging and low battery keep their own colors |
| 18 Pro features | On | AI rear-screen entries, device and download adaptation, app-card unlocking, Personal Assistant store adaptation and AI app-card index synchronization |
| Module entry | Rear screen settings | Shows the entry on Theme Manager's rear-screen settings page, or at the top / middle / bottom of the system Settings home page; can be turned off |
| Configuration backup / restore | — | Exports every setting to `Farside-config.json` in the storage root and reads it back |
| Check for updates | On | Shows release notes when a new version is available, downloads it inside the app, and hands it to the system installer when you tap Install |

Starting with the OS4.0.10.0 beta, the Xiaomi 17 Pro Max ships the 18 Pro rear-screen features itself. When Farside detects this, "18 Pro features" and "Face enrollment compatibility" are greyed out and the system handles them; on older systems the module enables them as before.

Appearance settings include system/light/dark themes, dynamic colors, standard or floating navigation, and liquid glass. Floating navigation and liquid glass default off; bottom-bar blur and launch-time update checks default on.

Changing "18 Pro features" requests a force-stop of Rear Screen Center, Theme Manager and Personal Assistant; reopening them refreshes their capabilities. When off, hosts use their original entry and capability checks. Downloaded and applied content and add-on resources remain. Long press and count limits still follow their own switches. Disable the add-on in KSU/Magisk and reboot to remove its resource mounts.

The battery ring is calibrated for the 976 x 596 popsicle rear display. It starts at the bottom center and passes the right, top and left centers before closing at 100%. Colors come from SystemUI battery resources when available. The battery progress line is drawn over the existing wallpaper. Changing the switch refreshes Rear Screen Center. The drawing layer is released when leaving the rear launcher, and transitions stop while its window is hidden.

The Functions tab shows the number of enabled functions by default and hides the badge when all functions are off. Hide it through Settings → Appearance → Show enabled function count. All three navigation styles support the badge.

Open the quick panel through the stock Farside card; swipe up from its bottom to close it. Its three switches control long press, wallpaper limits and app-card limits; failed writes roll back. Offline changes in the module app remain pending until the LSPosed service reconnects. Pending does not mean applied in the host.

## Requirements and installation

- Minimum Android API 36 and an LSPosed / compatible framework supporting Modern Xposed. Module metadata declares minimum API 101 and target API 102; the code depends on API 102.
- Historical device tests used Xiaomi 17 Pro Max (popsicle / 2509FPN0BC), Android 17 / API 37, HyperOS 4, and a 976 × 596 rear display. These results do not establish full compatibility across devices or firmware.
- Hooks depend on host classes and method signatures; recheck after system or host updates.
- Theme Manager includes AI rear-screen resource and face-enrollment-count compatibility paths. Failed face queries return unknown. The complete pet-wallpaper application flow still needs device validation.

Install the APK, enable the module in your framework, select all five scopes below, then reboot to load all hooks:

| Scope | Purpose |
| --- | --- |
| `system` | Protection prompt, per-app double-tap wake / sleep interception, rear-screen sleep timer, gaming keep-on, scheduled off, rear desktop and casting, rear density, camera avoidance |
| `com.xiaomi.subscreencenter` | Long press, timed wallpaper rotation, video wallpaper resume and audio, app cards and quick panel, widgets, music card and lyrics, battery ring, confirmed wallpaper-selection sync |
| `com.android.thememanager` | Wallpaper limits/application, rear-screen settings entry, video wallpaper import limits and audio, AI rear screen and face-count compatibility |
| `com.miui.personalassistant` | Rear-screen app-card store request adaptation |
| `com.android.settings` | Farside entry on the system Settings home page; the app requests this scope when you choose a Settings position for the module entry |

“Activated” means the module service is connected; it does not confirm every hook works. Settings take effect when hooks next read them. Some wallpaper/app-card switches also request stopping affected hosts, requiring root and reopening the app. APK updates require reloading affected hosts; system-hook updates require a device reboot. “Restart scopes” lists System, Rear Screen, Theme Store and Personal Assistant. Selecting “System” and pressing “Confirm” runs a root device reboot. Including app scopes still sends only one reboot command. Selecting only apps stops those apps; automatic refreshes from ordinary setting switches never reboot the phone.

A warning about `vendor.display.builtin_presentation=0` indicates that rear-display hiding / anti-screen-sharing modules may interfere with rear-screen screenshots or custom wallpapers.

## Feedback

Immediately after reproduction, open Home → Logs and generate a ZIP before reapplying wallpapers or restarting hosts. Closing the progress card does not cancel the task. Share manually when ready; failures can be retried and nothing is sent automatically.

Schema 7 includes device/host versions, settings, hook status, filtered logs, system diagnostics, resource paths and metadata, editConfig text, and Theme Manager's `rearScreen.db` with WAL/SHM copies. It also includes both AI app-card indexes with an ID comparison, local/remote/pending preference snapshots, appearance settings, and persistent events for panel lifecycle and preference synchronization. The AI database contributes schema information only. Wallpaper image/video bytes are not copied. Archives may contain app selections and other private information; inspect them before sharing.

Complete collection requires root and a `su -M` implementation. Reports record permission failures, timeouts and missing files; a generated ZIP does not guarantee complete collection. Submit reproduction steps, expected/actual behavior, versions and relevant screenshots through [Issues](https://github.com/chuan2033/Farside/issues), attaching a reviewed archive when needed.

## Build

Use JDK 21, Android SDK 37 and Build Tools 37.0.0. The wrapper pins Gradle 9.6.0; [app/build.gradle](app/build.gradle) is the version authority. Configure `JAVA_HOME` and `sdk.dir` in ignored `local.properties`, then run:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline --console=plain
.\gradlew.bat :app:assembleRelease --offline --console=plain
```

On Linux / macOS use `./gradlew` instead of `.\gradlew.bat` with the same arguments.

Without cached dependencies or the wrapper distribution, remove `--offline` and prepare dependencies online. Debug output: `app/build/outputs/apk/debug/app-debug.apk`.

Release enables R8 and resource shrinking. Signed output is `app/build/outputs/apk/release/app-release.apk`; without signing it is `app-release-unsigned.apk`. Signing reads `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD` and optional `RELEASE_KEY_ALIAS` (default: `hyperbackscreen`) from `local.properties` or matching environment variables. Relative key paths resolve from `app/`; absent an explicit path, the build checks `app/release-key.jks`. An explicitly configured key with incomplete settings fails the build. Available signing credentials also sign Debug without enabling minification; otherwise Debug uses its default certificate. Updating an installed app requires the same signing certificate.

Announcements, update checks and version history come from an Aegis backend configured in `aegis.properties` at the repository root (not committed; copy `aegis.properties.example` and fill in `baseUrl` and `appKey`). Without that file these features are disabled and Release builds fail.

After a successful build, validate hook behavior on the target device and host versions.

## Repository layout

```
app/                         LSPosed module (app + hooks in one APK)
  src/main/java/hook/HyperBackscreen/
    app/                     Application: binds the Xposed service, reconciles preferences
    bridge/                  Preference bridge (app ↔ scopes), providers, diagnostic log
    common/                  Constants and pure logic shared by app and hooks
    model/                   Preference value types (sleep timer, wallpaper rotation, schedule)
    hook/                    Hook entry ModuleMain (dispatch only)
      system/                system_server: sleep timer, double-tap wake, schedule, gaming keep-on, rear desktop and casting, rear density, camera avoidance
      subscreen/             Rear Screen Center: long press, app-card limit, panel entry, rotation, video wallpaper, widgets, lyric and music card hook points
      appindex/              appInfo.json app-card index I/O, cross-process lock, module card
      theme/                 Theme Manager: download/device adaptation, settings entry, apply repair, video import limits and audio
      assistant/             Personal Assistant: rear-screen app-card store
      settings/              System Settings: Farside entry on the home page
      target/                DexKit structural lookup (obfuscated names change per host build)
      util/                  Reflection and file helpers
    panel/                   Quick panel injected into Rear Screen Center (native views)
    batteryring/             Rear battery ring: geometry, layout, colors and injected view
    lyric/                   Rear live lyrics: SuperLyric subscription (3.x / 4.x) and music card artist line
    rearmusic/               Farside music card: background, lyric layout and animation, touch
    tile/                    Control Center tile (cast to rear)
    ui/                      Module app Compose UI, one package per page, including announcements and in-app updates
  src/debug/                 Debug-only host probe
  src/test/                  Unit tests mirroring the main packages
libs/aegis-sdk/              Aegis client SDK (announcements, update checks, version history)
ksu-module/                  Rear-screen add-on resource module (KernelSU / Magisk)
  packaging/                 Module scripts and WebUI
  tools/                     Build, validation and device diagnostic scripts
```

## Add-on resource module

`ksu-module/` is the companion KernelSU / Magisk module that syncs 18 Pro Max rear-screen personalization and app-card resources to the device. Resources are extracted from a ROM at build time; the repository only keeps scripts. Folders containing Xiaomi files (`analysis/`, `archive/`, `out/*.zip`) stay local, and the packaged zip ships as a Release attachment. See [ksu-module/README.md](ksu-module/README.md) for building and validation. Systems that ship the 18 Pro rear-screen features (17 Pro Max from the OS4.0.10.0 beta) provide these resources themselves and do not need the add-on.

## License and acknowledgements

[GPL-3.0](LICENSE). This module changes system and host behavior; compatibility can vary by firmware.

The table below lists major sources. The app's Open Source Licenses page groups runtime dependencies and adapted sources, including Kotlin / kotlinx, JetBrains Compose, Material Color Utilities, Poko, annotation libraries, Guava and libxposed service interfaces. The catalog is maintained in [LicensePage.kt](app/src/main/java/hook/HyperBackscreen/ui/about/LicensePage.kt).

| Project | License | Use |
| --- | --- | --- |
| [Miuix](https://github.com/compose-miuix-ui/miuix) | Apache-2.0 | Compose UI, navigation and blur |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Apache-2.0 | Activity, Compose and lifecycle |
| [Modern Xposed](https://central.sonatype.com/artifact/io.github.libxposed/api/102.0.0) | Apache-2.0 | Hook API |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) | Apache-2.0 | Source for local glass effects |
| [KernelSU](https://github.com/tiann/KernelSU) | GPL-3.0 | Floating navigation reference |
