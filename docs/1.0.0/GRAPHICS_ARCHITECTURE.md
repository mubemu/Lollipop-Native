# Lollipop Native 1.0.0 graphics translation

## Release boundary

The Android application runs the owner's recompiled ARM64 game module. The game still produces Xbox 360 GPU commands. The SDK interprets those commands and generates Vulkan work. MubEmu Turnip 360 processes the Vulkan API on supported hardware. The standalone driver has no interface for raw guest packets.

This review covers the graphics translation source, its Vulkan backend, and their interfaces to the Android application and driver. It establishes changes in code and compiler output. **Runtime stability, visual accuracy and performance remain unverified.** Verification used source inspection, static analysis, compilation and package reconstruction.

| Layer | What a consumer receives |
| --- | --- |
| A. Shared translation | SDK changes to command processing, resource tracking, shader and pipeline lookup, descriptor binding and command recording. An application must integrate the source to receive them. |
| B. Standalone driver | Mesa Turnip changes to Vulkan descriptor writes, command emission, pipeline handling and submission storage. Eligible applications use them through Vulkan. Hardware-specific decisions retain their own guards. |
| C. Application | Android driver selection and fallback, title-specific profiles, dual-display controls, original-frame accounting, LSFG and presentation scheduling. These stay in Lollipop Native. |

## Source and reproduction

The [bootstrap script](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/fable-port/tools/bootstrap.py) pins Himdo's ReXGlue fork at `cc5f03dd0488720a0f277412d7c36b63964d5b18` and the FableDroid Android patch at revision `c10d5f4bb466e25b90b4f957496bf2c35a1eeebe`. It applies the Android patch, [system Vulkan changes](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/fable-port/runtime/system-vulkan.patch), then the [application SDK patch](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/fable-port/runtime/thor.patch). The SDK keeps its Xenia and Tom Clay notices. The FableDroid material carries Himdo's licence. Existing source-file notices remain in place.

Paths in the following table refer to the reconstructed SDK unless the row identifies Mesa. The numbers identify responsibilities. Frame generation takes place inside the presentation path before the final queue present.

| Step | Operation | Main source |
| --- | --- | --- |
| 1 | ARM64 title code writes the guest GPU ring and advances the write pointer. | `src/graphics/command_processor.cpp` |
| 2 | The command thread walks primary and indirect buffers, decodes PM4, tests predicates and executes register, memory, query, draw and copy commands. | `ExecutePrimaryBuffer`, `ExecuteIndirectBuffer`, `ExecutePacketType3` |
| 3 | The register file supplies draw state, fetch constants, shader constants, masks, viewports and scissor data. The primitive processor handles index format, endian conversion and topology expansion. | `src/graphics/register_file.cpp`, `src/graphics/vulkan/primitive_processor.cpp` |
| 4 | The guest shader analyzer identifies inputs and exports. The translator selects stage modifications and emits SPIR-V. Pipeline descriptions combine translations with raster and attachment state. | `src/graphics/pipeline/shader/spirv_translator*.cpp`, `src/graphics/vulkan/pipeline_cache.cpp` |
| 5 | Fetch constants describe tiled or linear resources, format, signs, mips, cube faces and addresses. The texture and shared-memory caches request valid pages and schedule conversions or copies. | `src/graphics/pipeline/texture/cache.cpp`, `src/graphics/{shared_memory,vulkan/texture_cache,vulkan/shared_memory}.cpp` |
| 6 | The ownership map tracks persistent guest eDRAM contents across aliased targets. Resolves and clears transfer the required portions into host attachments or guest-visible memory. | `src/graphics/pipeline/render_target/cache.cpp`, `src/graphics/vulkan/render_target_cache.cpp` |
| 7 | The backend binds resources, records commands, resolves pending pipeline handles, submits command buffers and tracks completion. | `src/graphics/vulkan/{command_processor,deferred_command_buffer}.cpp` |
| 8 | Turnip consumes the Vulkan pipeline, descriptors and SPIR-V. Mesa lowers through NIR and builds device code through IR3. | Mesa `src/freedreno/vulkan/{tu_pipeline,tu_shader,tu_descriptor_set}.cc` |
| 9 | Turnip records Adreno command groups, decides between legal tile and direct rendering paths, and builds queue submissions. | Mesa `tu_cmd_buffer.cc`, `tu_autotune.cc`, `tu_queue.cc`, `tu_knl_kgsl.cc` |
| 10 | Adreno executes graphics, transfers and compute under the submitted dependencies. The application retains resources until completion. | Mesa Freedreno and the Android kernel interface |
| 11 | The application publishes a fresh guest image and composes the main output. The presenter counts an original once per accepted, increasing serial. | `src/ui/vulkan/vulkan_presenter.cpp` |
| 12 | The optional LSFG path uses compatible history and source dimensions to schedule an intermediate image. The ordinary present path remains available. Generated-image submissions have a separate counter. | `src/ui/vulkan/thor_lsfg.h` and the presenter |

