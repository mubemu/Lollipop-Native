# Lollipop Native 1.0 · Companion and menu review

## Scope

The companion and frame controls passed **21 offline tests** with **43 Android UI renders**. The final launcher fixture passed **7 tests** and produced **23 additional renders**. The review covered all 66 images, including four home screen widths. The controls were exercised with synthetic input, storage and a mock presentation display. The production UI source hashes matched the test receipts. No game, device, Vulkan runtime or custom driver was used.

The review used [Taste Skill](https://github.com/Leonxlnx/taste-skill/blob/main/skills/taste-skill/SKILL.md) for composition, typography and copy. [Impeccable](https://github.com/pbakaus/impeccable/blob/main/.agents/skills/impeccable/SKILL.md) informed the native Android checks for hierarchy, focus, touch targets, contrast, recovery and adaptation to different screen sizes.

## Lower display

| State | What the player sees | Review finding |
| --- | --- | --- |
| Startup | Candy artwork, compact wordmark and current task | The artwork identifies the application while the text explains the work in progress. |
| Main menu | Controller illustration, selected action and context from the launcher | The lower display follows the selection without duplicating the upper menu. |
| Preparation | Disc illustration and preparation instructions | The upper display owns the progress value so the screens cannot disagree. |
| Gameplay | Facing arrow, nearby coins and zombie groups, optional health, gauge and frame rates | The larger arrow remains visible under a central contact. Groups have a distinct silhouette. Lollipop pickups stay hidden. |
| Standby | Facing arrow and an explanation of when contacts appear | An expired sample clears the contacts. Missing HUD data alone never indicates pause. |
| Paused | Pause bars and a return instruction | This state follows the Android activity lifecycle. The app has no verified signal for the game's own pause menu. |
| Settings | Sliders, selected setting and an optional cancel action | The single action sits in the center and states that pending edits will be discarded. |
| Exit | Return arrow and closing message | Live scanning stops immediately. The scene is visible only while the activity still has a presentation. |

The artwork and live contacts use separate Android drawing layers. An unchanged sample does not request a redraw. A static screen dims after 90 seconds and a touch or scene change restores it. Health starts hidden. The separate FPS button remains reachable when counters are hidden.

The companion requires one eligible, powered secondary display on an AYN Thor. Tests covered no display, an unrelated display, two matching displays, private displays, power changes, disconnection, resumption and a failed feed. Launcher screens do not allocate a game mailbox. Leaving gameplay stops the live feed and its callbacks.

## Frame settings

Two tabs keep four rows in view. **LB** opens Output and **RB** opens Motion. The D-pad and stick move between choices, and a held stick must return to neutral before another move. **B** cancels, **X** selects defaults and **Start** applies. Touch uses the same actions. Tests covered an interrupted gesture, unsuccessful changes, guard rollback, delayed readiness, and reopening the panel with accepted values.

The quick panel reads its defaults and shared labels from `PlayerOptions`. With the required LSFG data present, the default requests 30 game FPS, 2× generation, Synced pacing, 25 ms lead, 100% flow, Quality motion, Normal history and trail guard. The native 60 FPS option remains available. The guard control stays unavailable until its pass is ready. Launch settings remain the place to configure the guard before it is ready.

The target and counters have different meanings. **Game** counts each new original publication once after successful presentation submission. Repainting the UI does not increase this count. **Generated** counts accepted midpoint submissions. **Submitted** sums the displayed rates. A midpoint can contain areas held by trail guard. These counters cannot establish unique visible frames, display cadence or input latency. The previews use scripted availability states and dashes for rates. They contain no measured FPS results.

The compact panel reserves at least 48 dp per control in the tested 640 × 360 dp landscape fixture. The foreground and background palette pairs used for controls have calculated sRGB contrast ratios of 5.09 to 1 for ink on raspberry and 9.34 to 1 for soft text on plum. Focus also uses a stripe and a filled selection. The frame readout is available to accessibility services on demand.

## Independent upper menu review

| Screens | Findings |
| --- | --- |
| Home and setup | The shorter setup instruction now fits at a comfortable size beside both controller prompts. The primary action, status strip and Cocoon shortcut fit at 960 × 540, 1280 × 720, 1600 × 720 and 1920 × 1080. The selected row has a stripe, filled background and arrow. |
| Graphics and frame generation | The current value and its explanation remain distinct. Standard anti-aliasing is visibly locked while LSFG is selected. The missing-data page explains the 30 FPS fallback. The startup message points to About → Frame generation for setup details. |
| Drivers and driver information | The selected item, next launch and last confirmed session are separate. The ordinary driver hint no longer implies an interrupted startup. The shorter Automatic label leaves clear space for the driver name. The information page explicitly marks runtime performance as unverified. |
| Save data, Xendroid and confirmation | Local and temporary modes now carry an explicit Active label. The interrupted-import screen separates Resume and Discard. Its confirmation explains replacement and backup effects, with Cancel selected. Unavailable exports remain visible in a muted color. |
| Settings, About and Cocoon | Display changes state when they are saved. The external shortcut has a separate icon and placement. Its help page describes the Android Home app requirement. |
| Storage error, installation and exit | The storage error gives a corrective action. Installation now displays a single percentage, progress bar, stage, file count and transferred size. Exit and settings restoration both default to Cancel. |

No clipped headings or overlapping controls appeared in the final launcher renders. The upper menu scales with available space. Its densest nine-row recovery page allows about 60 pixels per row at 1280 × 720. On a 640 × 360 dp viewport this would be about 30 dp, below the 48 dp touch target. Controller navigation remains available. The launcher limits font scaling to 120%. Hardware screen-reader behavior, phone-specific insets and actual OLED dimming require device verification.

## LSFG source and build review

The source fragment contains the Android adapter, timing and cache overlays, two local GLSL compute shaders, build instructions and the upstream GPL and Android notices. It excludes game content, proprietary resources, generated title code, driver binaries, device data and local build outputs. A file inventory found 29 text files and no machine-specific paths.

The preparation script fetched the [public Android fork](https://github.com/Deemo385/PPSSPP-LSFG-Android/commit/b2c37b9e4381c4b03049cd98878bd8bbaaa9fada) at its fixed revision and verified all 70 selected files. An offline verification repeated the manifest check. The released cache overlay checks the same SDK cache header as the release patch. The Windows preparation script reads Git objects directly so long source paths do not trigger filename probing.

A separate clean build used the verified public objects and three SDK headers. Android NDK r29 produced the guarded ARM64 archive for API 31. Static inspection confirmed 11 adapter definitions, a complete whole-archive link, shared libc++ and no direct dependency on the Vulkan loader. All nine generated inputs checked against the local release build were byte-identical. These comprised four C++ units, one header, two compiled compute shaders and their two generated include files. No linked output ran. These results establish source and link compatibility only.

## Reproduce the UI checks

Run the following from the project root with the offline Android and Robolectric test dependencies available.

```text
python -B fable-port/app/tests/launcher/radar.py --presentation --label review
python -B fable-port/app/tests/launcher/release.py review
```

The companion fixture compiles only the UI, settings, brand and small record classes. The launcher fixture adds the menu, save and shortcut classes with synthetic dependencies. Both use production fonts and write to private test directories. The tested lower layouts are 1240 × 1080, 1080 × 1240, 960 × 720 and 720 × 720. Upper quick settings were rendered at 960 × 540, 1280 × 720 and 1920 × 1080.
