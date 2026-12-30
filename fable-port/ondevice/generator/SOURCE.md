# Android generator source

This folder contains the source and build scripts for the separate on-device translator and its eleven support libraries. The tool runs during setup. The Android application, game inputs and generated game code are separate.

## Build

Extract this archive beside the public project directories so that generator-source, fable-port and source share a parent. The supported host is Windows x64 with Python 3.11 or newer, CMake 3.31.6, Ninja and Android NDK r29. Put CMake, Ninja and Python on PATH and set ANDROID_NDK_ROOT to the NDK folder. Use a short project path. Run from the project root.

~~~powershell
python -B generator-source/native.py --jobs 3
python -B -c "import os,sys,pathlib; sys.path.insert(0,'generator-source'); import pack; files=pack.build(pathlib.Path(os.environ['ANDROID_NDK_ROOT'])); print(sorted(files))"
~~~

The first command builds the release Android ARM64 executable and modules in fable-port/private/ondevice/generator/sdk/out/linux-arm64. The second strips those files into a temporary directory, checks the ABI, dependencies, alignment and process type, and lists every APK entry this component contributes. It uses the public project manifest and compatibility header. Neither command requires a game, starts a driver or executes the Android tools. From a new checkout the app packager can run both steps automatically. After changing sources, use fresh compiler output.

## Contents

The compiler uses ReXGlue 0.11 with the indexed function graph and progress updates from the project. The CMake configuration in this archive excludes unrelated graphics, window-system and SDK installation targets. The arm64-v8a compiler inputs include the compiled source and headers for each linked dependency. UPSTREAM.json records upstream revisions, full input archive checksums and applied overlays. Its full-tree hashes describe the upstream trees with overlays, before selecting the generator inputs. No network access is needed.

GENERATOR-NOTICE.txt and component notices include ReXGlue, Xenia, the GNU binutils PowerPC disassembler, FFmpeg, libmspack, the template engines and the other linked support code. The disassembler carries the GNU GPL version 2 or later. See rexglue-sdk/thirdparty/disasm/ppc-dis.c and rexglue-sdk/thirdparty/FFmpeg/COPYING.GPLv2. The ABI templates and their notices are in templates. Retain source, license and build instructions together when distributing the translator.
