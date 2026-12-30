# Lollipop Native 1.0.0 verification

**Installed on an AYN Thor and left closed.** Android accepted the in-place update. The installed base APK and the installer on microSD had the same SHA-256 as the signed release. The separate module on the card matched the linked ARM64 file. No launch, gameplay, driver load, replay, frame capture, benchmark or system-setting change was performed during this release check.

## What the evidence establishes

- **Implemented** means the shipped source, documentation or user-facing behavior exists. Some UI and file handling paths were also exercised in synthetic tests.
- **Compiled** means the code compiled or linked for the target. **Statically verified** means source, binary, signature or digest inspection established the specific property.
- **Runtime unverified** applies to all game, GPU, driver and on-device interaction claims regardless of build status. Installation success alone establishes package acceptance.
- **Blocked** applies to live performance, frame-quality, driver stability, heat and gameplay checks under the no-run restriction. These are deliberately absent. A guaranteed 60 FPS or a guaranteed speedup cannot be inferred.
- **Not applicable** covers bundling a game image, game module, proprietary interpolation data, private key or device-specific shader cache. The owner supplies private inputs. The only partial cleanup item below concerns broad diagnostic removal.

## Measured build and installation facts

| Check | Result |
| --- | --- |
| Package | `io.candy.fableport`, release code 100, minimum API 31, target 35, ARM64, landscape, non-debuggable, zero requested Android permissions |
| Signed size | 9,390,108 bytes, compared with 6,366,325 bytes for F47 |
| APK SHA-256 | `5057ae348477c742b47f92b97a7ec2f76b0a5813e03acea805be678f71587724` |
| v3 signer certificate SHA-256 | `04108d8b2115af0051f7ae54a1b3770f24d87bd89f6222223f5ac35fbe2e4877` |
| Local module | 49,354,096 bytes. SHA-256 `acf2d7b5b45558e1d7316206603680e3ad28e044329413cd9b1aa41611ab7c14` |
| APK inventory | 25 application payloads plus 3 signature-related ZIP entries. Eight native runtime libraries and one driver asset. No nested APK or game module. |
| Driver HAL | 13,940,856 uncompressed bytes. SHA-256 `7d346e7d60734989515a7f126af348a314f6ca4ea2ac1ab6979a44289dda266a` |
| Generator and compiler | Host generator step 19.510 s. Separate fresh ARM64 archive stage 130.984 s using four workers, including header, units and archive. These are host build measurements, not an end-to-end install time. |
| Code generation | 215 generated units, 216 compiled archive members, 81,577,142 archive bytes. 51,385 mapped entries comprise 51,102 local entries and 283 imports. |
| Imports | 168 kernel and 115 XAM imports resolve to 239 exports, 40 stubs and 4 hooks. No missing exports in the audit. Stub behavior and complete game compatibility remain unverified. |

## Independent reproductions

1. Restored the pinned SDK and 17 submodules into a clean tree and configured the release with CMake. All 1,356 expected SDK source files matched under LF normalization. All 764 non-PCH compilation inputs matched. The other 11 generated entries are precompiled-header units. A second restore inside a Git checkout verified the patch guard. The shader cache identifier was `9aa194de49a00be145a0b4ed07c46703d50236d2cf543175be97708b9f26878a`.
2. The first packaging reproduction reused the release’s compiled native libraries and paired module. It rebuilt the Java and resource payloads and matched all 25 file digests. The unsigned aligned APK matched its build receipt, SHA-256 `ff00a1e3bd4e8f9b4e35659c5bb8f477a50dae72fd7b7f70b3adcf514618a8c1`. This was not an independent full native rebuild.
3. Separately, a clean build of the guarded interpolation adapter checked 70 source inputs, 11 exported adapter functions and nine generated inputs. Static comparison across 31 objects matched the executable and loadable sections. Debug metadata differed.
4. The clean export repeated seven launcher tests and 21 companion and panel tests. The fixtures produced 23 and 43 isolated renders respectively. The [preview gallery](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/UI-previews/README.md) contains selected examples. These tests exercise synthetic data and displays. They cannot establish hardware input or compositing behavior.

