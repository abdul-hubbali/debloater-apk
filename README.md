# Debloater Android app (root / Shizuku)

An on-device Android port of this repo's debloater for **rooted** devices or devices using **Shizuku** (ADB-level privileges, no root required).

It follows the same safety model as the desktop tool:
- **Scan** installed packages (user 0) and detect protected roles (home/keyboard/dialer/SMS/browser/WebView).
- **Review-first** plan built from the bundled UAD-ng list (`assets/uad_lists.json`) plus built-in safety rules (never offers core/protected/unknown/unsafe packages).
- **Nothing changes until you confirm**. Pre-selects only the safest group (lock-screen ads / known ad feeds / safe store handling). "Everyday" apps are never pre-selected.
- **Undo is written before each change** (`sessions/<timestamp>/undo.json` + `rollback.sh`). Downloaded (Play Store) apps cannot be restored by undo (only reinstall).

## Privilege backends
- **Root (`su`)**: runs shell commands as root.
- **Shizuku**: runs the same `pm/cmd/appops/am/settings` commands with ADB privileges via Shizuku. Install and start [Shizuku](https://shizuku.rikka.app/), then tap "Request Shizuku" in the app.

> A normal (non-root, non-Shizuku) Android app cannot debloat other packages; that is why one of these backends is required.

## What it does (per package)
- Preinstalled bloat: `pm uninstall --user 0` (restorable via `cmd package install-existing`) when safe; on old Android or refusal falls back to `pm disable-user` / `pm hide` / background restriction, depending on version.
- Facebook/Meta preloads: **disabled** (not uninstalled). Pre-selected only if not installed by you.
- Second app stores (ColorOS/V-Appstore): disabled/muted (never uninstalled) so the OS doesn't break; Galaxy Store muted only when Samsung Pay is present.
- Unsafe/Expert handled per UAD-ng rating; Expert is disable-only. Unknown packages are never offered.
- Optional settings: turns off background Wi-Fi/BLE scanning when they are on (restorable).

## Build
This is a standard Gradle/Android Studio project (no compiled APK is committed here).

1. Open the `android/` folder in Android Studio (or use Gradle with an Android SDK installed).
2. Build: `./gradlew assembleDebug` (requires Android SDK + JDK 17).
3. Install the resulting `app/build/outputs/apk/debug/app-debug.apk` on your device.

Min SDK 26, target SDK 34. Dependencies: AndroidX + Material + Shizuku API.

## Notes / limits
- This is a source port of the desktop tool's logic; it was not compiled in this environment (no Android SDK here). If you hit a build issue, it should be minor (Shizuku API signature / Gradle plugin version) — adjust to your SDK.
- The UAD-ng list is bundled at `app/src/main/assets/uad_lists.json` (copy the latest from upstream for best coverage) and can be refreshed in-app.
- Debloating is never risk-free. Back up your data. The app blocks nothing by itself except protected/core packages, but you should review every item.
- "Undo last" replays the latest session's undo commands in reverse. Keep the session folder if you need manual recovery.
