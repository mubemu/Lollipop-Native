# Setting up Lollipop Native

Install the [ARM64 APK](https://github.com/mubemu/Lollipop-Native/releases/download/v1.1.0/Lollipop-Native-1.1.0-arm64.apk) on the AYN Thor. It requires Android 12 or newer, an ARMv8.2-A processor with dot-product support, Vulkan 1.1 and removable microSD storage. The game and optional Lossless Scaling data are yours to supply.

## Disc and storage

Use your own unmodified USA/Europe Xbox 360 ISO. This build accepts one disc revision. Its size is 8,738,846,720 bytes and its SHA-256 is `b4b39feeed07d709405ab26765e90ac7104689859ff2f1be136c28b2a7397eb7`.

Keep the ISO in a folder you can open on microSD. Leave 6 GiB free on that card in addition to the image, plus 1.5 GiB of internal storage for the build. The app reads the ISO without changing it.

1. Open **Select ISO** and choose the image on the card.
2. Keep the app open and leave the card inserted. Setup checks the disc, installs the data and compiles the game. The file counter shows compilation progress.
3. Select **Play game** when the menu returns.

Use **B** or **Pause setup** to stop. If the disc import was interrupted, select the same ISO again. If the files are installed, select **Build game**. The app checks completed work before reusing it. **Settings → Game storage** shows the last completed session time. Setup time on a Thor is unverified.

## Updating and saves

Choose **Saves → Export backup** and keep the ZIP outside the app folder. Install the new APK over 1.0.0. Uninstalling can erase local progress and files on the card. A matching 1.0.0 installation can go straight to **Play game**.

**Saves → Import from Xendroid** accepts an accessible profile or `565707D0` folder. If Android hides the folder, use a ZIP export or a copy at `LollipopNative/saves/Xendroid.zip` in the card's app files. You can also import a single `AshGame.sav`. Review the proposed replacement and confirm. **Restore previous save** lets you undo an import.

## Controls

Use the D-pad or left stick to move, **A** to select and **B** to return. Change a setting with left or right and press **Start** to apply. During play, tap **Frame settings** on the lower screen. Some firmware reserves the AYN hardware shortcut.

With [Cocoon](https://cocoon-shell.com/news/cocoon-2-1-beta/) set as Home, choose **Add to Cocoon** and confirm the pin request. If pinning is unavailable, check Cocoon's Android shortcuts list.

## Graphics and frame generation

**Graphics** offers 720p or 540p and native 30 or 60 FPS targets. For the bundled Adreno driver, use **Drivers → Automatic**. Use **System** to switch back. See the [driver guide](../MUBEMU_TURNIP_360.md).

For optional 2× frame generation, place compatible `Lossless.dll` data from your own [Lossless Scaling](https://store.steampowered.com/app/993090/Lossless_Scaling/) installation in the following folder on the card.

```text
Android/data/io.candy.fableport/files/LollipopNative/arm64/
```

The game can run at its native rate without this file. Generated frames do not advance gameplay. Try a native mode if fast turns leave trails.

## Troubleshooting

- **ISO unavailable** — Use the Android file picker to select the original image on the inserted card. A compressed archive or cloud placeholder won't work.
- **Game files incomplete** — Check that the correct card is mounted. Back up any manually copied game folder before moving it aside for a clean import. Leave the saves folder in place.
- **Build interrupted** — Check internal storage, close other demanding apps and retry from the menu. Completed objects are checked before reuse.
- **Startup interrupted** — The app can switch to the system driver for recovery. Check **Drivers** before the next launch.

When reporting a problem, include the app version, Android version, device, driver and the last setup stage you saw. Keep disc images, compiled game files and saves private.
