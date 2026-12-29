# Lollipop Native 1.0.0 · APK dependency review

**Static result.** All eight application libraries have matching direct dependencies. The optional Vulkan HAL has three imports whose availability depends on the platform. No application, driver, Vulkan workload or device was run for this review.

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| Lollipop-Native-1.0.0-arm64.apk | 9,390,108 | `5057ae348477c742b47f92b97a7ec2f76b0a5813e03acea805be678f71587724` |
| MubEmu-Turnip-360.zip | 2,800,763 | `7e9bc50b75dfe6f68b1cd6b9b8e5f93dc4e57a50668c06308fbfe4ef647abdb4` |
| libvulkan_freedreno.so | 13,940,856 | `7d346e7d60734989515a7f126af348a314f6ca4ea2ac1ab6979a44289dda266a` |

Android Build Tools 36 verified the APK’s v3 signature and ZIP alignment. The retained F47 APK and this release share package `io.candy.fableport` and one signer, certificate SHA-256 `04108d8b2115af0051f7ae54a1b3770f24d87bd89f6222223f5ac35fbe2e4877`. The version code rises from 47 to 100. The manifest sets minimum API 31, target 35, native extraction enabled and the game activity private. All four files under `assets/drivers/` match the independent ZIP byte for byte. Both archives passed CRC checks.

## Native dependencies

NDK r29 LLVM inspection found ARM64 ELF files with matching SONAMEs and 16 KiB load alignment. All strong imports in SDL3, the two runtime libraries, shared libc++ and four loader libraries match direct packaged exports or NDK API 31 declarations, including versioned names. The runtime contains the libadrenotools entry point.

The HAL exports HMI. Of 235 strong imports, 232 match NDK API 31. Mesa’s link-time platform declarations cover the remaining three.

| Library | Additional import |
| --- | --- |
| libhardware.so | hw_get_module |
| libnativewindow.so | AHardwareBuffer_getNativeHandle |
| libsync.so | sync_wait |

The APK includes no platform stub libraries and declares no vendor native library. Android limits access to non-NDK dependencies. Symbol visibility, dynamically resolved entry points and KGSL access remain firmware-dependent. See [Android native library declarations](https://developer.android.com/guide/topics/manifest/uses-native-library-element), [linker namespaces](https://source.android.com/docs/core/permissions/namespaces_libraries) and [the Vulkan HAL](https://source.android.com/docs/core/graphics/implement-vulkan).

## Migration and recovery

- DEX and source review confirmed that `launcher/driver` preserves explicit System, TurnipZ and Mesa choices. `thor360`, `depthtrial`, `throughput` and `throughput3` map to `mubemu360-1` on read. An absent preference uses the 64-bit device allowlist. Unrecognized IDs resolve to System.
- `SessionFiles` checks length and SHA-256, then atomically promotes a read-only HAL under the private `gpu_drivers` directory. Alternate drivers require a verified private copy or a matching card archive. Unavailable selections retain their preference and use System.
- `vulkan_instance.cpp` restricts custom loading to three slots and retries the system loader if opening fails. Interrupted initialization leaves a marker that selects System on the next launch until the player reselects a driver.
- `DriverChoice` records the slot only after an original frame receives a successful or suboptimal present result. This signals queue acceptance. It cannot prove display or identify the exact loaded binary. An internal fallback to another Mesa Turnip HAL could retain the requested label because the confirmation checks the Turnip driver ID and loader slot.
