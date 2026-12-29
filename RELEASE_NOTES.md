# Lollipop Native 1.0.0

This release brings an ARM64 Android launcher, a dual-screen interface and a bundled Vulkan driver to the AYN Thor. The upper screen handles setup and gameplay. The lower screen carries the map, health and gauge display, quick controls and optional FPS counters.

**Read before installing.** The APK requires a matching, locally built `liblollipop.so` and files from a supported Xbox 360 disc you own. You can import the ISO on the handheld after preparing the native module on Windows. A card with the older module needs an update too. Export a save backup before changing an installation.

## What changed

- The launcher uses a new spiral icon, wordmark, adaptive and monochrome assets, and consistent controller and touch navigation. **Add to Cocoon** requests a Play shortcut when Cocoon is the Home app.
- The lower screen has a quieter map, separate original and generated counts, and an FPS toggle. Frame settings are accessible in play.
- Local saves, temporary sessions, file and Xendroid import, ZIP and SAV export, backup restoration and interrupted-import recovery share one interface.
- The fresh graphics profile targets 720p at 30 game FPS plus one generated intermediate per frame interval when eligible. Native 60 and 540p remain selectable. Valid existing settings can override defaults.

## MubEmu Turnip 360

Lollipop Native includes a custom Vulkan driver based on **Mesa Turnip 26.3.3** for Adreno GPUs. It targets the frequent material changes, animated geometry and short bursts of drawing commands common in Xbox 360 games. The driver reuses pipeline data, groups texture updates and keeps small command lists in preallocated memory.

On the AYN Thor, choose **Drivers → Automatic** to use the bundled driver. Select **Drivers → System** to switch back. The choice applies only to Lollipop Native and leaves Android’s system driver untouched.

## Startup tips

If you change the in-game rate and motion still follows the previous limit, relaunch the game to apply the new timing settings.

## Files

| File | Purpose |
| --- | --- |
| `Lollipop-Native-1.0.0-arm64.apk` | Signed application, runtime and built-in driver. The game module stays separate. |
| `Lollipop-Native-1.0.0-Source.zip` | Permitted source, build tools, SDK patches, UI fixtures and documentation |
| `Lollipop-Native-1.0.0-Dependencies.zip` | Companion open component sources and notices |
| `MubEmu-Turnip-360.zip` | Standalone app-local driver for hosts supporting this format |
| `MubEmu-Turnip-360-Source.zip` | Mesa source, driver changes, build recipe and static inspection |
| `Lollipop-Native-Branding.zip` | Original vector and raster artwork, fonts, notices and adaptive resources |
| `SHA256SUMS.txt` | File checksums, excluding the manifest itself |

APK SHA-256 is `5057ae348477c742b47f92b97a7ec2f76b0a5813e03acea805be678f71587724`.

See [setup and controls](README.md), [full changes](CHANGELOG.md), [source and credits](THIRD_PARTY_NOTICES.md) and [build instructions](BUILDING.md).
