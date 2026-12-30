# Building the Android app

**To play**, [install the APK](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/Lollipop-Native-1.1.0-arm64.apk) and [choose your ISO on Android](docs/guide.md). This page is for developers building their own APK. It takes no disc image or game code to build the installer.

## Get the source

Extract [Lollipop-Native-1.1.0-Source.zip](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/Lollipop-Native-1.1.0-Source.zip) to a short Windows path. Compare it with the [release checksums](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/SHA256SUMS.txt). The named source asset includes the Android translator, dependency sources and interpolation inputs.

A Git checkout or GitHub's automatic tag ZIP needs three additional directories from that source asset. Copy `generator-source`, `dependency-source` and `thor-native/private/lsfg/pinned` to the corresponding paths at the project root. Preserve file bytes and LF endings.

## Tools

Use Windows x64, Python 3.12, Git, curl, CMake 3.31.6, Ninja and JDK 17. Add the tools to PATH. Install Android SDK platform 35, Build Tools 36.0.0 and NDK r29 (29.0.14206865).

Set these environment variables to absolute paths.

| Variable | Input |
| --- | --- |
| `JAVA_HOME` | JDK 17 directory |
| `ANDROID_HOME` | Android SDK directory |
| `ANDROID_NDK_ROOT` | Android NDK directory |
| `LOLLIPOP_LLVM_APK` | Original [toolchain-v3 compiler package](https://github.com/yassinsolim/mw3-recomp/releases/download/toolchain-v3/recomp-toolchain.apk). The packager reads this file directly. |
| `MUBEMU_ZIP` | Original [MubEmu Turnip 360 ZIP](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/MubEmu-Turnip-360.zip) |
| `LOLLIPOP_KEYDIR` | For signed builds, a folder outside the project containing your own `owner.p12` key and `local-build.pass` with its password on one line |

The compiler APK must have SHA-256 `319b9a13508bd0fbd5966d213429235e71e17a64ee78cc762496fa798522eeb9`. The driver ZIP must have SHA-256 `7e9bc50b75dfe6f68b1cd6b9b8e5f93dc4e57a50668c06308fbfe4ef647abdb4`. The packager checks both.

## Build

Run the commands below in PowerShell in the folder containing `fable-port`, `source`, `thor-native` and `generator-source`. Start with an empty or absent `fable-port/sdk`. The first step restores pinned public dependencies over HTTPS. Stop if any command fails.

```powershell
$env:ANDROID_NDK_HOME = $env:ANDROID_NDK_ROOT
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

python -B fable-port/tools/bootstrap.py
python -B thor-native/src/interpolation/prepare.py --check
python -B fable-port/title/probes/lsfg/cache_review/check.py --build-only
python -B fable-port/tools/configure.py
cmake --build fable-port/build --parallel 4 --target rexruntime rexgpu-xenos SDL3-shared spdlog fmt main_hook hook_impl file_redirect_hook gsl_alloc_hook
python -B fable-port/ondevice/generator/native.py --jobs 4
```

For a locally signed APK, pick a new output label for each run. This example uses `f110`.

```powershell
python -B fable-port/tools/package_signed.py f110 110
$dir = 'fable-port/private/f110'
python -B fable-port/tools/inspect_release.py "$dir/LollipopNative.apk" --receipt "$dir/sideload.json" --report "$dir/inspection.json"
```

For an unsigned build, omit the signing step and use the following command with a fresh output directory.

```powershell
python -B fable-port/app/package.py --sdk "$env:ANDROID_HOME" --ndk "$env:ANDROID_NDK_ROOT" --java "$env:JAVA_HOME" --out "$PWD/fable-port/private/f110unsigned"
```

Keep signing material and generated files out of Git. A differently signed APK cannot update an existing installation in place. Export saves before changing signing identities.

## Installer tests

The first two commands use synthetic fixtures. The third exercises the packaged headers and compiler flags with a host cross-compiler.

```powershell
python -B fable-port/importer/test.py --java "$env:JAVA_HOME" --sdk "$env:ANDROID_HOME"
python -B fable-port/ondevice/tests/test_receipts.py
python -B fable-port/ondevice/toolchain/test_pack.py --ndk "$env:ANDROID_NDK_ROOT" --repeat
```

## Isolated interface tests

Supply an offline Robolectric classpath in `ROBOLECTRIC_LIBS`, including the API 35 Android framework JAR, native graphics runtime, JUnit 4 and dependencies. The fixture scripts compile only selected Java classes against synthetic files and displays. They omit the real game activity, SDL runtime, Vulkan and custom drivers. The packaged source does not include the test JARs.

```powershell
python -B fable-port/app/tests/launcher/release.py preview
python -B fable-port/app/tests/launcher/radar.py --presentation --label preview
```

## Further reading

[On-device build](GENERATOR.md) · [Runtime dependencies](DEPENDENCIES.md) · [Interpolation](LSFG_BUILD.md) · [Driver source](https://github.com/mubemu/Lollipop-Native/releases/download/v1.0.0/MubEmu-Turnip-360-Source.zip)

For the earlier 1.0.0 APK, see [its original build guide](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/GENERATOR.md).