## Acceptance checklist

| # | Requested item | Status | Evidence or limit |
| --- | --- | --- | --- |
| 1 | Application named Lollipop Native | Statically verified | Manifest, packaged application label and shortcut labels agree. |
| 2 | Version 1.0.0 | Statically verified | Version code 100. Previous installed version code 47. |
| 3 | Improved original application icon | Implemented | New vector geometry, adaptive layers, monochrome asset and mask proof. |
| 4 | Improved original wordmark | Implemented | Outlined lettering and separate horizontal, stacked and compact artwork. |
| 5 | Redesigned main menu | Implemented | Controller-first home, error, setup, settings and confirmation renders. |
| 6 | Redesigned secondary display | Implemented | Two-screen states, power changes and fallback exercised with fixtures. |
| 7 | Consistent settings interfaces | Implemented | Shared menu styling, focus behavior and validated option model. |
| 8 | Taste Skill principles applied | Implemented | Composition, typographic hierarchy and copy passes. See design review. |
| 9 | Impeccable critique completed | Implemented | Separate critique and revision passes with size and recovery checks. |
| 10 | Generic AI design patterns addressed | Implemented | Original illustrated cover, legible action hierarchy and reduced repeated decoration. |
| 11 | Save management redesigned | Implemented | Local and temporary modes, Xendroid selection, ZIP/SAV operations, backups and recovery. Synthetic checks only. |
| 12 | Diagnostics removed | Partial | Player-facing diagnostics and probes removed. Some upstream developer flags and error logging remain. |
| 13 | FPS counter retained | Implemented | Optional lower-screen readout, with original and midpoint accounting. |
| 14 | 1280 × 720 resolution | Statically verified | Default scene setting. 960 × 540 remains selectable. |
| 15 | Film grain disabled | Statically verified | Default off. Explicit saved choices can override. |
| 16 | Depth of field disabled | Statically verified | Default off. Explicit saved choices can override. |
| 17 | Standard anti-aliasing | Statically verified | Default Standard. The generation path selects Standard. |
| 18 | Standard character detail | Statically verified | Default Standard with optional High. |
| 19 | Lower display enabled | Statically verified | Default on when the secondary display qualifies. |
| 20 | FPS counter enabled | Statically verified | Default on. Players can turn it off in Settings or on the lower display. |
| 21 | 30 FPS game target | Implemented, runtime unverified | Fresh base target. Real simulation cadence was not measured. |
| 22 | LSFG 2× enabled | Implemented, runtime unverified | Selected by default. Requires the verified owner resource and a supported presentation path. |
| 23 | Synced pacing | Implemented, runtime unverified | Default synced. Low latency remains selectable. |
| 24 | 25 ms present lead | Implemented, runtime unverified | Default lead selection is 25 ms. Actual end-to-end delay was not measured. |
| 25 | 100% flow scale | Implemented, runtime unverified | Default optical flow input scale. |
| 26 | Quality motion | Implemented, runtime unverified | Default motion profile. |
| 27 | Normal history | Implemented, runtime unverified | Default history selection. |
| 28 | Trail guard enabled | Implemented, runtime unverified | Default enabled. Residual trails have not been assessed. |
| 29 | 60 FPS presented output target | Runtime unverified | Configured 30 plus 2× target. No physical scanout or sustained FPS measurement. |
| 30 | Native 60 FPS option retained | Implemented, runtime unverified | Selectable. Guest timing bounds may require restarting the title. |
| 31 | Original custom driver located | Statically verified | Turnip 360 Throughput QA3 retained as the prior source baseline. |
| 32 | Driver source revision identified | Statically verified | Mesa 26.3.3 plus local changes, with upstream and patch hashes in the driver report. |
| 33 | Xbox 360 graphics architecture researched | Statically verified | Xenia, Vulkan and Freedreno primary references in the architecture reports. |
| 34 | Command processing optimisation addressed | Compiled | PM4 constant write comparison preserves valid data under explicit conditions. |
| 35 | eDRAM optimisation addressed | Compiled | Guarded ownership-prefix reuse and resolve bookkeeping. No measured bandwidth figure. |
| 36 | Shader translation optimisation addressed | Compiled | Changed lookup, stage reuse and persistence paths. Retained shader precision and math. |
| 37 | Texture translation optimisation addressed | Compiled | Changed resource tracking and texture-related work. No fidelity reduction or format substitution claimed. |
| 38 | Vulkan driver optimisation addressed | Compiled | Pipeline program access, descriptors and KGSL submission storage changed. |
| 39 | Adreno-specific optimisation addressed | Compiled | Adreno-specific state guards and packet handling. Loading on device is unverified. |
| 40 | Cross-game workload optimisation addressed | Compiled | Changes cover common Vulkan patterns. No other title was run or certified. |
| 41 | Driver named MubEmu Turnip 360 | Statically verified | Metadata, driver ZIP and app labels agree. |
| 42 | Driver bundled inside APK | Statically verified | Four driver assets. The packaged HAL matches the standalone ZIP. |
| 43 | Automatic driver selection implemented | Implemented, runtime unverified | 64-bit device allowlist plus retained preferences. A selection is not proof of loading. |
| 44 | Driver fallback implemented | Implemented, runtime unverified | System recovery, startup marker and first-original confirmation. Firmware behavior remains unverified. |
| 45 | Standalone driver package prepared | Compiled | Standalone ZIP with metadata, one ARM64 library, instructions and notices. |
| 46 | Independent driver source prepared | Statically verified | Mesa source, patch, build recipe, receipts and static checks in a separate archive. |
| 47 | No prohibited driver testing performed | Statically verified | Cross-compilation and static inspection only. No loading, replay, benchmarking or driver test. |
| 48 | Unnecessary code removed | Implemented | Retired production probes, obsolete launch settings and the unused engine tick entry. |
| 49 | AI-generated code slop addressed | Implemented | Removed duplicate status logic, dead paths and temporary release behavior. See code quality report. |
| 50 | Redundant systems consolidated | Implemented | Shared option defaults, atomic file handling and common UI components. |
| 51 | Development infrastructure cleaned | Implemented | Allowlisted export and ignore rules. Original development history and private backups retained separately. |
| 52 | GitHub repository prepared | Implemented | Source root, references, ignore rules, build guides and isolated UI previews prepared. |
| 53 | Existing application identity preserved | Statically verified | Same package and certificate. Android accepted an in-place installation. |
| 54 | Release APK compiled | Compiled | ARM64 Release build and linked title module. Java and resources recompiled from the clean export. |
| 55 | Release APK signed | Statically verified | APK v3 signature verified against its previous installation identity. |
| 56 | Static APK inspection completed | Statically verified | Manifest, Java resources, permissions, dependencies, ABI, archive inventory and digests checked. |
| 57 | Source archives prepared | Implemented | App, dependency and independent driver source packages. No owner executable or game module. |
| 58 | Documentation prepared | Implemented | Installation, build and relinking guides, graphics, driver, design and quality reports. |
| 59 | Required attribution included | Implemented | Upstream notices in APK and source, original licenses and component links. No legal certification implied. |
| 60 | Release checksums generated | Implemented | Release manifest covers distributed files except itself. |

## Residual risk

The three platform-dependent HAL imports and possible ambiguity in Turnip-to-Turnip fallback labeling are documented in [APK dependencies](APK_DEPENDENCIES.md). Dense menus on smaller screens, physical shortcut routing, on-device game saves, guest timing after a live rate switch, GPU synchronization under load and stability across titles require runtime evidence. See the [graphics report](GRAPHICS_ARCHITECTURE.md), [driver report](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/DRIVER_ARCHITECTURE.md), [design review](DESIGN_REVIEW.md) and [cleanup review](CODE_QUALITY.md).