The upstream comparison follows [Xenia's GPU overview](https://github.com/xenia-project/xenia/blob/master/docs/gpu.md), [command processor](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/command_processor.cc), [Vulkan draw and copy path](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/vulkan/vulkan_command_processor.cc), [render target implementation](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/vulkan/vulkan_render_target_cache.cc) and [pipeline cache](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/vulkan/vulkan_pipeline_cache.cc). The local SDK already included ring fast paths, index rebasing, per-submission material reuse, page validity tracking, asynchronous creation and selected direct resolves. This release builds on those mechanisms.

## A. Translation changes

### Constants and packet execution

The existing packed PM4 writer now compares the original register bits during byte swapping when an uploaded constant buffer is still valid. Small updates of up to 64 ALU words and eligible bool or loop updates can preserve a valid buffer. Larger ALU uploads and stale buffers stay on the write-only path. Scalar writes retain the volatile store. Exact unsigned comparisons distinguish signed zero and NaN payloads.

An equal value avoids dirtying a corresponding buffer. Fetch writes still invalidate texture and vertex residency, since memory contents can change underneath unchanged register bits. Packet order, predication, waits, side effects, queries, memory exports, index ranges and primitive conversion stay on their existing paths. The reference PM4 option remains available. The force-readback address parser now takes a view of the persistent setting string, fixing a dangling view identified by Clang.

### eDRAM, attachments and resolves

The SDK defines 2,048 tiles of 80 × 16 four-byte samples, or 10 MiB. Format, pitch and multisampling determine their interpretation. Adreno GMEM holds temporary tile data during rendering. The translator must preserve guest data across render passes and aliases even if a surface is invisible in the current frame. [Freedreno architecture](https://docs.mesa3d.org/drivers/freedreno.html) and [Khronos render passes](https://docs.vulkan.org/samples/latest/samples/performance/render_passes/README.html).

* Each of the five host attachment slots may retain a verified, non-wrapping prefix after a completed ownership walk. The target must match the entire resource key. The new range must fit. Any ownership mutation invalidates all entries. Cache clear, destruction and interlock reset also invalidate them. Wrapped ranges, interlock and separately encoded host depth go through the original ownership walk.
* A matching single-owner resolve can emit the existing single rectangle directly. The owner must start at the same base, have the same pitch and cover `(rows − 1) × pitch + used_width` tiles, including intervening padding. The final row still ends at the requested width. Partial, mixed-owner and wrapped requests use the general map walk. The optimization changes rectangle discovery only. The requested resolve and any clear still execute.
* The Vulkan backend retains its previous framebuffer configuration when all five live attachment pointers, pitch and MSAA match. Transfers still precede that check. Usage transitions are still evaluated after it. The release path avoids constructing a barrier request only when stage, access and layout match the backend's existing equal-state rule and both queue families are ignored. Forced dependencies are unaffected.

No new pass discards an attachment, changes sample count, reduces precision or suppresses a guest clear. Tile residency and physical bandwidth savings require hardware evidence. [Vulkan synchronization](https://docs.vulkan.org/spec/latest/chapters/synchronization.html) and [Khronos image layouts](https://docs.vulkan.org/samples/latest/samples/performance/layout_transitions/README.html).

### Shaders, pipelines and bindings

A shader with a single translation can compare the complete modification word directly. Multiple variants still use the owning map. The pipeline cache compares the last two packed descriptions to cover alternating materials. A hit reloads the pipeline and layout with acquire semantics, so a worker replacement remains observable. Pending and failed entries use the existing creation and recovery paths. The two entries refer to live map nodes and are reset before map teardown.

Both preloading and new pipeline insertion now use one map insertion attempt. Asynchronous priority calculation happens on creation. When both shaders need persistence, the command thread enqueues them in order under one lock and wakes the single storage worker once. No new shader variant, placeholder policy, cross-session recipe or compiler math mode was introduced. Guest floating-point operations, sampling, alpha tests, depth, blend and memory exports retain the existing SPIR-V paths. [Khronos SPIR-V environment](https://docs.vulkan.org/spec/latest/appendices/spirvenv.html) and [pipeline management](https://docs.vulkan.org/samples/latest/samples/performance/pipeline_cache/README.html).

The guest graphics layouts use fixed shared-memory and constant sets followed by vertex and pixel material sets. They have no push constant ranges or independent-set flag. A layout switch now applies the compatible prefix that the old code calculated and discarded. External drawing and new command buffers invalidate the previous state. A repeated immutable material can retain its binding only when its full layout, image views, image layouts, samplers, counts and final descriptor handle agree.

When only constants change, a bind spanning sets 1–3 can shrink to set 1. If constants and pixel material change together, the unchanged vertex material between them stays in the same bind to avoid splitting one command into two. No dynamic offsets are involved. [Descriptor compatibility rules](https://docs.vulkan.org/spec/latest/chapters/descriptorsets.html#descriptorsets-compatibility) and [descriptor management](https://docs.vulkan.org/samples/latest/samples/performance/descriptor_management/README.html).

### Textures, shared memory and copies

| Component | Reuse rule and fallback |
| --- | --- |
| Sampler decoding | One entry per fetch slot compares all six 32-bit words, each shader filter override and the runtime anisotropy override. Device format and clamp support belong to the cache instance. Invalid and 1D fetches retain diagnostic handling. |
| Sampler handles | Sixteen slots use the complete packed sampler parameters and submission number. A hash collision misses. The first use in each new submission still updates the owning cache and its least-recently-used list. Eviction clears retained handles. Overflow retries remain intact. |
| Texture uploads | The ticket and byte-range vectors borrow empty capacity only on a real load. They release every ticket after the binding update. The 32-bit mask permits up to 64 signed or unsigned loads and 128 base or mip ranges. The upload API receives the range pairs directly, avoiding a second vector conversion. The original retry and invalidation logic remains. |
| Shared memory | Up to eight ranges use a local snapshot. Larger requests use owned storage. Already ordered input avoids sorting. After byte intervals are merged, disjoint intervals sharing a system page scan it once under the validity lock. Each byte interval is still reported for access tracking. |
| Memory exports | Both ordinary readback paths now share one recording helper. For 2–256 valid, aligned, bounded regions, it records one multi-region copy to dedicated readback memory. Destination offsets follow the source order and never overlap. Other requests retain scalar recording. Existing host-read dependencies, submission checks and mapped-memory handling remain. |

The existing asynchronous readback key contains the first address and total bytes. Two different stream layouts can share those fields. Each multi-region slot now remembers its ordered source addresses and lengths. An incompatible earlier slot follows the current-result fallback. The existing optional fast mode can still consume an earlier completed result for an identical layout. A shape mismatch can therefore cost a wait. [Vulkan buffer copy requirements](https://docs.vulkan.org/refpages/latest/refpages/source/vkCmdCopyBuffer.html) and [Xenia texture handling](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/texture_cache.cc).

## B. Driver boundary and Adreno

The separately packaged MubEmu Turnip 360 source is based on Mesa 26.3.3. Its changes operate on Vulkan data. For example, the driver dispatches descriptor encoding by write type, defers vertex-buffer state emission until a draw needs it, and provides inline storage for short KGSL submissions. The FD740-specific paths examine command and pass state. Existing fallback paths cover other workload shapes. These are separate from the translator's register, eDRAM and texture caches.

The Vulkan shader is lowered into NIR before IR3 register allocation, scheduling and final encoding. Host-side lookup reductions do not establish lower register pressure or fewer GPU instructions. This translator change leaves the compiler's precision and scheduling policy alone. [Mesa NIR](https://docs.mesa3d.org/nir/index.html), [IR3 architecture](https://docs.mesa3d.org/drivers/freedreno/ir3-notes.html) and [Qualcomm's Vulkan overview](https://www.qualcomm.com/news/onq/2016/02/introducing-vulkan-explicit-control-over-graphics-acceleration).

## C. Android integration and caches

The loader records its successful selection. The Vulkan command processor initializes `LOLLIPOP_DRIVER_SLOT` to zero and publishes the actual nonzero slot only once setup succeeds and the created device identifies itself as Mesa Turnip. Shutdown resets it. System fallback therefore cannot report a requested custom slot as active. App-specific profiles retain separate device, version and title checks. [Android Vulkan architecture](https://source.android.com/docs/core/graphics/implement-vulkan).

The portable pipeline description version stays `0x20261027` and the translator modification version stays `14`. These edits change host scheduling and state lookup while retaining those formats. The application uses `mubemu-360-v1-` for the new driver's opaque cache. Its 96-byte wrapper records title, vendor, device, version, API, driver identifier, recipe, translator, render path, renderer epoch, UUID, length and checksums. The payload limit is 32 MiB. Cache loading checks the header and device identity. An incompatible blob is rejected. A failed creation with initial data can retry without that data unless the device was lost. [Vulkan pipeline cache header](https://docs.vulkan.org/refpages/latest/refpages/source/VkPipelineCacheHeaderVersionOne.html).

On an eligible launch, the portable recipe reader tries the F47 directory `3ec81509ca331be4c5cce6f6eecff2b79b6704d5c91534f0041893107469442a` before the six older sources. It accepts matching title records and shader microcode after version, size, hash and compatibility checks. The reader skips duplicate descriptions and stops adding donor records once the combined list reaches 1,536. It leaves existing files untouched and does not import opaque driver blobs or translated binaries. The limit does not imply that this many pipelines exist on a particular installation.

The release target of 30 original frames per second with 2× generation is a pacing goal. Generated images do not advance simulation, and an accepted present does not prove physical scanout. Native 60 and generated output must be measured separately.

## Applicability and remaining work

Many small draws and alternating materials can benefit from exact constants, descriptors and pipeline reuse. Streaming and open-world workloads can reuse upload capacity. Multipass rendering and post-processing can reuse ownership and framebuffer descriptions. Racing, fighting, action and particle-heavy scenes may exhibit any mixture of these characteristics. No other game was validated. The gains depend on actual repetition, driver behavior and the CPU or GPU limit.

The comparison work adds CPU reads on some changed inputs. State transitions can defeat reuse, and workloads dominated by new shaders, overdraw, geometry or bandwidth may see little benefit. The existing title experiments and graphics fallback paths still need runtime evidence before selective retirement. This review cannot establish frame rates, power, temperatures, latency, visual parity, lack of regressions or compatibility with other titles.

## Verification and cleanup

| Check | Evidence |
| --- | --- |
| Implementation | The comparison covers nineteen translation files plus the portable recipe migration header. The table below scopes the source comparison. Separate presentation and driver work is tracked independently. |
| Compilation | Android NDK r29 Clang, `aarch64-none-linux-android31`, release `-O3`, C++23, `-ffp-model=strict`. The ten edited translation units and the deferred command buffer compiled to isolated ELF objects with machine ID 183. Existing aggregate-initializer and unused-parameter warnings remain. No object was executed. |
| Descriptor arithmetic | A compile-only assertion used the production mask expression, the actual four set indices and all 64 combinations of 16 pending-set masks with four possible reusable texture masks. It verified that only eligible slots disappear, no new slot appears and the number of contiguous binds never increases. This establishes the mask arithmetic only. |
| Release instrumentation | The shipping Android path gates packet counters, per-draw segment formatting, per-barrier diagnostics, material and transfer counters, selected retry logs and timing markers. Debug builds or an explicit `REX_ENABLE_GPU_DIAGNOSTICS` build retain the instrumentation. The inspected objects contained none of seven selected strings, including `ThorPm4`, `ThorMaterial`, `GPUSTAT per-frame` and `ThorRetry`. Error reporting, presentation counters and other existing conditional hooks remain. |
| Patch reconstruction | The pinned base archive and two prerequisite patches reproduced 1,221 baseline files. The application patch passed `git apply --check` and was then applied in an isolated tree. All 1,356 expected source files matched after LF normalization. A separate `core.autocrlf=false` and `--whitespace=error-all` application reproduced all 184 patch targets byte for byte from the LF baseline. The Windows default checkout can use CRLF. |
| Exclusions | The patch contains 49 modified and 135 new textual paths relative to the baseline. It preserves the SDK-owned `thirdparty/CMakeLists.txt` hook for libadrenotools and source includes required by the renderer. Dependency trees, game code, compiled libraries, build outputs and three unreferenced local QA headers are excluded. |
| Runtime | Unverified by instruction. The release package and link checks are recorded separately. |

The original patch SHA-256 was `c48d6850b0421aeb5bc35bca17c02d053cd5a9778049b39f6d78e4445735fa7c`. The regenerated [runtime patch](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/fable-port/runtime/thor.patch) is 1,473,482 bytes with SHA-256 `0b7a00e165b4434892688ff64a371ccd6004e1a6c6985d0694dd05d0c060ad2d`. It includes SDK integration changes from the other components of this release.

### Source accounting

For the following graphics files, the original patch was reconstructed against the unmodified local baseline and compared with the release source. The comparison includes the shared presentation-effect guard in the Vulkan command processor and the F47 migration entry. Normalized UTF-8 text grew from 1,849,407 bytes and 37,776 lines to 1,864,999 bytes and 38,076 lines. These figures describe source text only. They exclude application resources, APK size and separately packaged driver code.

| Directory within the SDK | Edited files |
| --- | --- |
| `include/rex/graphics` | `flags.h`, `pipeline/render_target/cache.h`, `pipeline/texture/cache.h` |
| `include/rex/graphics/vulkan` | `command_processor.h`, `pipeline_cache.h`, `render_target_cache.h`, `texture_cache.h`, `turnipz_360.h` |
| `src/graphics` | `command_processor.cpp`, `shared_memory.cpp`, `thor_pm4.h` |
| `src/graphics/pipeline` | `render_target/cache.cpp`, `shader/shader.cpp`, `texture/cache.cpp` |
| `src/graphics/vulkan` | `command_processor.cpp`, `pipeline_cache.cpp`, `render_target_cache.cpp`, `shared_memory.cpp`, `texture_cache.cpp`, `thor_recipe_pool.h` |
