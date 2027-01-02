<div align="center">

# Bootkit

**Android kernel flasher, A/B slot utility, and GitHub Actions companion.**

`com.dev.bootkit`

[![Release](https://img.shields.io/github/v/release/tekocheng/bootkit?style=flat-square&color=8A4712)](https://github.com/tekocheng/bootkit/releases)
[![Build APK](https://img.shields.io/github/actions/workflow/status/tekocheng/bootkit/build-android.yml?style=flat-square&label=build)](https://github.com/tekocheng/bootkit/actions/workflows/build-android.yml)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-8A4712?style=flat-square)](app/build.gradle.kts)
[![Kotlin + Compose](https://img.shields.io/badge/Stack-Kotlin%20%2B%20Compose%20M3-6B5B4B?style=flat-square)](app/build.gradle.kts)

</div>

Bootkit is a standalone Kotlin and Jetpack Compose Material 3 app split out from Kuro alongside Nagi and Hone. It has no Rust or NDK/C++ layers and uses no third-party HTTP or updater libraries. On Android 12+, it supports Material You dynamic colors with a Sumi-Kohaku (ink charcoal and burnished amber) fallback palette documented in [DESIGN.md](DESIGN.md), System/Light/Dark themes, and a minimalist kernel-chip adaptive icon with an Android 13+ monochrome layer.

---

## Access Matrix

| Feature | Standard (No Root) | Root (`su`) | GitHub PAT |
| :--- | :---: | :---: | :---: |
| Inspect local `.img` headers (`boot`, `vendor_boot`, `dtbo`, `vbmeta`) | Yes | Yes | - |
| Browse, filter, download, and SHA-256 verify public Releases | Yes | Yes | Optional |
| View public Actions runs, jobs, steps, and workflow schemas | Yes | Yes | Optional |
| In-app Stable/CI update checks and notifications | Yes | Yes | Optional |
| A/B slot status, `bootctl` slot switch, and reboot targets | - | Yes | - |
| Flash AnyKernel3 ZIPs, flash raw `.img` partitions, backup and restore | - | Yes | - |
| Dispatch, cancel, or rerun workflows; edit, publish, or delete releases | - | - | Required |

---

## Workspaces

Bootkit organizes its four tabs inside a swipeable `HorizontalPager` synced with a floating capsule bottom dock, with pull-to-refresh on Flash, Releases, and Actions plus stale-cooldown auto-refresh when returning to the app or switching tabs.

### Flash (Slots, Flasher, Backups)

Shows the active slot, kernel `uname`, detected ROM, root manager (`KernelSU`, `APatch`, `Magisk`, or `su`), SELinux mode, and A/B boot health (`bootable`, `successful`, next boot slot).

- AnyKernel3 ZIP flashing: checks ZIP integrity, entry count (max 4,096), uncompressed size (max 512 MiB), and non-ELF `META-INF/com/google/android/update-binary`; stages into `/data/adb/bootkit/tmp` with symlink checks and runs in `BOOTMODE=true`.
- Raw partition flashing: supports `boot`, `init_boot`, `vendor_boot`, `vendor_kernel_boot`, `recovery`, `dtbo`, `vbmeta`, and `vbmeta_system`. Rejects archives, ELF, media, Android Sparse images, and mismatched partition headers (`ANDROID!`, `VNDRBOOT`, `DTBO`/`FDT`, `AVB0`) before writing. Verifies staged SHA-256, writes with `dd`, zero-fills trailing partition bytes, flushes block buffers, and verifies SHA-256 read-back.
- Boot image inspector: parses `ANDROID!` (v0 to v4), `VNDRBOOT`, `AVB0` flags, `DTBO`/`FDT`, kernel compression, AVB footer (`AVBf`), `Linux version` banner, and scans for `SukiSU`, `KernelSU`, `SUSFS`, `Magisk`, and `APatch` markers.
- Backups and slots: dumps selected partitions to `/sdcard/<codename>-kernel-backup/` with size verification before commit, restores saved `.img` or `.zip` backups, switches the active A/B slot via `bootctl`, and reboots to System, Recovery, Bootloader, or Fastbootd.

### Releases

Browses releases from the configured repository (`tekocheng/kernel-builder` by default) without requiring a PAT.

- Auto-filters by detected ROM source (AOSPA, Bianca, Evolution X, PixelOS, LineageOS, crDroid, InfinityX, Lunaris, Bouquet, Melt) when matching releases exist, with live search across tags, `uname`, and asset names.
- Parses release audit markers and notes for `uname`, KMI status, SUSFS/NoMount badges, and per-asset SHA-256 hashes.
- Downloads assets with progress (512 MiB cap), discards mismatches when a SHA-256 hash is available, exports standalone downloads to `Downloads/Bootkit/`, and hands verified AnyKernel3 ZIPs straight into the flash confirmation dialog.
- Supports viewing and publishing draft releases, promoting pre-releases to stable (either via `promote-release.yml` to upload to Telegram or GitHub-only), editing release titles/captions (preserving hidden audit markers), and deleting assets, releases, or git tags when a PAT with `Contents: Read & write` is configured, while blocking protected internal tags.

### Actions

Splits recent workflow runs and repository workflows into a segmented switcher.

- Fetches active `.github/workflows/*.yml` definitions, parses `on.workflow_dispatch.inputs` (`string`, `boolean`, `choice`) in pure Kotlin, and renders them as Material 3 controls.
- Inspects run jobs and per-step outcomes, opens GitHub logs directly, and cancels or reruns jobs with a PAT (`Actions: Read & write`).
- Polls active runs every 20 seconds while open on the Actions tab, with optional `WorkManager` notifications (Foreground or 15-minute background checks plus chained 2-minute follow-ups while runs are active) and instant push via **Auto / Google FCM / UnifiedPush** through a Cloudflare Worker push relay.

### Settings & Security

- Stores the target `owner/repo` slug, theme and dynamic color preference, push service mode (`Auto`, `Google FCM`, `UnifiedPush`, `In-App`), workflow alert mode, and app update channel/alert mode.
- Encrypts the GitHub PAT and optional Push Relay secret locally using Android Keystore AES-256-GCM (256-bit key with randomized IV and AAD) with `android:allowBackup="false"`.
- Enforces HTTPS-only requests in `BootkitHttp`, rejects URLs with userinfo credentials, caps response sizes, and strips `Authorization`, `Proxy-Authorization`, and `Cookie` headers on cross-origin redirects.
- Cleans up `/data/adb/bootkit/tmp` (and empty parent staging directories) after every flash and clears picked document caches automatically.

---

## In-App Updater

Bootkit checks [`tekocheng/bootkit`](https://github.com/tekocheng/bootkit/releases) GitHub Releases over HTTPS on either the **Stable** or **CI** channel, manually or via optional launch / 6-hour `WorkManager` alerts.

- Restricts APK and checksum downloads to `https://github.com/tekocheng/bootkit/releases/download/` with path-traversal checks.
- Displays release notes directly inside the App Updates sheet and full version history under **Settings > Changelog**.
- Requires a matching 64-char SHA-256 entry from `SHA256SUMS.txt` (or `<apk>.sha256`) and verifies the downloaded APK before launching the Android package installer via `FileProvider`.
- Compatible with [Obtainium](https://github.com/ImranR98/Obtainium) tracking `https://github.com/tekocheng/bootkit`.

---

## Installation

1. Download the signed release APK from [GitHub Releases](https://github.com/tekocheng/bootkit/releases).
2. Install on Android 8.0+ (API 26 or newer).
3. Grant root access when prompted if you plan to inspect slots, back up partitions, or flash kernels.
4. Optionally add a fine-grained GitHub PAT in **Settings > Access token (PAT)** for dispatching workflows (`Actions: Read & write`) or deleting releases (`Contents: Read & write`).

---

## Building from Source

Requires JDK 17 and the Android SDK (`compileSdk 37`, `targetSdk 35`, `minSdk 26`).

```bash
# Run JVM unit tests and Android Lint
./gradlew testDebugUnitTest lintDebug

# Build a debug APK
./gradlew assembleDebug

# Build a minified release APK
./gradlew assembleRelease
```

To sign a release build locally, set all four signing environment variables (if none are set, `assembleRelease` falls back to the debug keystore):

```bash
export BOOTKIT_KEYSTORE_FILE=/path/to/release.p12
export BOOTKIT_KEYSTORE_PASSWORD=...
export BOOTKIT_KEY_ALIAS=...
export BOOTKIT_KEY_PASSWORD=...
```

CI builds run through [`tekocheng/android-ci@v1`](.github/workflows/build-android.yml) (`testDebugUnitTest`, `lintDebug`, `assembleRelease`) on `v*` tags or manual `workflow_dispatch`.

---

## Project Layout

```text
app/src/
├── main/
│   ├── java/com/dev/bootkit/
│   │   ├── data/
│   │   │   ├── flash/     # FlashEngine, RootShell
│   │   │   ├── model/     # Device, slot, release, workflow, and update models
│   │   │   ├── network/   # BootkitHttp (HTTPS + redirect auth strip), GitHubClient
│   │   │   ├── notify/    # WorkflowNotifier, WorkflowMonitorWorker, UpdateNotifier
│   │   │   ├── parser/    # ReleaseParser, WorkflowSchemaParser
│   │   │   └── storage/   # BootkitStore (prefs + Android Keystore AES-256-GCM vault)
│   │   └── ui/
│   │       ├── theme/     # Sumi-Kohaku palette, semantic colors, shape scale
│   │       └── *.kt       # BootkitViewModel, BootkitScreen, KitComponents, BootkitDialogs, 4 tabs
│   └── res/               # Adaptive/monochrome icons, FileProvider paths, themes
└── test/
    └── java/com/dev/bootkit/
        └── BootkitCoreTest.kt
```
