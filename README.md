# Lollipop Native

An unofficial Android port of *Lollipop Chainsaw* for the AYN Thor.

**[Download the 1.1.0 APK](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/Lollipop-Native-1.1.0-arm64.apk)** · [Release notes](https://github.com/mubemu/Lollipop-Native/releases/tag/v1.1.0)

## First setup

1. Install the APK. Keep your Xbox 360 ISO on the microSD card.
2. Open Lollipop Native, choose **Select ISO** and pick the file. Leave the app open while it builds the game on your Thor.
3. Choose **Play game**.

You'll need the supported USA/Europe disc image, 6 GiB free on the card and 1.5 GiB free on the device. No PC is required. Setup time on the Thor is unverified.

<img src="UI-previews/setup.png" width="640" alt="First setup menu with Select ISO highlighted">

Updating from 1.0.0? Export a backup in **Saves**, then install the APK over your current version. If the menu shows **Build game**, it can use the files already on your card.

## Graphics driver

The APK includes **MubEmu Turnip 360**, a custom Vulkan driver based on Mesa Turnip 26.3.3 for Adreno. Choose **Drivers → Automatic** to use it on the Thor or **System** to use Android's driver. This setting applies only to the game.

[Setup and controls](docs/guide.md) · [Menu previews](UI-previews/) · [Source and build instructions](BUILDING.md) · [Credits](THIRD_PARTY_NOTICES.md)
