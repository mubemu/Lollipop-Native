# ARM64 link checks for developers

Players install the APK and choose a supported ISO. The Android installer builds the game module locally. The following checks are for developers maintaining the installer.

## APK contents

The APK builder calls `prepare.build(ndk)` to create `assets/ondevice/link.zip`. It compiles five bridge objects against the SDK with a declaration for the image configuration. The ZIP also contains two static SDK dependencies, the export map, three small streaming guard insertions and license notices. All translation units and the image configuration come from the local translation at installation time.

The installer unpacks the ZIP inside its private work area. `MobileLink.prepare` checks the translated streaming function and writes a separate local guard unit. The original generated files remain unchanged for resume. The installer builds 215 code units, the image configuration and the guard with a common precompiled header.

`MobileLink.arguments` places the 217 objects in a deterministic order and invokes the packaged LLD directly for ARM64 Android API 31. Passing objects individually avoids a second copy in a static archive. The link uses the installed SDL, runtime and C++ libraries. All outputs must pass the static ABI check before publication, including the expected dependency set, eight exports, 283 imported game services and 16 KiB load alignment.

The ABI check applies to a fresh output from the private build. The installer records its exact digest separately. LLVM 19 and the NDK r29 desktop toolchain can produce different bytes, even with identical inputs.

## Host checks

Use a checkout with the matching release SDK, Windows NDK r29 and JDK 17. From the project root, the public check needs no game data.

~~~powershell
python -B fable-port/ondevice/link/tests/check_link.py --ndk $env:ANDROID_NDK_ROOT
~~~

The additional reference check requires the local f100 inputs, signed APK and bridge output. Supply a host directory with `clang-19.exe` and `ld.lld.exe` from LLVM 19.1.7.

~~~powershell
python -B fable-port/ondevice/link/tests/check_link.py --owner-reference --host-bin $env:LLVM19_BIN
~~~

The reference check compiles the guard, the image configuration and two representative generated units against the mobile kit. It reuses 213 existing objects to check the complete 217-object link, checks reproducibility, and exercises rejection of incomplete inputs and invalid output metadata. It runs in a disposable private directory. It cannot measure handheld build time, gameplay, thermals or GPU performance.
