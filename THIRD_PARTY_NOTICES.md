# Credits and source notices

Lollipop Native is an independent Android project. The game and its trademarks remain with their respective owners. Players supply their own game disc image and any optional Lossless Scaling data. The app generates game-specific code on the device. Keep that code and the game files private.

## Runtime and tooling

| Project | Contribution and notice |
| --- | --- |
| [kxrxh / lollipop-chainsaw-recomp](https://github.com/kxrxh/lollipop-chainsaw-recomp) | Title integration, timing and supporting definitions. BSD 3-Clause, `fable-port/bridge/LICENSE.lollipop`. |
| [Himdo / FableDroid](https://github.com/hardsilinder/FableDroid/tree/c10d5f4bb466e25b90b4f957496bf2c35a1eeebe) | Android runtime changes and build approach. MIT notice in `fable-port/upstream/LICENSE.fabledroid`. |
| [Himdo’s ReXGlue fork](https://github.com/himdo/rexglue-sdk/tree/cc5f03dd0488720a0f277412d7c36b63964d5b18) and [ReXGlue](https://github.com/rexglue/rexglue-sdk) | Modified SDK, PowerPC generator and support code. Tom Clay and contributors. Retain `source/gct/LICENSE` and `source/gct/rexglue-sdk/LICENSE`. |
| [Xenia](https://github.com/xenia-project/xenia) | Ben Vanik and contributors. Console service and graphics foundations. Keep the Xenia terms in the SDK and individual file notices. |
| [SDL](https://github.com/libsdl-org/SDL), [libadrenotools](https://github.com/bylaws/libadrenotools) and [Android NDK](https://developer.android.com/ndk) | Android surface, audio, controller integration, app-local loader and C++ runtime. Billy Laws and contributors supply the loader under BSD 2-Clause terms. |
| [Mesa Turnip](https://docs.mesa3d.org/drivers/freedreno.html) | Mesa 26.3.3, Freedreno, IR3, Vulkan and contributors. The independent [driver guide](MUBEMU_TURNIP_360.md) and driver source archive document patches, source origin and licensing. |
| [FFmpeg](https://ffmpeg.org/) and [libmspack](https://www.cabextract.org.uk/libmspack/) | Media and decompression support. Retain their respective LGPL and per-file notices. See [source and relinking](DEPENDENCIES.md). |
| [Deemo385’s Android integration](https://github.com/Deemo385/PPSSPP-LSFG-Android/tree/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada), [PPSSPP-nx](https://github.com/NaGaa95/ppsspp-nx/tree/c9e59705da8294e14540396a79a0510a19b752a9) and [lsfg-vk](https://github.com/PancakeTAS/lsfg-vk) | Interpolation adapter and Vulkan backend. Modified locally for timing, synchronization, cache persistence and presentation. See [upstream notices](thor-native/src/interpolation/notices/ANDROID.md), [GPL version 3](thor-native/src/interpolation/notices/LICENSE.md) and [build steps](LSFG_BUILD.md). |
| [Barlow](https://github.com/jpt/barlow) and [Barlow Condensed](https://github.com/google/fonts/tree/main/ofl/barlowcondensed) | The Barlow Project Authors. SIL OFL 1.1, full notices in `fable-port/app/assets/type`. Original application icon geometry and lettering layout are separate from the typeface. |

The integrated interpolation code carries GPL-3.0-or-later notices. Preserve the applicable GPL terms for the combined work, the complete corresponding source, build scripts, change notices and all upstream notices. The desktop generator also includes GNU disassembler sources with their own notices. See `source/docs/LICENSE-GPL-2.0.txt` and individual source headers. The desktop generator is optional for development. The Android app ships its own ARM64 generator.

The signed APK contains the collected runtime licenses in `assets/NOTICE.txt` and Mesa-related notices in `assets/drivers/LICENSES.txt`. The source export reproduces those texts under `notices/`. Retain these with any copies. Additional terms for fmt, glslang, Dear ImGui, Inja, CLI11, o1heap, SIMDe, spdlog, SPIR-V Headers and Tools, stb, toml++, utf8cpp, Vulkan Headers, Vulkan Memory Allocator, xxHash, and the other bundled SDK components are recorded there or in the pinned trees.

## On-device setup in 1.1.0

- The Android translator builds on [ReXGlue](https://github.com/rexglue/rexglue-sdk), the [FableDroid Android patch](https://github.com/hardsilinder/FableDroid/blob/c10d5f4bb466e25b90b4f957496bf2c35a1eeebe/thirdparty/rexglue-sdk-android.patch) and the title integration credited above. Its [notices](notices/ondevice/GENERATOR-NOTICE.txt) cover the GNU PowerPC disassembler, FFmpeg and linked components. The named source ZIP includes the generator tree, modifications, templates, provenance and builds under `generator-source`.
- [yassinsolim's Android toolchain package](https://github.com/yassinsolim/mw3-recomp/releases/tag/toolchain-v3) supplies the Android [LLVM 19.1.7](https://github.com/llvm/llvm-project/releases/tag/llvmorg-19.1.7) compiler, linker, compiler runtime and headers. The package builder combines those with NDK r29 headers and link stubs. The compiler keeps LLVM's Apache 2.0 terms with LLVM exceptions. Linux UAPI, bionic, SIMDe, fmt and spdlog retain their original notices. See [compiler notices](notices/ondevice/NOTICE.txt) and the [link kit notices](notices/ondevice/LINK-NOTICE.txt).
- The installer adds disc import scheduling, source preparation, compiler and linker invocation, resume checks, storage handling and the revised menus. See the [build sequence](GENERATOR.md), [dependency sources](DEPENDENCIES.md) and [driver sources](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/MubEmu-Turnip-360-Source.zip).

This software is based in part on the work of the Independent JPEG Group.

## Source changes in 1.0.0

The [application changes](CHANGELOG.md), [translator changes](docs/1.0.0/GRAPHICS_ARCHITECTURE.md), [driver changes](DRIVER_ARCHITECTURE.md) and [build steps](BUILDING.md) identify the project modifications. The source archives are intended to accompany the binaries. Third-party components keep their original terms. No single permissive license is implied for all components.

Cocoon integration uses [Android’s public shortcuts API](https://developer.android.com/reference/android/content/pm/ShortcutManager#requestPinShortcut(android.content.pm.ShortcutInfo,%20android.content.IntentSender)) and [Cocoon’s launcher support](https://cocoon-shell.com/news/cocoon-2-1-beta/). No Cocoon assets are included. Lossless Scaling is a separate third-party product. The project is unaffiliated with the game’s developers, publishers and referenced software projects.
