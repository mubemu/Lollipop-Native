# Changelog

## 1.1.0 · 30 December 2026

- Added offline ISO setup on ARM64 Android. Translation and compilation overlap the disc import.
- Added pause and resume, a file counter and the elapsed setup time under Game storage.
- Kept support for the matching 1.0.0 installation, including its game module and saves.
- Simplified the upper and lower menus. Replaced the menu logo with a small text heading.
- Bundled the translator and dependency sources in one [source download](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/Lollipop-Native-1.1.0-Source.zip).

## 1.0.0 · 29 December 2026

The comparison baseline is development build F47, version code 47. This is the first 1.0 release. Earlier experiments are outside this release history.

### Application and presentation

- Adopted **Lollipop Native** for the app label, icon, splash, wordmark and interface. Retained `io.candy.fableport`, the prior signer, storage layout, existing choices and save paths. Version code advanced to 100.
- Replaced the development launcher and per-page layout rules with the new cover, shared menu, focus markers, titles and action prompts. Added controller and touch navigation, setup progress, confirmations, separate error and recovery states, and clear back actions.
- Added **Add to Cocoon** with default Home detection, a stable Play shortcut ID, existing-pin refresh, dynamic shortcut fallback and a direct launch request subject to the same startup checks.
- Reworked the companion layout, orientation handling, hidden-display behavior, map, gauge, health and quick settings. Removed the redundant radar heading and lollipop pickup markers. FPS visibility is independent of the map.
- Centralized validation of frame and graphics choices. Preserved existing explicit choices and added reset for graphics and frames. New defaults include 720p, standard AA and detail, film grain and depth of field off, lower screen and counters on.
- Retained 540p, native frame targets, optional generation, timing and motion controls. The default is 30 + 2× with synced pacing, 25 ms lead, full flow, Quality motion, Normal history and trail guard. The presenter distinguishes originals from accepted intermediate submissions. Unsupported frame-resource paths fall back to native rendering.

### Files and recovery

- Kept the read-only disc picker, matching executable checks, resumable file setup and separate, hash-verified ARM64 module. The launcher explains missing game files and frame-generation data.
- Separated local and temporary save modes. Added clearer import and export choices, Xendroid folder access through the Android picker and a microSD ZIP alternative.
- Consolidated staged writes, save and header validation, replacement confirmation, previous-save backup and interrupted-import recovery. Added safeguards against ambiguous ZIPs and multiple profiles.
- Kept the System option, migrated the previous custom driver selection and added the built-in driver slot, an automatic selection rule, integrity-checked staging, startup interruption recovery and a last-confirmed indicator. Optional third-party driver packages remain external.

### Runtime and graphics

- Regenerated the game’s local ARM64 archive, relinked the module against the updated Android runtime and checked all 283 console imports. Removed the unused engine tick export and release dependencies on desktop diagnostics.
- Reduced unchanged register and constant processing, redundant descriptor ranges, repeated pipeline lookups and duplicate storage notifications. Kept draw order and guest-visible synchronization.
- Refined attachment and resolve bookkeeping, shared memory tracking, and texture handling. Kept existing precision, guest clears and shader behavior. See [the graphics report](docs/1.0.0/GRAPHICS_ARCHITECTURE.md) for the conditions on each change.
- Added F47 as the first eligible portable recipe donor. Retained the validated 1,536-record limit, source identity checks and adaptive preparation. No prebuilt game-specific cache is distributed.
- Removed development probes, preset selection, capture controls and redundant status paths from the production interface. Retained necessary framework handling, recovery messages and error paths. [Code quality review](docs/1.0.0/CODE_QUALITY.md)

### MubEmu Turnip 360

- Continued the QA3 Mesa 26.3.3 source line and supplied a standalone package, pinned in-app copy, independent source archive and build instructions.
- Changed graphics pipeline program data access, precomputed constant space and stage usage, batched descriptor operations and avoided unnecessary copies of stable descriptors.
- Reduced repeated vertex input snapshots and redundant state emission. Retained capacity growth for longer command lists and original queue ordering.
- Reused stages on partial pipeline cache hits, separated release cache identity and guarded Adreno-specific shortcuts. [Driver architecture](DRIVER_ARCHITECTURE.md)

### Release engineering

- Added the verified standalone package check, Android resource and manifest inspection, ARM64 dependency checks, signing continuity checks, SDK restore instructions, clean source export and synthetic launcher and companion tests.
- Kept generated title code, disc data, frame-generation resources, signing material, captures and old builds out of the distributed source. Retained separate private rollback material.

All performance-related entries describe implementation changes. No timing, FPS or visual improvement is inferred from them.
