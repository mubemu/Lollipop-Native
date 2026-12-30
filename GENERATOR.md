# On-device build

See the [player guide](docs/guide.md) for installation or [Building the Android app](BUILDING.md) for packaging the tools.

The APK contains the Android ARM64 translator, Clang and LLD 19.1.7, headers and the runtime bridge. The player provides the disc. Setup can run offline. No prebuilt game module is downloaded.

## From ISO to Play game

1. The Android picker opens the selected image read-only. The importer checks its layout and locates the executable. It checks the executable digest before starting translation.
2. The importer verifies the whole image and prepares the game data on the same microSD card. Translation can run alongside this work. Each copied file is read back and checked before the folder becomes active.
3. The translator produces C++ in app-private storage. The installer checks the translated files and prepares a shared precompiled header.
4. Clang compiles 215 translated units, an initialization unit and a streaming guard. The Android process adjusts concurrency from one to five jobs based on memory, power and thermal status. The compiler uses `-O2`.
5. LLD links a private ARM64 module. The installer checks its ELF layout, dependencies, exports, imports and load alignment. Both the data import and the compiled module must pass before the app records a successful install.
6. The app writes the resulting module to the game card, records its identity privately and stages a checked copy for loading. The volume, build recipe and executable identity must match. A recognized legacy 1.0.0 module remains supported.

## Resume

Setup retains completed translation and object files while removing temporary compiler inputs. It checks the build recipe and file digests before reusing prior work. A version change affecting tool binaries, flags, runtime or build logic invalidates the old recipe. Updating the UI alone does not require recompilation.

An installed game's directory names, relative file names, lengths and executable digest are checked before it can be used for a new build. This quick check does not repeat the whole ISO and asset verification performed during import.

## Measuring setup

For a clean timing, start with a fresh installation in an isolated test profile and a supported ISO. Log the device, card, Android build and free space. Measure from returning the selection to the launcher through **Play game** becoming available. **Settings → Game storage** shows the latest session time. A resumed build and an upgrade that reused a previous module are separate cases.

The target is under 15 minutes on the AYN Thor. That time is unverified. A desktop cross-build and isolated AArch64 tool tests do not establish handheld speed or game performance.

## Components

- [Android compiler package](fable-port/ondevice/toolchain/README.md)
- [Translator sources and notices](fable-port/ondevice/generator/SOURCE.md)
- [Linking and ABI checks](fable-port/ondevice/link/README.md)
- [Installer coordinator](fable-port/ondevice/java/io/candy/fableport/BuildSession.java)
- [Publication and resume checks](fable-port/app/src/io/candy/fableport/BuildReceipt.java)
