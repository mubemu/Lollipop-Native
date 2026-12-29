# MubEmu Turnip 360 · graphics architecture

## Scope

This is an engineering review of the graphics path and the Android Vulkan driver. It uses source code and build records. No driver loading, replay, gameplay, hardware measurement or compatibility run forms part of this release. Expected cost reductions below refer to specific operations in the source.

## Starting point

The project’s latest driver was **Turnip 360 Throughput QA3**. Its build manifest identifies the official Mesa 26.3.3 archive, modified in four Turnip files. The earlier TurnipZ 0.5.0 tag contained metadata and a licence. Its prebuilt driver was a separate selection in the application. This release follows the buildable Turnip 360 code through the original recording changes, depth work and QA3. No external driver binary is used as a template.

| Input | SHA-256 |
| --- | --- |
| Mesa 26.3.3 source tarball | `36d5dd6f96244ceb3ab27e93cd20da63c8c57800151d032955d4d7adc81df025` |
| Turnip 360 QA3 source patch | `a91f8cb142d2ce2603a4ef787a71cce38cfd8eb7281e8d8ca6f459bcb243874a` |
| QA3 ZIP | `074ef4df7e433baf67b1db3827c11d313a727c4dd22001920ae35ff2ec7f5f9c` |
| QA3 ARM64 HAL | `16d26c698bbe7ad00d3221cdc43899580c2a6418ad422b36ac1bbf86b2f255ba` |

