# DSU Multi Loader

[![Release](https://img.shields.io/badge/Version-2.1.1-00E5FF?style=for-the-badge)](https://github.com/alleciashakilaazzahra-ui/DSU-Multi-Loader/releases)
[![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030%2B)-22C55E?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/topic/dsu)
[![License](https://img.shields.io/badge/License-Apache%202.0-7C4DFF?style=for-the-badge)](LICENSE)

**DSU Multi Loader** is a modern, all-in-one Android application for loading and booting **Dynamic System Updates (DSU)** OS images (`.zip` / `.img`) directly from your phone — **no PC, no Root, and no separate Shizuku app required**.

Created by **[DigiPandai](https://digipandai.com)**.

---

## Screenshots

<p align="center">
  <img src="screenshots/os_vault.png" width="270" alt="OS Vault Screen" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="screenshots/wireless_debug.png" width="270" alt="Wireless Debugging Screen" />
</p>

---

## Key Features

- **Built-in Wireless Debugging (1 APK, Zero External Dependencies)**
  - Pair once using the **Notification Inline Reply** workflow (powered by `libadb-android` + Android `NsdManager` mDNS port auto-detection) without leaving Developer Options.
  - Automatic fallback support for **Shizuku** and **Root** if already present.
- **Clean 3-Tab Material 3 Interface**
  - **OS Vault** — Manage your `.zip` / `.img` OS images, scan `/Download`, start installed DSU slots in 1 tap, or uninstall cleanly.
  - **Wireless** — Dedicated Wireless Debugging setup with 1-tap Notification Pairing, Auto-Connect, and optional manual port/code entry.
  - **Credit** — Open-source attributions & project info.
- **Smart Host-Aware Storage Slider (`8G • 16G • 32G • 64G • 128G`)**
  - Automatically calculates available Host OS storage (`Host Free - System Image - 4 GB safety buffer`) and locks tiers that exceed safe capacity.
- **Data Safety First**
  - **Never auto-reboots** when installation finishes (`KEY_ENABLE_WHEN_COMPLETED=false`) so unsaved work and chats stay safe.
  - Automatically hides the **Install** button once an OS is installed to prevent accidental overwrites.
  - **Reboot confirmation dialog** before restarting into DSU.
  - **Device PIN / Pattern / Fingerprint verification** (`KeyguardManager`) required before uninstalling an active DSU slot (`gsi_tool wipe`).
- **Auto-Localized Global UI**
  - Automatically follows your device language (**English** default, **Bahasa Indonesia** included).
- **100% Anti-Brick Auto-Fallback**
  - Uses Android's official Dynamic System Updates (`gsid`). Restarting your phone always returns safely to your Host OS without modifying your `boot` or `system` partitions.

---

## Quick Start (3 Steps)

1. **Pair Built-in Wireless ADB**
   - Open the **Wireless** tab → tap **Pair via Notification (Auto)**.
   - Enable **Wireless Debugging** in Developer Options → tap **Pair device with pairing code**.
   - Without closing the screen, pull down the notification and enter the 6-digit pairing code.
2. **Load Your OS Image**
   - Go to **OS Vault** → tap **Scan /Download** or **Load ZIP / IMG** and select your GSI/DSU `.zip` or `.img`.
3. **Configure & Install**
   - Tap the OS name → choose your **Userdata Partition Size** (`8G–128G`) → tap **Install OS to DSU** and confirm your device PIN.
   - Wait until the status card turns green (**Ready**), then tap **Start / Reboot to DSU** whenever you are ready!

---

## Requirements

- Android **11 or higher** (API 30+) with Dynamic Partitions / DSU support
- Unlocked bootloader (standard Android DSU requirement on most devices)
- Developer Options & **Wireless Debugging** enabled (or Shizuku / Root)

---

## Building from Source

```bash
# Requires JDK 17 & Android SDK (compileSdk 35)
./gradlew assembleRelease
```

The signed release APK will be generated at `app/build/outputs/apk/release/app-release.apk`.

---

## Open-Source Technologies

- [libadb-android](https://github.com/MuntashirAkon/libadb-android) — Native Android Wireless ADB TLS pairing & shell client
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API) — Optional privileged IPC fallback
- [Conscrypt](https://github.com/google/conscrypt) — TLSv1.3 provider for Wireless ADB
- [Jetpack Compose & Material 3](https://developer.android.com/compose) — Modern declarative Android UI

---

## License

Licensed under the [Apache License 2.0](LICENSE).
Developed by **[digipandai.com](https://digipandai.com)**.
