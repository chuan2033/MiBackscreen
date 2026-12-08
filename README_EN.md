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

| Feature | Default | Behavior |
| --- | --- | --- |
| Rear-screen battery ring | Off | Shows battery level around the Xiaomi 17 Pro Max camera contour in 1% steps; green while charging, red below 20% when not charging, otherwise white |
| 18 Pro features | On | Controls AI rear-screen entries, 18 Pro device and download request parameters, rear-screen app-card unlocking, Personal Assistant store adaptation and AI app-card index synchronization |
| Disable long-press wallpaper editing | On | Prevents entering the rear-screen editor |
| Timed rear-screen wallpaper rotation | Off | Cycles through the list every 1, 5 or 15 minutes; counts down while AOD is visible, pauses while Smart Display hides the rear screen, and switches once when an overdue screen becomes visible |
| Remove wallpaper limit | On | Removes Theme Manager's 15-wallpaper limit |
| Rear-screen app cards / remove card limit | On / On | Adds Farside to the stock swipe-up list; tap it to open the quick panel |
| Fix wallpaper application | Off | Repairs resource access and application state; confirmed selection and cancelled edits remain distinct |
| Disable rear-screen protection prompt | Off | Blocks the prompt asking users to turn off the front screen first |
| Disable double-tap wake per app | Off, empty list | Open the app picker from Features; disabling retains the list and matching uses current front-screen activities |
| Rear screen sleep timer | System default | Sleep after 1 / 3 / 5 / 10 / 30 minutes or stay always on; rear screen only, front-screen timeout unchanged |
| Keep rear screen always on while gaming | Off | The system turns the rear screen off in landscape games; keeps it always on when enabled. Increases power use and heat |
| Rear screen schedule | Off | Keeps the rear screen off (black) or dozing in a daily window, ignoring notifications and double taps, and restores it afterwards |
| Configuration backup / restore | — | Exports every switch, color, position and level to `Farside-config.json` in the storage root; reads it back for migration or replication |
| Face enrollment compatibility | Off | Turn on when AI Companion asks you to enroll a face; independent of the wallpaper fix above |
| Theme Manager module entry | On | Adds an entry to the rear-screen settings page |

Appearance settings include system/light/dark themes, dynamic colors, standard or floating navigation, and liquid glass. Floating navigation and liquid glass default off; bottom-bar blur and launch-time update checks default on.

Functions includes an "18 Pro features" switch. Changing it requests a force-stop of Rear Screen Center, Theme Manager and Personal Assistant; reopening them refreshes their capabilities. When off, hosts use their original entry and capability checks. Downloaded and applied content and add-on resources remain. Long press and count limits still follow their own switches. Disable the add-on in KSU/Magisk and reboot to remove its resource mounts.

The battery ring is calibrated for the 976 x 596 popsicle rear display. It starts at the bottom center and passes the right, top and left centers before closing at 100%. Colors come from SystemUI battery resources when available. The battery progress line is drawn over the existing wallpaper. Changing the switch refreshes Rear Screen Center. The drawing layer is released when leaving the rear launcher, and transitions stop while its window is hidden.

The Functions tab shows an enabled-function count (1–12) by default and hides the badge when all functions are off. Each function switch counts once, including the battery ring, timed wallpaper rotation, the rear-screen sleep timer (and schedule), face enrollment compatibility, the gaming keep-on switch, 18 Pro features and the double-tap wake master switch in the app picker; selected apps do not add to the count. Hide it through Settings → Appearance → Show enabled function count. All three navigation styles support the badge.

Open the quick panel through the stock Farside card; swipe up from its bottom to close it. Its three switches control long press, wallpaper limits and app-card limits; failed writes roll back. Offline changes in the module app remain pending until the LSPosed service reconnects. Pending does not mean applied in the host.

## Requirements and installation

- Minimum Android API 36 and an LSPosed / compatible framework supporting Modern Xposed. Module metadata declares minimum API 101 and target API 102; the code depends on API 102.
- Historical device tests used Xiaomi 17 Pro Max (popsicle / 2509FPN0BC), Android 17 / API 37, HyperOS 4, and a 976 × 596 rear display. These results do not establish full compatibility across devices or firmware.
- Hooks depend on host classes and method signatures; recheck after system or host updates.
- Theme Manager includes AI rear-screen resource and face-enrollment-count compatibility paths. Failed face queries return unknown. The complete pet-wallpaper application flow still needs device validation.

Install the APK, enable the module in your framework, select all four scopes below, then reboot to load all hooks:

| Scope | Purpose |
| --- | --- |
| `system` | Protection prompt, per-app double-tap wake interception, rear-screen sleep timer, gaming keep-on and scheduled off |
| `com.xiaomi.subscreencenter` | Long press, timed wallpaper rotation, app cards, quick panel and confirmed wallpaper-selection sync |
| `com.android.thememanager` | Wallpaper limits/application, settings entry, AI rear screen and face-count compatibility |
| `com.miui.personalassistant` | Rear-screen app-card store request adaptation |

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
      system/                system_server: sleep timer, double-tap wake, schedule, gaming keep-on
      subscreen/             Rear Screen Center: long press, app-card limit, panel entry, rotation
      appindex/              appInfo.json app-card index I/O, cross-process lock, module card
      theme/                 Theme Manager: download/device adaptation, settings entry, apply repair
      assistant/             Personal Assistant: rear-screen app-card store
      target/                DexKit structural lookup (obfuscated names change per host build)
      util/                  Reflection and file helpers
    panel/                   Quick panel injected into Rear Screen Center (native views)
    batteryring/             Rear battery ring: geometry, layout, colors and injected view
    ui/                      Module app Compose UI, one package per page
  src/debug/                 Debug-only host probe
  src/test/                  Unit tests mirroring the main packages
ksu-module/                  Rear-screen add-on resource module (KernelSU / Magisk)
  packaging/                 Module scripts and WebUI
  tools/                     Build, validation and device diagnostic scripts
```

## Add-on resource module

`ksu-module/` is the companion KernelSU / Magisk module that syncs 18 Pro Max rear-screen personalization and app-card resources to the device. Resources are extracted from a ROM at build time; the repository only keeps scripts. Folders containing Xiaomi files (`analysis/`, `archive/`, `out/*.zip`) stay local, and the packaged zip ships as a Release attachment. See [ksu-module/README.md](ksu-module/README.md) for building and validation.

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
