<p align="center"><img src="UI-previews/github-logo.png" width="470" alt="Lollipop Native"></p>

# Lollipop Native 1.0.0

**An unofficial ARM64 Android port of Lollipop Chainsaw for Xbox 360, designed around the two screens of the AYN Thor.**

The Xbox 360 game’s PowerPC code is statically recompiled to C++ and built into a local ARM64 module. The launcher installs game data on microSD. The lower screen keeps the map and frame controls within reach.

**Bring your own game.** First-time setup needs both a supported disc image and a matching ARM64 module built on a Windows PC. The APK imports disc data. It cannot compile the game from an ISO by itself. Game files, the compiled game module, saves and the proprietary frame-generation resource are excluded from this distribution.

<p><img src="UI-previews/main.png" width="49%" alt="Main menu with Play game selected"> <img src="UI-previews/frames.png" width="49%" alt="Frame generation options"></p>

*These are Android interface previews rendered with synthetic data. Status indicators and FPS values in the previews are illustrative.*

## Downloads

**[Signed Android APK](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/Lollipop-Native-1.0.0-arm64.apk)** · [Application source](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/Lollipop-Native-1.0.0-Source.zip) · [Dependency sources](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/Lollipop-Native-1.0.0-Dependencies.zip) · [SHA-256 checksums](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/SHA256SUMS.txt)

