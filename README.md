# Kaku (`com.dev.kaku`)

Standalone Android kernel flasher and GitHub Actions companion split out from Kuro, built alongside Nagi and Togi.

- **Stack:** 100% Kotlin + Jetpack Compose Material 3 (no Rust, no NDK/C++ JNI).
- **Theme & icon:** Material You dynamic color on Android 12+ with a *sumi-kohaku* (ink charcoal + burnished amber) fallback, System/Light/Dark mode, and an adaptive Japanese *enso* + **核** (*kaku*, kernel/core) icon with Android 13+ monochrome layer and `24dp` notification icon.
- **Slots & Flasher (Root):** inspects A/B slots (`_a` / `_b`), partition sizes, and `bootctl` health (`bootable` / `successful` / next boot); switches active slot with confirmation; flashes AnyKernel3 ZIPs and raw `.img` partitions (`boot`, `init_boot`, `vendor_boot`, `vendor_kernel_boot`, `recovery`, `dtbo`, `vbmeta`, `vbmeta_system`) with pure-Kotlin header checks, `/data/adb/kaku/tmp` staging, trailing zero-fill, and pre/post SHA-256 read-back verification; backs up and restores partitions; inspects boot/vendor_boot/dtbo/vbmeta headers; reboots to System, Recovery, Bootloader, or Fastbootd.
- **Releases:** browses `tekocheng/kernel-builder` releases without requiring a PAT, filters by ROM source and search query, downloads assets with progress, verifies SHA-256 against release notes, and hands verified AnyKernel3 ZIPs directly to the flasher.
- **Actions:** lists repository workflows, renders `on.workflow_dispatch.inputs` dynamically as Material 3 controls, dispatches runs, shows jobs, and cancels or reruns workflows using a GitHub PAT stored with Android Keystore AES-256-GCM encryption.
- **Network safety:** strict HTTPS with origin-aware redirect auth stripping (never forwards `Authorization` or `Cookie` across origins).
- **Build:** release APKs are R8-minified and signed via GitHub Actions secrets (`testDebugUnitTest lintDebug assembleRelease`); pushing a `v*` tag publishes the signed APK and `SHA256SUMS.txt` as a GitHub Release.
