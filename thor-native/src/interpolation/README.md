# Android interpolation adapter

Use [LSFG_BUILD.md](../../../LSFG_BUILD.md) for dependency preparation, the guarded archive and SDK integration. This directory supplies a shared C ABI and a disabled fallback. The Android release also needs the pacing and cache overlays under `fable-port/title/probes/lsfg`.

## Runtime contract

One serialized presenter borrows an existing Vulkan 1.2 device, graphics and compute queue, swapchain and images. The release checks timeline semaphore and extended storage-image support, transfer source and destination usage, RGBA8 UNORM, and a supported presentation extent of 1280×720 or 960×540. FP16 requires shader float16 support. The timed path also checks the measured display period. Never infer these features from an opaque handle.

The host can provide a compatible, independently obtained user resource from app-private storage. This package contains no proprietary DLL, inference shaders, game files, driver or driver cache. No such input is needed to build. If initialization fails, keep normal presentation available.

The presenter seeds history with originals. In paired mode it submits an intermediate image and restores the original. A false return from the present API leaves the original waits unconsumed. A true return consumes them, so inspect the result without submitting the same waits again. An accepted intermediate submission is a separate count from engine frames. It cannot confirm physical display. Drain the device before destroying the adapter or retiring its swapchain.

## Source attribution

The public source manifest selects the [Android bridge](https://github.com/Deemo385/PPSSPP-LSFG-Android/tree/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada/Common/GPU/Vulkan/lsfg) and [lsfg-vk components](https://github.com/Deemo385/PPSSPP-LSFG-Android/tree/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada/ext/lsfg-vk) at the same commit. The Android fork credits [PPSSPP-nx 1.2.2](https://github.com/NaGaa95/ppsspp-nx/tree/c9e59705da8294e14540396a79a0510a19b752a9) and [lsfg-vk](https://github.com/PancakeTAS/lsfg-vk).

The upstream bridge and backend carry GPL-3.0-or-later identifiers. The [upstream Android notices](notices/ANDROID.md) and [GNU General Public License version 3](notices/LICENSE.md) are reproduced verbatim at this revision. The local adapters modify presentation timing, synchronization, cache persistence and optional midpoint correction through build-time overlays. These changes are separate from the retrieved upstream files. Keep the complete source, applicable notices and build instructions together when preparing a distribution of the combined code.
