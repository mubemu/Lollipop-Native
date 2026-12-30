# Lollipop Native 1.0.0 code quality

Removing profiling and trial code reduced the Android bridge from 24 build inputs to eight. The launcher and companion gained new controls. The bundled Vulkan driver accounts for most of the increase in APK size.

## Package and module

| Artifact | F47 bytes | 1.0.0 bytes | Change |
| --- | --- | --- | --- |
| Signed ARM64 APK | 6,366,325 | 9,390,108 | +3,023,783 (+47.50%) |
| Separate ARM64 title module | 49,403,720 | 49,354,096 | −49,624 (−0.10%) |
| Combined file sizes | 55,770,045 | 58,744,204 | +2,974,159 (+5.33%) |

The four compressed entries under `assets/drivers/` account for **2,879,180 bytes**, or 95.22% of the APK increase. They contain the Vulkan driver, license text, metadata and instructions. Fonts and the revised application notice add 160,844 bytes. DEX adds 14,037 bytes. The eight compressed application libraries shrink by 39,124 bytes. The remaining 8,846 bytes cover resources, signing and ZIP overhead.

Both APKs passed ZIP integrity checks. All four lengths and SHA-256 digests match their receipts. The title module is excluded from public distribution. Totals exclude game data, optional interpolation data, caches and installed copies.

## Source comparison

The baseline is F47 at Git commit `06a2df18b417`. The 1.0.0 column uses the release build inputs. Measurements count each UTF-8 file once after converting CRLF to LF. Comments and blank lines count.

| Input group | F47 files | 1.0.0 files | F47 bytes | 1.0.0 bytes | Change |
| --- | --- | --- | --- | --- | --- |
| Application Java | 10 | 18 | 175,886 | 209,968 | +34,082 |
| Importer Java | 5 | 5 | 31,087 | 31,087 | 0 |
| Direct bridge files | 8 | 8 | 53,154 | 37,492 | −15,662 |
| `runtime/thor.patch` | 1 | 1 | 1,432,364 | 1,473,482 | +41,118 |
| **Direct subtotal** | **24** | **32** | **1,692,491** | **1,752,029** | **+59,538** |
| Additional F47 bridge inputs | 16 | 0 | 76,660 | 0 | −76,660 |
| **Including those inputs** | **40** | **32** | **1,769,151** | **1,752,029** | **−17,122** |

Direct inputs grew 3.52%. Including F47’s external probe inputs, the measured set shrank 0.97% and went from 37,828 to 37,708 lines. The counts exclude generated code, upstream SDK and SDL trees, external title helpers, driver sources, packaging tools, resources, tests and documentation. Patch text includes deletions and context.

### Files reviewed and counted

- **Java** follows the two explicit source lists in `app/package.py`. The application classes common to both builds are `Card`, `LauncherActivity`, `GameActivity`, `SessionFiles`, `SaveTransfer`, `RadarModel`, `RadarView`, `ThorScreen`, `FramePanel` and `ThorShortcut`. The release adds `AtomicRecord`, `Brand`, `CocoonShortcut`, `DriverChoice`, `MenuArt`, `PlayerOptions`, `ReleaseMenu` and `XendroidFolder`. Both use the five importer classes `Disc`, `IsoIndex`, `IsoImport`, `IsoPicker` and `ImportFlow`.
- **Bridge** includes `build_bridge.py`, `entry.cpp`, `exports.map`, `hooks.cpp`, `launch.cpp` and `launch_config.h` in both builds. F47 also consumes `single.h` and `thor_late_tick.h`. Version 1.0.0 uses `streaming.h` and `streaming.py` instead.
- **Additional F47 inputs** under `title/probes` include `stream_budget.py` and the headers `crowd_import`, `crowd_probe`, `move_class`, `move_probe`, `query_spin`, `stream_budget`, `stream_churn` and `stream_grace`. The seven `radar-evidence` headers are `callback_model`, `contact_bridge`, `contact_model`, `contact_window`, `navigation_math`, `script_view` and `sdk_adapter`. Removal here means removal from production inputs.
- **SDK** counts the portable patch once. The [graphics architecture report](GRAPHICS_ARCHITECTURE.md) documents the separate review of the reconstructed renderer.

## Changes and dependencies

- `GameActivity` dropped the trial file parser, temporary save observer and one-second engine tick poll. Removing the `engineTicks` JNI binding cut the title module’s exports from nine to eight, matching both export maps. Radar and live presentation controls remain.
- The bridge dropped file-read profiling wrappers, contact sampling and combat instrumentation. The streaming policy can retain recently upgraded texture mip levels for up to 120 engine ticks within an 8 MiB budget. Queries retain the 25 µs backoff every fourth retry after the first eight attempts.
- `PlayerOptions` shares defaults and validation between the launcher and quick panel. `AtomicRecord` handles cross-process setting updates and driver receipts. `DriverChoice` separates the requested driver from the slot confirmed after a successful original-frame submission.
- `launch_config.h` replaces the trial preset parser with the production settings. The renderer reuses validated bindings and pipeline descriptions and batches eligible memory-export copies. The release GPU library drops `ThorPm4`, `ThorMaterial` and `ThorRetry` logging strings. Error handling and separate original and generated frame counts remain.
- All eight existing APK native libraries remain. ELF inspection found unchanged direct dependencies for each and for the title module. Six packaged libraries are byte-identical. The runtime and graphics libraries changed. The app loads the bundled driver separately when selected.

## Remaining technical debt

The 184-path patch still contains conditional diagnostics and title-specific profiles. SDK upgrades require a clean reconstruction and a review of these guards. Live rate changes can leave the guest’s startup smoothing bounds in effect. Driver loading depends on firmware access to Android platform symbols. Source, archive and ELF inspection leave gameplay, driver initialization, frame timing, thermals and visual parity unverified.
