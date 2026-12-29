# MubEmu Turnip 360

**1.0.0 · ARM64 Android · Mesa 26.3.3 · Adreno KGSL**

MubEmu Turnip 360 is a Vulkan driver for Android applications that support importing custom Adreno drivers. It targets frequent graphics pipeline changes, arrays of texture descriptors, streamed vertex buffers and short command submissions. These patterns occur in Xbox 360 translation projects and other graphics applications.

**Runtime status — unverified by explicit instruction.** The driver was cross-compiled, linked and inspected as a file. It was never loaded, launched, replayed, benchmarked or tested for compatibility or stability. There are no verified frame rates, device results or supported-game claims.

## Hardware and host requirements

| Requirement | Details |
| --- | --- |
| Platform | A 64-bit ARM application on Android 12 or later, API level 31 minimum |
| GPU | Qualcomm Adreno with a Mesa-supported KGSL device. The specific target for hardware-dependent changes is Adreno 740 with chip ID 0x43050a01. |
| Loader | An app with a compatible schema-v1 driver importer, permission to use KGSL, and an Android Vulkan HAL loading path such as [libadrenotools](https://github.com/bylaws/libadrenotools/blob/master/include/adrenotools/driver.h) |
| External requirements | The host must expose the platform libraries listed below. No game, ROM, application-specific content or separately installed Lollipop Native app is required. |

Mesa’s existing chip table remains in place. Other supported Adreno IDs use the shared changes and keep their usual pass policy. An Adreno model number alone cannot establish whether an application can load the HAL on a given firmware. Devices using Mali, PowerVR, desktop GPUs or a non-KGSL kernel interface fall outside this package’s target.

## Install in a compatible application

1. Check the SHA-256 of **MubEmu-Turnip-360.zip** against the value below. Keep the system driver and any previous driver available.
2. Open the host application's custom GPU driver menu and import the ZIP intact. Do not import the source archive or replace system files.
3. Select **MubEmu Turnip 360** and restart the host when its driver manager requests it. A selection records a preference. Only the host can confirm whether loading succeeded.
4. If loading fails, choose the system driver in the same menu or use the host's driver recovery option. Remove the imported entry only after switching away. There is no need to clear saves or other application data.

This is an app-local package. It contains an [Android Vulkan HAL](https://source.android.com/docs/core/graphics/implement-vulkan), with the HMI hardware module export. Its single library is not a system-wide installer or a desktop Vulkan ICD.

## What changed

| Workload | Driver behavior |
| --- | --- |
| Frequent pipeline switches | The command buffer reads immutable program data from the bound pipeline. Pipeline linking computes a constant-space budget and an emitting-stage mask once. Each draw still uses the current constants and descriptor addresses. |
| Streaming, skinning and particles | Staged vertex buffer changes become one complete immutable snapshot at draw time. Descriptor writes select the encoder once per array. A static set above an unchanged dynamic prefix can retain the command buffer’s existing copy. |
| Shader permutations | Partial cache hits reuse stages already acquired. Failure paths release those references. The cache identity includes the release namespace in addition to Mesa’s build, device and compiler information. |
| Mixed graphics and compute | A KGSL submission embeds storage for four command entries. Longer lists grow using Mesa's existing allocation mechanism. Submit order, waits and signals remain in place. |
| Adreno 740 draws | Matching empty shader stages and repeated disabled groups can avoid redundant packets. Adjacent descriptor and state packets may share a header when their order is unchanged. |
| Adreno 740 depth passes | A limited class of geometry-heavy, single-sample depth/stencil passes can use direct rendering after Mesa’s standard eligibility checks. The decision uses actual draw counts and attachment geometry, with no game name or fixed resolution. |

The driver receives Vulkan work. Decoding Xbox 360 packets and registers, translating guest shaders and handling eDRAM ownership, aliases and resolves remain responsibilities of the host translator. Frame generation, frame-rate limits, presentation timing and content storage remain application features. This driver adds no FPS override and needs no per-title environment variables. See [the engineering report](DRIVER_ARCHITECTURE.md) for limits and tradeoffs.

## Loader and cache details

The ZIP contains four root entries. Their names are **meta.json**, **libvulkan_freedreno.so**, **README.txt** and **LICENSES.txt**. The package version is 1.0.0. The driver uses the Vulkan name **MubEmu Turnip 360** and identifies the underlying compiler stack as Mesa 26.3.3. The numeric driver version follows Mesa's 26.3.3 encoding and its driver ID remains VK_DRIVER_ID_MESA_TURNIP (18).

A host should check the archive, choose a private internal location for the uncompressed library, open it with its Android Vulkan HAL loader, and make fallback available independently of game startup. Disk and pipeline caches must be separated by driver and device. Check the Vulkan cache header and pipelineCacheUUID before reuse. The driver keeps its own namespace separate, so older caches may need to warm up again.

The ELF lists libc.so, libdl.so, libhardware.so, liblog.so, libm.so, libnativewindow.so, libsync.so and libz.so. These are external Android libraries. The build links the C++ runtime statically. In particular, the host must make AHardwareBuffer_getNativeHandle, hw_get_module and sync_wait available. Mesa's build-time stubs are excluded. Actual symbol visibility depends on the host's linker namespace and firmware.

## Release files

| Item | Bytes | SHA-256 |
| --- | ---: | --- |
| MubEmu-Turnip-360.zip | 2,800,763 | 7e9bc50b75dfe6f68b1cd6b9b8e5f93dc4e57a50668c06308fbfe4ef647abdb4 |
| libvulkan_freedreno.so | 13,940,856 | 7d346e7d60734989515a7f126af348a314f6ca4ea2ac1ab6979a44289dda266a |

The source archive includes the official [Mesa release](https://docs.mesa3d.org/relnotes/26.3.3.html), a ten-file patch, build instructions, exact input hashes, the static build receipt and notices. The prior project revision was Turnip 360 Throughput QA3. All local changes are expressed against the unmodified Mesa source so the distribution builds independently.

Mesa and its third-party components retain their own licences. The local driver changes and packaging tools use the MIT licence. Both packages include LICENSES.txt with the relevant notices and [upstream attribution](https://docs.mesa3d.org/license.html).