The local archive hash matches the [published Mesa 26.3.3 release](https://docs.mesa3d.org/relnotes/26.3.3.html). Its extracted source was compared directly with all four QA3 files. The [release index](https://docs.mesa3d.org/relnotes.html) listed 26.3.3 first at review. The upstream GitLab viewer denied access, so this comparison covers published release source and release notes. It makes no claim of parity with unreleased mainline changes.

## From a guest draw to a display

Source paths in the first and last rows are relative to the application SDK. Driver paths are under Mesa’s `src/freedreno` unless specified.

| Boundary | Processing and ownership |
| --- | --- |
| A · Commands and registers | Recompiled CPU code submits guest packets. `src/graphics/command_processor.cpp` consumes the ring, follows indirect buffers, dispatches packet types and interprets register writes. Register writes with side effects, memory writes and synchronization remain the translator’s responsibility. [Xenia GPU documentation](https://github.com/xenia-project/xenia/blob/master/docs/gpu.md) |
| A · Draw preparation | `src/graphics/vulkan/command_processor.cpp` routes drawing and copying through `IssueDraw` and `IssueCopy`. It consumes the register file, prepares primitives and constants, obtains views and pipelines and accumulates barriers. [Xenia Vulkan command processor](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/vulkan/vulkan_command_processor.cc) |
| A · Shaders | `src/graphics/pipeline/shader/spirv_translator*.cpp` translates guest arithmetic, fetches, memory exports and render-backend behavior. `src/graphics/vulkan/pipeline_cache.cpp` associates shader and graphics-state combinations with host pipelines. Only this side can reliably identify equivalent guest permutations. |
| A · Resources | `src/graphics/pipeline/texture` and `src/graphics/vulkan/{texture_cache,shared_memory,primitive_processor}.cpp` manage guest layouts, endianness, conversion, upload ranges, indices and host representations. Reusing a view or staging slice also requires preserved contents, owner, interpretation and completion. |
| A · eDRAM | The SDK’s `include/rex/graphics/xenos.h` defines 2,048 tiles of 80 × 16 × 4 bytes, or 10 MiB. Format, pitch and sampling change how those bytes are interpreted. `src/graphics/pipeline/render_target/cache.cpp` tracks overlapping ownership ranges. `src/graphics/vulkan/render_target_cache.cpp` moves and resolves guest-visible contents, including copies to shared memory. [Xenia ownership](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/render_target_cache.cc) and [Vulkan resolves](https://github.com/xenia-project/xenia/blob/master/src/xenia/gpu/vulkan/vulkan_render_target_cache.cc) |
| A → B · Vulkan | `src/graphics/vulkan/deferred_command_buffer.cpp` replays recorded bind, draw, copy and barrier commands to Vulkan. Queue submission occurs in the Vulkan command processor. A Vulkan driver receives API objects and command buffers. It has no guest register file, tile ownership map or game-specific knowledge. |
| B · Compilation | `vulkan/tu_pipeline.cc` hashes shader stages, layouts and keys and uses the Mesa object cache. `vulkan/tu_shader.cc` converts SPIR-V to NIR, lowers and links stages, and builds IR3 variants. The IR3 backend handles register allocation, scheduling, hazard legalization and instruction encoding. [SPIR-V environment](https://docs.vulkan.org/spec/latest/appendices/spirvenv.html), [NIR](https://docs.mesa3d.org/nir/index.html) and [IR3 design](https://docs.mesa3d.org/drivers/freedreno/ir3-notes.html) |
| B · Recording | `vulkan/tu_descriptor_set.cc` encodes resources and `vulkan/tu_cmd_buffer.cc` prepares Adreno draw groups and command streams. The command processor can defer groups until a visible draw. Each group must fully describe its state even if an earlier update was skipped. [Freedreno architecture](https://docs.mesa3d.org/drivers/freedreno.html) |
| B · Execution | `vulkan/tu_autotune.cc` and render-pass code choose GMEM tile rendering or direct SYSMEM access when legal. `vulkan/tu_queue.cc` and `vulkan/tu_knl_kgsl.cc` submit indirect buffers and waits. Adreno executes graphics and compute work on shared resources. [Qualcomm tile rendering](https://www.qualcomm.com/content/dam/qcomm-martech/dm-assets/documents/the-rise-of-mobile-gaming-on-android-qualcomm-snapdragon-technology-leadership.pdf#page=13) and [shader architecture](https://www.qualcomm.com/news/onq/2021/08/using-shaders-realistic-graphics-mobile) |
| C · Output | The application’s `src/ui/vulkan/vulkan_presenter.cpp` and frame-generation adapter schedule original and optional generated frames before queue presentation. LSFG owns its image histories, flow work, pacing and fallback. Android’s compositor controls display timing. A queue submission does not prove a displayed frame. |

## Engineering constraints from upstream

- The [26.3.2 fixes](https://docs.mesa3d.org/relnotes/26.3.2.html) cover descriptor lifetime, pool-reset alignment and query memory waits. They are already present. The [26.3.3 fixes](https://docs.mesa3d.org/relnotes/26.3.3.html) include correct empty-fragment-shader offsets, GPU-patched visibility stream placement, resolve-format restrictions and IR3 register, instruction-hazard and folding corrections. Retain these paths. No external compiler pass or advertised extension is needed.
- The Adreno 740 identity comes from `common/freedreno_devices.py`. The Android KGSL entry is `0x43050a01`. An architecture family label is insufficient evidence to apply the same policy to a different chip or another kernel interface. The preserved device table defines the hardware known to the build.
- Xenos eDRAM contains persistent guest state. GMEM is temporary tile storage for a Vulkan pass. A depth/stencil attachment can require both loads and stores even when color output is absent. Preserve all such operations and dependencies. [Vulkan render passes](https://docs.vulkan.org/spec/latest/chapters/renderpass.html) and [Khronos mobile attachment guidance](https://docs.vulkan.org/samples/latest/samples/performance/render_passes/README.html)
- A host can reuse immutable descriptor sets after establishing full resource and pipeline-layout compatibility. A driver must still respect writes, dynamic offsets, immutable sampler rules and supplied strides. [Descriptor rules](https://docs.vulkan.org/spec/latest/chapters/descriptorsets.html), [vertex binding rules](https://docs.vulkan.org/spec/latest/chapters/fxvertex.html) and [Khronos descriptor management](https://docs.vulkan.org/samples/latest/samples/performance/descriptor_management/README.html)
- Preserve availability, visibility, queue ownership, render order, fences and semaphores. Combining ordered CPU-side records does not permit merging submits or deleting image transitions. [Vulkan synchronization](https://docs.vulkan.org/spec/latest/chapters/synchronization.html) and [Khronos command recording guidance](https://docs.vulkan.org/samples/latest/samples/performance/command_buffer_usage/README.html)
- A cache header identifies vendor, device and pipeline-cache UUID. Translators additionally need versioned shader semantics and pipeline descriptions. Preserve specialization, floating-point precision and full shader keys. [Vulkan pipeline caches](https://docs.vulkan.org/spec/latest/chapters/pipelines.html) and [Khronos pipeline management](https://docs.vulkan.org/samples/latest/samples/performance/pipeline_cache/README.html)
- Android loads a Vulkan HAL with platform services. A compatible app-local loader must supply its own integration, private library directory and recovery route. The library file alone cannot replace Android’s public Vulkan API. [Android HAL model](https://source.android.com/docs/core/graphics/implement-vulkan) and [libadrenotools interface](https://github.com/bylaws/libadrenotools/blob/master/include/adrenotools/driver.h)

## Implementation and compatibility boundaries

The archived TurnipZ repository ends at commit `9873c52ce29cd9c4ddd524ad1a4840cba65c26a7`. The later Throughput QA3 work lived in its own build area. Its verified four-file patch and input hashes above identify that revision independently of Git. The new source archive supplies one complete patch against the official Mesa 26.3.3 source. The patch touches the ten files listed below. The entire build works without the application checkout.

### Shared changes for compatible Android hosts

| Area | Earlier work | 1.0.0 change and limit |
| --- | --- | --- |
| Graphics binds in `tu_cmd_buffer.h`, `tu_cmd_buffer.cc` and `tu_pipeline.cc` | Copied the full linked program into each recording buffer on each graphics bind. | Keep one read-only view of the final pipeline’s already linked program. The command buffer still owns mutable state, constants, dynamic offsets and snapshots. No graphics pipeline bind is discarded. |
| Constant preparation in `tu_pipeline.h`, `tu_pipeline.cc` and `tu_cmd_buffer.cc` | Reserved work by examining every graphics stage at draw time. The preamble path included ten words even for a stage with no inline uniform block. | Cache the immutable reservation and stage mask at final linkage after variant selection. The inline UBO emitter immediately returns for zero blocks. The bindless preamble emitter returns for a missing slot. Shared ranges remain separate and compute uses its bound shader. Only the size and active-stage selection move to link time. |
| Vertex input in `tu_cmd_buffer.cc` | Each partial bind allocated and encoded a complete buffer image. | Bind records the effective base and byte range, setting the dirty bit on a change or a newly covered binding. All partial changes before a draw produce one immutable snapshot of four words per binding. Null buffers become zero base and range. Changed strides follow the separate dynamic-state path even if the address does not change. |
| Descriptors in `tu_descriptor_set.cc` | Mesa switched on type per element. QA3 added a second path for selected simple FD740 writes. | One typed loop per write uses the existing encoders for both scalar and array descriptors, including dynamic buffers, texel emulation, acceleration structures, null descriptors and immutable push samplers. Byte-addressed inline uniform blocks retain their distinct padding path. Copies still follow writes. |
| Dynamic sets in `tu_cmd_buffer.cc` | A static set bound above dynamic sets could allocate and recopy an unmodified dynamic prefix. | Reuse is restricted to the same recording buffer and bind point when no dynamic descriptor was written and the entire prefix already fits. Any dynamic write or growth obtains a fresh allocation. The set-address update and hardware dirty state remain mandatory. |
| Shader cache in `tu_pipeline.cc`, `tu_shader.cc` and `tu_device.cc` | A partial cache hit could reinsert a resident object, taking the cache lock and potentially serializing it again. | Remember which stages the existing lookup acquired. Compilation still links all required stages. Only new binaries need insertion. Compile-required and compilation-failure paths release acquired references without destroying shared stages. Only complete application-cache hits set the corresponding feedback flag. |
| Submission in `tu_knl_kgsl.cc` | The first command entry needed a separate growable list allocation. | A submission contains four 32-byte command entries. Mesa’s dynamic array uses that storage first and can grow normally. A failed growth aborts before a partial submit. Empty waits and sparse binding remain separate. The larger fixed submit object costs 128 additional bytes even on a short or empty submit. |
| Tracing in `tu_tracepoints.py` | Each stage identifier used a mutable array argument. | The generator takes constant strings and copies all five identifiers into the trace record. No pipeline pointer reaches a deferred trace consumer. Trace enablement is unchanged. |

#### Bound-program lifetime

`tu_cmd_buffer_begin` sets an immutable, zero-initialized default for ordinary and internal command buffers. Each graphics rebind replaces that view. A compute bind preserves it and uses its own compute shader. A complete linked library copies its program into the final pipeline at `tu_pipeline.cc:2262`. Partial libraries follow final linkage, including safe constant variants. Neither route borrows temporary builder storage.

Recording uses the pointer only in the host process. The resulting stream contains encoded state and GPU addresses. `tu_CmdExecuteCommands` appends the secondary’s encoded streams, merges render-pass bookkeeping and marks the receiving state dirty. It does not acquire another command buffer’s program pointer. Nested execution follows the same rule. The generated trace file copies identifiers inline at `tu_tracepoints.cc:1115–1119`. Dropping a referenced pipeline invalidates the affected recorded commands under the [Vulkan object lifetime](https://docs.vulkan.org/spec/latest/chapters/fundamentals.html) and [command buffer validity](https://docs.vulkan.org/spec/latest/chapters/cmdbuffers.html) rules. Reset and re-record begin with the zero state again.

#### Cache boundaries

`tu_device_get_cache_uuid` incorporates the namespace `MubEmu Turnip 360/1.0.0` alongside Mesa’s build ID, chip, trap base, compiler settings and other existing inputs. This separates this release’s caches even if a host overrides the normal build identifier. Mesa’s own cache management and limits remain in place. Hosts still need to distinguish different guest shader translators and pipeline descriptions. A newly isolated cache can cost extra compilation on first use.

### FD740-only recording and render policy

The Android KGSL target applies these changes to chip ID `0x43050a01`. The other FD740 table entries and FD740v3 IDs do not satisfy this comparison. All paths use ordinary Vulkan state. QA3’s title and version probes, frame-size checks, environment gates, counters for individual scene signatures and diagnostic logs have been removed.

- A complete draw-state restore can establish knowledge of fixed empty tessellation and geometry stages. The matching test checks the device’s immutable empty shader addresses, lengths of two, three and two words respectively, and a disabled geometry binning group. A match avoids four three-word groups. Active shader loads and descriptor preloads are always retained. Repeated disabled constants, descriptor-load and fragment-parameter groups can each avoid three words. Scope loss cancels tracking. A secondary merge invalidates the recorded proof. A new pass starts empty.
- When descriptors and draw state are adjacent, `tu6_draw_common` can keep the descriptor base first and share one packet header. The path checks stream capacity and packet boundaries, excludes conditional streams, breadcrumbs, full restores and intervening MSAA or fragment-data writers. A pipeline transition qualifies only when preamble loading is disabled and the fragment parameter offset is zero, which selects the emitter’s immediate return. The normal separate emission remains available everywhere else.
- `tu_autotune.cc` considers a direct depth pass only after the ordinary bandwidth algorithm has a render-pass context and chooses GMEM. Existing early decisions, forced modes, profiling, preemption policy and explicit modifiers retain precedence. The rationale is possible binning and tile replay work for a geometry-heavy subregion. Direct rendering may instead increase external bandwidth. No measured crossover is claimed.

The depth policy requires a one-time primary command buffer, a single ordinary subpass, one layer and one single-sample D32 float plus S8 attachment with both aspects loaded and stored. The area begins at the origin, spans the framebuffer width and covers between one quarter and one half of its height. It excludes pending effects identified in the pass state, including transform feedback, tessellation, tracked queries, feedback loops, predication, resolves, fragment density and forced render modes.

Only ordinary direct triangle-list draws of nonzero size are counted. There must be 180 to 640 draws, at most one non-indexed, and 240,000 to 1,199,999 submitted index or vertex elements after instancing. The aggregate must be divisible by three and average at least 1,024 elements per draw. Unknown or merged totals disqualify the pass. A 64-bit intermediate and saturation prevent the product from wrapping into the eligible range. The fine-grained eligibility decision happens once per pass. The driver never drops any depth or stencil load, store, draw or resolve.

### Integration boundaries and tradeoffs

| Workload | Potentially relevant standalone work | Work that still belongs elsewhere |
| --- | --- | --- |
| Open-world, racing, heavy geometry or dense character scenes | Reduced graphics bind copies, deferred vertex snapshots, FD740 group filtering and eligible depth passes | Visibility, guest draw ordering, alias tracking and geometry conversion |
| Unreal Engine 3-style materials, fighters and frequent shader permutations | Array writes, partial cache handling and precomputed stage masks | Guest shader translation, equivalence of permutations and host pipeline descriptions |
| Effects, particles and texture streaming | Fewer snapshots for repeated binds and fewer unnecessary dynamic copies | Texture conversion, filtering choice, residency policy and upload completion |
| Repeated render-to-texture, post-processing and mixed compute | Local command storage and fewer adjacent packet headers | eDRAM state, resolve dependencies, image transitions and graphics/compute scheduling |
| Presentation and frame generation | Existing KGSL submission and synchronization contracts | Swapchain pacing, frame generation quality, optional interpolation, display refresh and user preferences |

No game compatibility follows from this table. A workload with no redundant binds or partially cached stages can get no reduction from those changes. Multi-layer, color, multisample and dynamic rendering passes retain the ordinary mode selection. This pass leaves NIR lowering, IR3 optimization, register allocation, scheduling, instruction hazards and numeric precision unchanged. Preserving shader keys, texture layout, image ownership, barriers, semaphore waits and fence signals is necessary for correctness. This build introduces no new extension, unrestricted cache, global synchronization shortcut or frame-rate mechanism.

## Static evidence

Two independent clean source trees produced the same stripped HAL SHA-256. These observations cover the configured ARM64 Android build only.

| Item | Throughput QA3 | MubEmu 1.0.0 |
| --- | ---: | ---: |
| Ten corresponding source files, LF-normalized bytes | 1,274,616 | 1,270,943 |
| Same files, lines | 33,614 | 33,506 |
| Stripped ELF bytes | 13,930,032 | 13,940,856 |
| `tu_program_state` bytes | 10,096 | 10,104 |
| `tu_pipeline` bytes | 10,800 | 10,808 |
| `tu_cmd_state` bytes | 12,744 | 2,656 |
| `tu_cmd_buffer` bytes | 53,896 | 43,808 |
| `tu_render_pass_state` bytes | 88 | 88 |
| `tu_kgsl_queue_submit` bytes | 88 | 216 |
| `tu_CmdBindPipeline` AArch64 function bytes in the object file | 2,896 | 2,856 |

The source counts include exactly the ten paths in `source.json`, including unchanged upstream versions where QA3 had no modification. The source archive’s `layouts.json` records the comparison. Clang 21.0.0 in NDK r29 emitted the type layouts using the corresponding Meson compiler arguments with `-Xclang -fdump-record-layouts -fsyntax-only`. In `llvm-objdump -dr`, the old graphics bind loaded the size 10,096 at offset 0x1b8 and called memcpy at offset 0x1c0. The new function has no memcpy relocation. The smaller host record is a 10,088-byte reduction per command-buffer object. Process memory, allocation counts, GPU cost, temperatures, throughput and actual frequency of these branches were not measured.

| Verification | Result |
| --- | --- |
| Implemented | The release patch is an independent, ten-file Turnip change. Its SHA-256 is `829e98b93fe27d3887948e5bd5a6ceeac149048e6aec6c489108aecb24a09ae6`. |
| Compiled and linked | Meson’s Android release target, NDK r29, API level 31, ARM64, KGSL. Build ID `6538cb3ffb8d9f7fe36498c946dcdcc2855bb16c`. Mesa’s cross-build TLS dialect warning and the pre-existing register-builder deprecation at `tu_cmd_buffer.cc:2259` remain. |
| Static ELF inspection | Four load segments aligned to 16 KiB, non-executable stack, RELRO, no writable-executable load segment, RPATH, RUNPATH or text relocation tag. HMI is the sole public export. See [Android page-size guidance](https://developer.android.com/guide/practices/page-sizes). |
| Static symbol review | 232 strong names match the NDK API 31 platform surface. Three additional imports match Mesa's Android platform declarations. They are AHardwareBuffer_getNativeHandle, hw_get_module and sync_wait. 1,881 weak imports remain. Stripping preserves the dynamic symbol surface. This cannot establish actual firmware symbol availability. |
| Static package review | Schema-v1 metadata and four flat regular-file entries. A complete archive read-back checked CRCs and byte identity. The build receipt and release README carry the precise version and SHA-256 values. |
| Runtime unverified | No driver execution, dynamic loading, Vulkan calls, device access, compatibility suite, workload replay, performance or stability tests. This was an explicit project requirement. |
| Out of scope for the driver | Host selection, recovery UI, Android application packaging, visual validation, translated guest behavior and player-facing presentation features. |
