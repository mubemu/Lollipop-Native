<p align="center">
  <img src="docs/lollipop-native.png" width="580" alt="Lollipop Native">
</p>

# Lollipop Native

**Lollipop Chainsaw on Android, built around the two screens of the AYN Thor.**

The original Xbox 360 game’s PowerPC code is statically recompiled to C++ and built for ARM64. The game runs as a native Android process. A modified ReXGlue runtime handles console services and translates Xbox 360 graphics commands to Vulkan.

**Version 1.0.0 · Project announcement**  
This page previews the Android port. The downloadable GitHub snapshot contains this write-up and original interface artwork. Game files, the recompiled game module and proprietary frame-generation data are excluded.

<p>
  <img src="docs/main.png" width="49%" alt="Lollipop Native launcher with Play game selected">
  <img src="docs/frames.png" width="49%" alt="Frame generation controls showing the 30 plus 2× target">
</p>

*All images show the Android interface rendered with synthetic data. The numbers in the menus are settings and targets.*

## Status

| | 1.0.0 |
| --- | --- |
| Hardware target | AYN Thor · Snapdragon 8 Gen 2 · Adreno 740 |
| Platform | ARM64 Android 12 or newer, Vulkan and microSD |
| Resolution | 1280 × 720 by default, 960 × 540 optional |
| Rate options | Native 30, native 60 and optional 2× frame generation |
| Static recompilation | 51,102 local entries and 283 imported services mapped |
| Verified | Signed in-place installation on a Thor, matching APK and module hashes, 28 isolated UI tests |
| Pending hardware verification | Gameplay, visual accuracy, frame pacing, heat, driver compatibility and Cocoon pinning |

**60 FPS is a target.** The default profile aims for 30 game frames per second plus one intermediate image between consecutive frames. Native 60 is a separate option. There is no gameplay benchmark for this release. The mapping count is a build result and does not indicate a percentage of game compatibility.

## Two screens, two jobs

The main display keeps the game in landscape. The lower display carries the map, nearby coins and zombies, health and gauge controls, and an optional FPS readout. The frame panel separates original game frames from generated submissions.

<p>
  <img src="docs/companion.png" width="43%" alt="Lower-screen preview with map, coins, zombies and frame settings">
  <img src="docs/lower-menu.png" width="43%" alt="Companion screen while the main menu is open">
</p>

- **Cocoon** · With [Cocoon](https://cocoon-shell.com/news/cocoon-2-1-beta/) set as Home, select **Add to Cocoon** from the launcher. Accept the Android pin request if prompted, or check the launcher’s Android shortcuts list. The shortcut goes to Play after the usual file and recovery checks.
- **Saves** · Keep persistent progress or start a temporary session. Import a SAV, a ZIP or an accessible Xendroid export. Export a backup before changing installations.
- **Frame controls** · Adjust pacing, present lead, optical flow scale, motion quality, history and trail guard. The lower display and handheld Back action open quick settings when the hardware passes that input through.

## What changed in the renderer

Repeated constant uploads can keep an existing GPU buffer when the data is identical. The runtime also reuses verified attachment ownership information, reduces redundant descriptor binding, and groups work when saving shader pairs. Compatible cached pipeline descriptions can carry forward from the preceding build. Newly encountered scenes can still require new pipelines.

The bundled **MubEmu Turnip 360** driver builds on [Mesa Turnip 26.3.3](https://docs.mesa3d.org/relnotes/26.3.3.html). It moves repeated program-state work out of pipeline binding, changes how vertex buffers and descriptor updates are recorded, and reduces temporary allocation for short submissions. The driver receives Vulkan work from the translator. It has been cross-compiled and statically inspected only. The System driver remains available.

## What setup requires

Bring a supported USA or European Xbox 360 disc image that you own. A Windows PC prepares the matching ARM64 module. The Android launcher installs the game data from the ISO onto microSD and checks that the module matches the application. The APK alone cannot perform the PC compilation step.

Optional interpolation needs compatible data from your own copy of [Lossless Scaling](https://store.steampowered.com/app/993090/Lossless_Scaling/). Native presentation is available without it.

## Credits and references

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

Lollipop Native is an independent fan project. All game rights and trademarks belong to their respective owners. Please keep game downloads, proprietary files and personal saves out of the repository.
