# Build Lollipop Native 1.0.0

Start with the **[Windows generator and Android build guide](GENERATOR.md)**. It has the commands in order from a clean project root. This document explains the build boundaries, dependencies and checks. No game data is required to compile the open Android runtime or perform the isolated UI tests.

## Directory layout

| Directory | Contents |
| --- | --- |
| `fable-port/app` | Android manifest, resources, original graphics, Java UI, APK builder and isolated UI tests |
| `fable-port/importer` | Android disc reader and resumable installation |
| `fable-port/bridge` | ARM64 entry points, runtime bindings, hooks and link map |
| `fable-port/runtime` | System Vulkan and application patches over the pinned Android SDK |
| `fable-port/title` | Owner-only generation, adaptation, AOT compilation and guarded frame-generation adapter |
| `fable-port/tools` | SHA-pinned SDK restore, configuration, import audits, packaging and signature inspection |
| `source` | Generator build recipe, required open source inputs, manifest and support code |
| `thor-native/src/interpolation` | Interpolation source preparation, Android build integration and upstream notices |

Extract the source archive to a short path on NTFS with space for a new SDK and private build. Keep the three sibling source directories together. Use UTF-8 and preserve LF for hashed inputs. A fresh Git checkout should honor the included `.gitattributes`. Keep caches, generated game code and signing files outside version control.

## Host preparation

Use 64-bit Windows, JDK 17, Python 3.11 or newer, Git, curl, CMake 3.31.6, Ninja, [Android SDK platform 35](https://developer.android.com/tools/releases/platforms), Build Tools 36.0.0 and [NDK r29](https://developer.android.com/ndk/downloads). Set the additional Windows generator inputs listed in [GENERATOR.md](GENERATOR.md). The command-line build uses Java 11 output and D8. Gradle and Android Studio are optional.

Set all path variables to **absolute paths**. Point `MUBEMU_ZIP` at the unmodified standalone archive. Do not extract that ZIP for the APK builder. The builder verifies the archive digest, exact inventory and ARM64 library. Set `LOLLIPOP_KEYDIR` to an external directory containing your own PKCS#12 signing key and a private single-line ASCII password file named as in the guide. The original private key is excluded. Use your own signer for an independent build. An update requires the exact installed signer.

```powershell
$env:ANDROID_NDK_HOME = $env:ANDROID_NDK_ROOT
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
python --version
cmake --version
ninja --version
git --version
```

The bootstrap checks source archive hashes, validates the Android patch as a Git object, applies the SDK patches in order and restores 17 submodules. It expects an empty or absent `fable-port/sdk`. Upstream download hashes live in `fable-port/tools/downloads.json`. Permit HTTPS access to the pinned source hosts or prepopulate `fable-port/upstream` from those exact inputs. A pre-existing SDK directory is deliberately left untouched on failure. Start a new checkout to retry with clean inputs.

Follow the [LSFG instructions](LSFG_BUILD.md) before CMake configuration. The build checks 70 source files and compiles a guarded static archive. Keep `ANDROID_NDK_HOME` and `ANDROID_NDK_ROOT` identical. No proprietary resource or custom Vulkan driver is loaded by that build. The [component source notes](DEPENDENCIES.md) cover rebuilding the relevant media and interpolation code. For Mesa, use `MubEmu-Turnip-360-Source.zip` and the [separate driver instructions](MUBEMU_TURNIP_360.md).

## Integrity and private inputs

The launcher accepts one supported executable identity, SHA-256 `a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26`, at 20,561,920 bytes. Region alone is insufficient. The APK is paired with the output module’s exact digest and size. The 1.0.0 reference module has 49,354,096 bytes and digest `acf2d7b5b45558e1d7316206603680e3ad28e044329413cd9b1aa41611ab7c14`. If your result differs, package your own matching pair. Keep the generated module and extracted content private.

After signing, verify the files without loading native code. Use `--previous` only when checking an upgrade with the same signing identity. This inspector expects release code 100.

```powershell
$built = 'fable-port/private/f100'
python -B fable-port/tools/inspect_release.py "$built/LollipopNative.apk" --sidecar "$built/SD-card/LollipopNative/arm64/liblollipop.so" --report "$built/inspection.json"
Get-FileHash "$built/LollipopNative.apk" -Algorithm SHA256
```

## Isolated interface tests

Supply an offline Robolectric classpath in `ROBOLECTRIC_LIBS`, including the API 35 Android framework JAR, native graphics runtime, JUnit 4 and dependencies. The fixture scripts compile only selected Java classes against synthetic files and displays. They omit the real game activity, SDL runtime, Vulkan and custom drivers. The packaged source does not include the test JARs.

```powershell
python -B fable-port/app/tests/launcher/release.py preview
python -B fable-port/app/tests/launcher/radar.py --presentation --label preview
```

For artwork, install `fonttools` and `resvg-py` and run `python -B fable-port/app/brand/export.py`. The checked-in XML and SVG masters are sufficient for normal packaging. Verify any regenerated artwork separately.
