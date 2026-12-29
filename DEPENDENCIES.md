# Native dependency sources · 1.0.0

Use **Lollipop-Native-1.0.0-Dependencies.zip** alongside **Lollipop-Native-1.0.0-Source.zip**. This companion contains selected public source, headers, notices and build inputs for the ARM64 release. The main source archive carries the application changes, build scripts and exact SDK revision pins. The complete SDK restore needs network access or previously verified upstream inputs. The public companion excludes upstream tool executables, test media, sample programs, game content, personal data and proprietary frame generation resources.

## Restore and build

1. Verify both ZIP digests against the release checksum file. Extract the main source to a short, fresh Windows path. Extract the dependency ZIP at the same level as `fable-port` and `thor-native`. This places reviewed SDK inputs under `dependency-source/sdk` and the exact 70 public LSFG files in `thor-native/private/lsfg/pinned`. The latter path is required by the build.
2. Use Python 3.12, Git, curl, CMake 3.31.6, Ninja and NDK r29. Set `ANDROID_NDK_ROOT` and `ANDROID_NDK_HOME` to the same NDK installation. Use the main build guide for the Android SDK, JDK, APK packaging and signing steps. Keep Python assertions enabled.
3. Run the following from the directory containing both source trees. The first block checks every companion input, including the files in the pinned LSFG path.

```powershell
foreach ($line in Get-Content -LiteralPath dependency-source/SHA256SUMS.txt) {
    $expected, $path = $line -split '  ', 2
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $expected) {
        throw "Checksum mismatch in $path"
    }
}
python -B thor-native/src/interpolation/prepare.py --check
python -B fable-port/tools/bootstrap.py
```

The bootstrap requires an empty or absent `fable-port/sdk`. It checks the SDK and Android patch against `fable-port/tools/downloads.json`, skips the SDK’s bundled binutils directory, applies the Android and project patches, and restores the 17 dependencies pinned in `tools/submodules.json`. Existing matching files in `fable-port/upstream` may be reused. For a stock rebuild keep the restored SDK unchanged.

```powershell
python -B fable-port/title/probes/lsfg/cache_review/check.py --build-only
python -B fable-port/tools/configure.py
cmake --build fable-port/build --parallel 4 --target rexruntime rexgpu-xenos SDL3-shared main_hook hook_impl file_redirect_hook gsl_alloc_hook
```

The resulting runtime and graphics libraries are under `fable-port/sdk/out/linux-arm64`. These steps build the native layer without opening a game or loading the Vulkan driver. See `LSFG_BUILD.md` for the guarded archive and shader build. This review checked the input files and build graph. It did not run a clean build from this companion ZIP or verify gameplay.

## Modify and relink

Paths below `dependency-source/sdk` mirror `fable-port/sdk`. After bootstrap, copy only the files you intend to change into the same relative locations in the restored SDK. Keep other files, license headers and the surrounding SDK tree intact. The signed release’s original source hashes are in `dependency-source/inputs.json`. The only normalized field in the public copy is an upstream workstation path in FFmpeg’s `FFMPEG_CONFIGURATION` description in `config_android_aarch64.h`, replaced with `/ndk-r23` on 29 December 2026. Restore the original bytes through the pinned FFmpeg checkout. Configuration flags and codec selection are unchanged.

- For FFmpeg or libmspack, edit the restored sources or their CMake lists. Reconfigure after changing the build graph. Rebuild `libavutil`, `libavcodec`, `mspack`, `rexruntime` and `rexgpu-xenos` with `cmake --build fable-port/build --target libavutil libavcodec mspack rexruntime rexgpu-xenos`. This relinks static components into the Android runtime.
- For interpolation changes, preserve the pinned originals and adjust the project overlays under `fable-port/title/probes/lsfg`. Rebuild the guarded archive and repeat the runtime build. The application’s overlays and pacing, synchronization and shader changes live in the main source distribution.
- Repackage with your own signing identity following the main build guide. The developer’s private key is excluded. A build signed by a different key cannot replace the original installation in place.

## Source map and terms

| Component | Origin and scope |
| --- | --- |
| SDK and Android integration | [ReXGlue fork](https://github.com/himdo/rexglue-sdk/tree/cc5f03dd0488720a0f277412d7c36b63964d5b18) plus [FableDroid Android patch](https://github.com/hardsilinder/FableDroid/blob/c10d5f4bb466e25b90b4f957496bf2c35a1eeebe/thirdparty/rexglue-sdk-android.patch) and the main source’s `runtime/system-vulkan.patch` and `runtime/thor.patch`. The companion includes the resulting third-party CMake file and three FFmpeg list overlays. |
| FFmpeg | [Pinned fork](https://github.com/wmarti/FFmpeg/tree/0604b464c7cb4ebc94940cf1f324a3b26b87717c). The Android target compiles 79 libavutil and 80 libavcodec translation units. Its dependency records reference 381 unique FFmpeg files including headers and included source. The reviewed ARM64 configuration specifies LGPL 2.1 or later with GPL, nonfree and version-3-only options disabled. See `thirdparty/FFmpeg/LICENSE.md` and the accompanying COPYING files. |
| libmspack | [SDK source](https://github.com/himdo/rexglue-sdk/tree/cc5f03dd0488720a0f277412d7c36b63964d5b18/thirdparty/libmspack). The SDK compiles `cabextract/mspack/lzxd.c` with six associated headers. The LGPL 2.1 text is in `libmspack/libmspack/COPYING.LIB` under the third-party directory. |
| LSFG bridge | [Android fork](https://github.com/Deemo385/PPSSPP-LSFG-Android/tree/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada) with provenance in `ext/lsfg-vk/ANDROID.md` and GPLv3 terms in `LICENSE.md`. All 70 files match the source manifest. They include two bridge files, backend and shared code, four auxiliary shader sources and notices. |
| Other notices | [glslang](https://github.com/KhronosGroup/glslang/tree/f4f1d8a352ca1908943aea2ad8c54b39b4879080) carries its Bison parser exception. [SDL’s HIDAPI](https://github.com/libsdl-org/SDL/tree/147a8ee32dbf9ac02f3794964490687b6bbda1bc/src/hidapi) provides alternative licenses. The KGSL interface header retains its GPL-2.0 Linux syscall exception. See `dependency-source/licenses` and the individual source notices. |

Keep the exact corresponding source and scripts for the covered combined work accessible with any public binary distribution. Preserve copyright and license notices, identify modifications and their dates, and provide the source or linkable material necessary to rebuild and relink modified static libraries. The companion is one part of that source delivery. Review the full source and actual distribution method before publishing. See [GPLv3 sections 5–6](https://github.com/FFmpeg/FFmpeg/blob/master/COPYING.GPLv3), [LGPL 2.1 section 6](https://github.com/FFmpeg/FFmpeg/blob/master/COPYING.LGPLv2.1) and [FFmpeg’s distribution guidance](https://www.ffmpeg.org/legal.html).
