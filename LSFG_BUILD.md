# Build the optional Android interpolation library

Run the commands from the checkout root that contains both `fable-port/` and `thor-native/`. They produce the static archive consumed by the patched SDK. They do not start a game, load a Vulkan implementation or require a proprietary file.

## Requirements

* Use Python 3.10 or newer, Git with sparse checkout support, CMake 3.31.6, Ninja and Android NDK r29 with its shader tools. Put CMake and Ninja on `PATH` and set `ANDROID_NDK_HOME` to the NDK root. The build accepts `--ndk`, `--cmake` and `--ninja` for explicit paths.
* Prepare the release SDK under `fable-port/sdk` with `fable-port/runtime/thor.patch` applied and the xxHash submodule populated. This stage only needs the SDK source headers. It precedes configuring the SDK with interpolation enabled.
* Keep a short checkout path on Windows. Use a fresh directory for each SDK revision to avoid old CMake caches.

## 1. Prepare the open-source backend

```sh
python -B thor-native/src/interpolation/prepare.py
python -B thor-native/src/interpolation/prepare.py --check
```

The first command fetches the [pinned Android fork](https://github.com/Deemo385/PPSSPP-LSFG-Android/commit/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada) into a temporary sparse Git checkout. To supply an existing clone containing the pinned objects, append `--repo PATH_TO_CLONE` to the first command. The script verifies the 70 public files in [sources.sha256](thor-native/src/interpolation/sources.sha256) before publishing them under `thor-native/private/lsfg/pinned`. The source set consists of two bridge files, the common and backend code, shader sources and notices. No emulator core is linked.

The manifest SHA-256 is `b08939e3a6174964d19b4b8ed77b52bf0e0cac82b897263362a670d573f63ae1`. CMake independently verifies the sorted source manifest. The second command works offline. Both commands leave an existing valid source set intact. Move any mismatched working directory aside before repeating preparation.

## 2. Build the guarded archive

```sh
python -B fable-port/title/probes/lsfg/cache_review/check.py --build-only
```

Alternatively, the Windows tool bundle layout accepts `--tools TOOLCHAIN_ROOT`. That directory must contain `android-ndk-r29/`, `tools/cmake-3.31.6-windows-x86_64/bin/cmake.exe` and `tools/ninja.exe`. Pass `--jobs 1` to limit build parallelism.

The script checks the SDK cache header and reproduces [the cache change](fable-port/title/probes/lsfg/cache_review/lsfg-cache.patch) in the build tree. The [entry CMake project](fable-port/title/probes/lsfg/cache_review/CMakeLists.txt) enables all three overlays for pacing, synchronization and paired presentation. It adds the original-frame scheduling and trail correction code, compiles and validates the two local GLSL compute shaders, and builds for ARM64, Android API 31 and shared libc++. The script verifies a temporary whole-archive link, its architecture, its dynamic dependencies and 11 public adapter definitions by static inspection. No linked output runs.

The SDK requires this specific file.

```text
fable-port/private/lsfg/cache-review/libthor_lsfg_guarded.a
```

Building the parent LSFG CMake project directly produces a different archive without the protected cache path. Always use the guarded entry point above for the release.

## 3. Integrate with the SDK

Include `-DTHOR_ENABLE_LSFG=ON` in the Android SDK configure command after the archive exists. The patched UI target includes `fable-port/title/probes/lsfg` and compiles its Vulkan presenter with `THOR_HAS_LSFG=1`. The system target links the guarded archive into `rexruntime`. Rebuild both after changes to the shared API or SDK cache header. A disabled SDK build can omit this dependency entirely.

Generated dependencies, temporary CMake sources and archives stay in the two local `private/` directories. Keep these directories out of the source package. For the runtime contract and license notices, see [the interpolation README](thor-native/src/interpolation/README.md). A successful build establishes link compatibility only. It provides no measurement of displayed frame rate, latency or image quality.