**First installation requires a Windows PC.** Follow [the build guide](BUILDING.md) to prepare your own game module. The signed APK checks its size and SHA-256. If your module differs from the [reference build](BUILDING.md#integrity-and-private-inputs), build and sign your own matching APK. Keep your signing key for future updates.

Developers can clone this branch or extract the named **Application source** ZIP, then extract **Dependency sources** inside the project root. Use these named files for the build. GitHub’s automatically generated tag archives predate the source upload.

[Standalone MubEmu Turnip 360](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/MubEmu-Turnip-360.zip) · [Driver source](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/MubEmu-Turnip-360-Source.zip) · [Brand artwork](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/Lollipop-Native-Branding.zip)

The APK already includes the driver. The standalone ZIP is for building the APK or using the driver in another compatible host.

## Release status

| Item | 1.0.0 |
| --- | --- |
| Platform | ARM64 Android 12 or later, Vulkan, removable microSD |
| Main hardware target | AYN Thor with Adreno 740 |
| Game code | 51,102 local entries and 283 imported services mapped in the reviewed executable |
| Graphics | 1280 × 720 by default, optional 960 × 540 |
| Presentation | 30 game FPS with optional 2× generation targeting 60 submissions per second. Native 30 and native 60 are also available. |
| Still unverified | Gameplay, actual FPS, picture quality, input latency, thermals, driver compatibility and shortcut pinning on hardware |

The mapping count measures entries in the static build. It does not establish a percentage of game completion or compatibility. See the [release notes](RELEASE_NOTES.md) and [technical report](ENGINEERING_VERIFICATION.md).

## Install or update

1. **Back up existing progress** in **Saves → Export backup**. Keep the ZIP outside the app folder. Removing the app can delete its private data and files on the card.
2. **Prepare the matching pair.** Existing installations need the updated module for this APK. For a new build, follow [Building on Windows](BUILDING.md) with your own compatible USA or Europe Xbox 360 disc image. The launcher checks the executable and module digests. A different local build may need its own APK and signing identity.
3. **Install the APK** and place the matching module on microSD at `Android/data/io.candy.fableport/files/LollipopNative/arm64/liblollipop.so`. Use the card’s app-specific folder. A general ROMs directory can hold the installer but is not the game directory.
4. **Choose Set up game** and select the supported ISO. Keep the card inserted. If setup pauses, select the same file to resume. An existing verified installation can go straight to **Play game**.
5. For optional 2× interpolation, place a supported `Lossless.dll` from your own [Lossless Scaling](https://store.steampowered.com/app/993090/Lossless_Scaling/) installation beside `liblollipop.so`. Missing or incompatible data leaves native presentation available.

The APK uses `io.candy.fableport` to preserve updates. Installing a self-signed APK over another signer will fail. Export progress before changing installation identity.

## Controls and Cocoon

Use the D-pad or left stick to navigate, **A** to select and **B** to go back. In game, open the frame panel using the lower-screen shortcut or Back if the handheld passes it through. Some firmware reserves shortcut keys.

With [Cocoon configured as Home](https://cocoon-shell.com/news/cocoon-2-1-beta/), choose **Add to Cocoon** on the main menu. Confirm the pin request if shown. If direct pinning is unavailable, check Cocoon’s Android shortcuts list. The Play shortcut still checks game files and driver recovery. It does not change your default launcher.

<p><img src="UI-previews/active-1240x1080.png" width="43%" alt="Lower-screen map with sample contacts and status"> <img src="UI-previews/scene-menu-1240x1080.png" width="43%" alt="Lower display in the launcher"></p>

## Graphics and frame timing

- The fresh profile uses standard anti-aliasing and character detail, film grain and depth of field off, and both the lower display and FPS readout on. Existing valid choices take precedence. **Settings → Reset graphics and frames** restores the release profile.
- **Frame generation** starts at 30 + LSFG 2× with synced pacing, 25 ms lead, 100% flow, Quality motion, Normal history and trail guard. Generated intermediates do not advance game simulation. The counters measure accepted submissions, not physical scanout. Use native 30 or 60 if fast turns produce trails.

## MubEmu Turnip 360

Lollipop Native includes a custom Vulkan driver based on **Mesa Turnip 26.3.3** for Adreno GPUs. It targets the frequent material changes, animated geometry and short bursts of drawing commands common in Xbox 360 games. The driver reuses pipeline data, groups texture updates and keeps small command lists in preallocated memory.

On the AYN Thor, choose **Drivers → Automatic** to use the bundled driver. Select **Drivers → System** to switch back. The choice applies only to Lollipop Native and leaves Android’s system driver untouched.

[Driver setup and recovery](MUBEMU_TURNIP_360.md) · [Driver architecture](DRIVER_ARCHITECTURE.md)

## Saves

**Local save** keeps progress on the device. **Temporary session** leaves the local slot untouched. Import a single `AshGame.sav`, a ZIP with one matching save, or an accessible exported Xendroid folder. The microSD fallback reads `LollipopNative/saves/Xendroid.zip`. Android may hide another app’s private directory, so export a copy first. Check the proposed replacement before confirming. Use **Restore previous save** to undo an import, or **Resume import** and **Discard import** after an interruption.

## Credits and development

| Project | How it contributed |
| --- | --- |
| [kxrxh’s Lollipop Chainsaw recompilation](https://github.com/kxrxh/lollipop-chainsaw-recomp) | Title integration and timing work |
| [FableDroid](https://github.com/hardsilinder/FableDroid) and [its Android patch](https://github.com/hardsilinder/FableDroid/blob/c10d5f4bb466e25b90b4f957496bf2c35a1eeebe/thirdparty/rexglue-sdk-android.patch) | Android port architecture and SDK integration |
| [ReXGlue](https://github.com/rexglue/rexglue-sdk) and [Himdo’s SDK fork](https://github.com/himdo/rexglue-sdk/tree/cc5f03dd0488720a0f277412d7c36b63964d5b18) | PowerPC recompilation, ARM64 support and runtime |
| [Xenia](https://github.com/xenia-project/xenia) and [Xenos GPU documentation](https://github.com/xenia-project/xenia/blob/master/docs/gpu.md) | Console services, graphics translation and command processing |
| [Freedreno and Turnip](https://docs.mesa3d.org/drivers/freedreno.html), [libadrenotools](https://github.com/bylaws/libadrenotools) and [Khronos Vulkan samples](https://docs.vulkan.org/samples/latest/samples/performance/pipeline_cache/README.html) | Adreno driver, app-local loading and pipeline management |
| [Deemo385’s Android integration](https://github.com/Deemo385/PPSSPP-LSFG-Android/tree/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada), [PPSSPP-nx](https://github.com/NaGaa95/ppsspp-nx) and [lsfg-vk](https://github.com/PancakeTAS/lsfg-vk) | Android interpolation and Vulkan frame-generation work |
| [SDL](https://github.com/libsdl-org/SDL), [FFmpeg](https://github.com/wmarti/FFmpeg) and [libmspack](https://www.cabextract.org.uk/libmspack/) | Android platform, audio, media and compression support |
| [The Barlow Project Authors](https://github.com/jpt/barlow) | Barlow and Barlow Condensed typography |

[Build instructions](BUILDING.md) · [Changelog](CHANGELOG.md) · [Driver](DRIVER_ARCHITECTURE.md) · [Notices and licenses](THIRD_PARTY_NOTICES.md) · [Design](DESIGN_REVIEW.md)

This is an independent fan project. All game rights and trademarks belong to their respective owners. Please keep game downloads, keys, proprietary files and personal saves out of issues. When reporting a problem, include the app version, device, Android version, selected driver and frame mode, and the steps to reproduce it.
