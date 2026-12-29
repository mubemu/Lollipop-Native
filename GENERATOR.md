# Rebuild the game module on Windows

Run these PowerShell commands from a fresh checkout containing `source`, `fable-port` and `thor-native`. Use a short local path and preserve LF line endings. Stop at the first failed command. The PC builds the ARM64 module from your own supported disc image. The Android installer prepares game data on the card.

## Tools

Use Windows x64, Python 3.11 or newer, Git, curl, CMake, Ninja and a JDK 17 installation. Set `JAVA_HOME`, `ANDROID_HOME` and `ANDROID_NDK_ROOT` to the JDK, Android SDK and NDK r29 directories. Install Android platform 35 and Build Tools 36.0.0 for packaging.

| Variable | Required input |
| --- | --- |
| `REXWIN_ZIP` | The original [ReXGlue 0.11.0 Windows x64 ZIP](https://github.com/rexglue/rexglue-sdk/releases/download/v0.11.0/rexglue-sdk-0.11.0-win-amd64.zip). The builder checks the archive digest before extracting it. |
| `LLVM_BIN` | The [LLVM 23.1.4](https://github.com/llvm/llvm-project/releases/tag/llvmorg-23.1.4) Windows x86-64 directory containing `clang-cl.exe` and `lld-link.exe`. |
| `XWIN_ROOT` | A licensed [xwin](https://github.com/Jake-Shadle/xwin/tree/0.10.0) Windows sysroot with one version each under `VC/Tools/MSVC`, `Windows Kits/10/Include` and `Windows Kits/10/Lib`. The reviewed versions are 14.44.17.14 and 10.0.26100. Preserve Microsoft x64 directory names. |
| `LOLLIPOP_ISO` | Absolute path to your supported USA or Europe Xbox 360 disc image. The importer verifies size and executable identity. |

## Build and verify the desktop generator

```powershell
$cli = 'local/cli-next/reviewed'
python -B source/desktop_generator/build_generator.py --source source --archive $env:REXWIN_ZIP --llvm $env:LLVM_BIN --xwin $env:XWIN_ROOT --out $cli --jobs 2
python -B source/desktop_generator/test_identity.py "$cli/bin/rexglue.exe"
```

The output directory must be new. Keep its `bin` directory limited to the reviewed executable and 20 DLLs. The identity check reads their bytes. Launching the generator in place can add logs that invalidate the inventory. The title builder stages a temporary copy.

The stock executable in the ZIP cannot substitute for the integrated build. If verification fails, compare the build record with `source/desktop_generator/provenance.json`, including compiler and linker hashes. Preserve the identity checks. Matching source files alone cannot guarantee a byte-identical executable on a different toolchain.

## Build the Android runtime and title

The SDK bootstrap applies patches from a subdirectory. Limit Git discovery to that directory for this step so a parent checkout cannot cause Git to skip the patches. The commands restore the previous shell value.

```powershell
$previousCeiling = $env:GIT_CEILING_DIRECTORIES
try {
    $env:GIT_CEILING_DIRECTORIES = (Get-Location).Path
    python -B fable-port/tools/bootstrap.py
    if ($LASTEXITCODE) { throw 'SDK preparation failed' }
} finally {
    $env:GIT_CEILING_DIRECTORIES = $previousCeiling
}
if (-not (Test-Path -LiteralPath 'fable-port/sdk/include/rex/graphics/vulkan/thor_pipe_store.h')) {
    throw 'The release SDK patch is missing'
}
python -B thor-native/src/interpolation/prepare.py
python -B fable-port/title/probes/lsfg/cache_review/check.py --build-only
python -B fable-port/tools/configure.py
cmake --build fable-port/build --parallel 2 --target rexruntime rexgpu-xenos SDL3-shared spdlog fmt main_hook hook_impl file_redirect_hook gsl_alloc_hook

$tag = 'f100'
python -B fable-port/title/generate.py $tag --iso $env:LOLLIPOP_ISO
python -B fable-port/title/adapt.py $tag
python -B fable-port/title/arm64.py $tag --jobs 2
python -B fable-port/bridge/build_bridge.py --tag $tag
python -B fable-port/tools/libraries.py $tag
```

Use a fresh tag for each title build. The linked file is `fable-port/bridge/out/f100/liblollipop.so`. The reference build recorded 216 Android compilation units, 51,102 local functions and 283 runtime imports. See [the interpolation build guide](LSFG_BUILD.md) for the separate LSFG dependency.

## Pair the APK and card files

Set `MUBEMU_ZIP` to the reviewed MubEmu Turnip 360 archive. Set `LOLLIPOP_KEYDIR` to your private signing directory containing `owner.p12` and `local-build.pass`. For an update, preserve the signing identity and use an appropriate increasing version code. The example uses 100 for a fresh installation.

```powershell
python -B fable-port/tools/package_signed.py $tag 100
```

The output under `fable-port/private/f100` contains `LollipopNative.apk`, `sideload.json` and `SD-card/LollipopNative/arm64/liblollipop.so`. The APK checks its matching module by size and digest. The destination on microSD is `Android/data/io.candy.fableport/files/LollipopNative/arm64/liblollipop.so`. Keep the APK and module paired. Keep game data, generated code, the module and signing material out of the public source tree.
