# Offline Android compiler

The Android installer carries its own ARM64 compiler, linker and build headers. Players need no separate toolchain app or network download. The steps below are for maintainers packaging a new APK.

## Build inputs

- Restore the project's patched SDK and NDK r29 (29.0.14206865).
- Provide the public [build tools v3](https://github.com/yassinsolim/mw3-recomp/releases/tag/toolchain-v3) APK. Put it at `source/recomp-toolchain-v3.apk` or set `LOLLIPOP_LLVM_APK` to its absolute path.
- The expected APK SHA-256 is `319b9a13508bd0fbd5966d213429235e71e17a64ee78cc762496fa798522eeb9`. The packer also verifies the embedded compiler and resource archive separately.

The original executable combines Clang and LLD 19.1.7. It is a 16 KiB-aligned ARM64 Android PIE. Its direct dynamic dependencies are Android's `libc.so`, `libdl.so` and `libm.so`. The APK packaging step must keep its bytes unchanged, enable native library extraction and install it alongside the runtime. No code generator, manifest, DEX file or Android resources from the tools package are copied.

The compiler ZIP pairs LLVM 19's matching intrinsic headers and compiler runtime with the NDK r29 libc++ headers and API 31 link stubs. The current runtime needs floating-point `std::from_chars`, which is missing from the compact v3 libc++ headers. The header inventory also covers the runtime, SIMDe, spdlog and fmt dependencies of the generated C++ units. The SDK headers are explicitly listed to exclude unrelated local files and CMake timestamps.

The APK carries attribution and license notices in `assets/ondevice/NOTICE.txt`. See the original [LLVM sources](https://github.com/llvm/llvm-project/releases/tag/llvmorg-19.1.7) and [Android C runtime sources](https://android.googlesource.com/platform/bionic/+/94f46d493251dc776d0da6b914824a21aac1bde4).

## Reproduce the checks

Run from the repository root with Python 3.11 or newer on Windows.

```powershell
python -B fable-port/ondevice/toolchain/pack.py --ndk $env:ANDROID_NDK_ROOT
python -B fable-port/ondevice/toolchain/test_pack.py --ndk $env:ANDROID_NDK_ROOT --repeat
```

To check the exact LLVM 19 intrinsic headers, also pass `--clang` with the path to a native Windows Clang 19.1.7 executable. Other host Clang releases use their own intrinsic headers for the host cross-check because built-in NEON signatures differ between compiler versions.

The test renders a small synthetic translation using the production template, builds a single precompiled header and compiles two AArch64 objects against it. It checks the resulting architecture and symbols, rejects ambiguous archive entries and can compare two builds byte for byte. The test needs no disc, signing material, device, game runtime or GPU driver.

## Packaging contract

`pack.build(ndk)` returns a dictionary of four APK entries. The two variable names in the compiler flags are `${KIT}`, the private resource root, and `${WORK}`, the active build folder. Each element of `cflags` and `pchflags` is a single process argument.

| APK entry | Purpose |
| --- | --- |
| `lib/arm64-v8a/libllvm.so` | Installed executable with `clang` or `ld.lld` as its first argument |
| `assets/ondevice/compiler.zip` | Headers, runtime support and link stubs for `${KIT}/compiler` |
| `assets/ondevice/compiler.json` | Compiler and ZIP digests, target, flags, expanded size and inventory count |
| `assets/ondevice/NOTICE.txt` | Upstream notices and source references |

The installer authenticates the executable and archive against the signed application profile. Intermediate build files stay in private storage.
