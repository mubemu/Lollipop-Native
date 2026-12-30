# Lollipop Native 1.0.0 design review

The first screen answers three questions. Can I play? Which save will I use? What will happen when I press **A**? The largest action changes from **Set up game** to **Play game** when the installation is ready. The strip under the logo shows storage and save mode. A separate footer carries the selected resolution, frame target, driver and controller prompts.

## Choosing the symbol

Three ideas were compared at the concept stage. Only the raspberry spiral went into illustration.

| Concept | Strength | Decision |
| --- | --- | --- |
| Lightning monogram | A sharp silhouette would suit the slanted lettering. | The initials gave little indication of the app name at launcher size. |
| Wrapped sweet | The twisted ends would make a distinctive wide mark. | A circular Android mask leaves less room for the center of a wide wrapper. |
| Raspberry spiral with a gold glint | The disc, angled stick and open spiral read together in a square. | Selected. The spiral survives in one color and the glint gives the full-color version a point of emphasis. |

![The spiral icon under circular, rounded-square and monochrome launcher masks](https://github.com/mubemu/Lollipop-Native/blob/0e7bdbd3ae6bc7b8a0466525bd4d0bcb16c5fb46/UI-previews/mask-review.png)

The artwork starts with eleven filled vector paths in `candy.json`. The exporter builds separate Android foreground and background layers, a monochrome themed icon, a 2048 × 2048 icon master, a compact symbol, a transparent stacked logo and horizontal lettering. The splash, lower-screen and repository artwork use the same symbol. The mask proof above is a static preview.

## A landscape menu for handheld play

The cover borrows its color and composition from candy wrappers and arcade print. A diagonal edge separates the illustrated raspberry field from the ivory menu. The halftone stays behind the illustration. On settings pages, the left side becomes a dark reading area for the current choice and its consequence. The right side keeps the list in place.

The selected action has a dark fill, a yellow stripe and a directional marker. A check mark shows which value is active even when focus moves elsewhere. The menu uses a 155 ms transition when Android animations are enabled. Controller prompts and touch actions share the same labels. **B** cancels edits, **X** restores the proposed defaults and **Start** applies them. Settings that save immediately say so.

## What changed after review

### First pass · Readability and consequences

The setup instruction competed with the buttons for footer space. Shorter copy lets it use larger lettering. The installation page repeated the same percentage with different precision. It now shows one percentage with the stage, progress bar, file count and size.

The original driver hint implied recovery on a normal launch. The revised page separates the next selection from the last confirmed session. Recovery wording appears when relevant. Local and temporary saves now carry an explicit **Active** label. A resumed import explains what happens to the current save and the previous backup before the player commits.

### Second pass · Focus and recovery

The lower-screen action originally read **Close settings**, which left the fate of pending edits unclear. It now reads **Cancel changes** and sits in the center. The quick panel uses the launcher’s button order and replaces **Direct** with **Low latency**. Present lead choices show 8.3, 16.7 and 25 ms. Output and Motion each fit four rows.

The final review checked normal and missing interpolation data, unavailable controls, interrupted imports, storage errors, exit and reset. Destructive confirmations open on **Cancel**. The frame settings distinguish the output target from submitted frames. If the required data is missing, the default falls back to 30 game FPS. No clipped heading or overlapping control appeared in the reviewed images.

## The lower display

Startup, menu selection, preparation, settings, pause and exit each have an illustration and a short instruction. Installation progress appears only on the upper display. During play, the facing arrow, gold coins and pink zombie groups have different silhouettes. Lollipop pickup markers are omitted. Health and the gauge are optional. Hiding the FPS readout leaves the control to restore it in place.

Static artwork and moving contacts use separate drawing layers. During play the companion checks for a fresh sample every 100 ms while contacts are visible and every 250 ms while idle. Stale contacts clear after 400 ms. The FPS readout updates about once a second when enabled. Static scenes dim after 90 seconds. Leaving gameplay stops the feed. Without an eligible second display, controls remain on the main screen.

## Verification and limits

| Offline Android fixture | Tests passed | Images reviewed |
| --- | ---: | ---: |
| Launcher, settings and recovery | 7 | 23 |
| Companion and quick panel | 21 | 43 |

The review covered landscape home screens from 960 × 540 to 1920 × 1080, including a wider 1600 × 720 layout, and four lower-screen formats. It used synthetic inputs and storage. No game or graphics driver ran. Submission counters cannot verify physical frame delivery, latency or image quality.

The quick panel retains 48 dp touch targets in the 640 × 360 dp fixture. The launcher's nine-row recovery page would allow about 30 dp per row at that size. Controller navigation remains available. Launcher font scaling is capped at 120%. Screen-reader behavior, physical cutouts and OLED dimming still need device checks. The pause display follows Android activity state. The game’s own pause menu has no verified signal.

## Artwork and type credits

The candy artwork, menu pictograms, controller symbols and companion illustrations are original vector and Android Canvas drawings. The wordmark outlines use Barlow Condensed Black Italic. Barlow Condensed ExtraBold labels the controls and Barlow SemiBold carries explanations.

The [Barlow Project Authors](https://github.com/jpt/barlow) provide the typefaces under the SIL Open Font License 1.1. The font sources include `OFL-Barlow.txt` and `OFL-BarlowCondensed.txt`. Software dependencies retain their separate notices in the app.
