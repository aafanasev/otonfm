# Store screenshots

Generate the raw Play Store screenshots from code, frame and caption them with the editor in
`tools/store-screenshots`, and run both from a GitHub workflow before a release.

## Goals

- The same screenshots on every run, from data in the repository: no network, Firebase or player.
- Phone, 7" tablet and 10" tablet sets, in `ru` and `en`.
- One command for the raw captures and one for the framed export, the same locally and in CI.
- A workflow started by hand before tagging, and again when a release is published.

Not in scope: uploading to Play. The exported images are uploaded by hand for now.

## Screenshots

All of them use the Artwork theme (dark, with the artwork as the blurred background), which is the
app's default (`ThemeMode.DEFAULT`). The admin status is hidden on every screenshot.

| # | Name | State | Phone | Tablets |
|---|---|---|---|---|
| 1 | `01-idle` | Play button, default artwork, header logo hidden, Aurora winter scene behind, empty title and next track | yes | yes |
| 2 | `02-playing-sakha` | Pause button, Sakha track and next track, light artwork | yes | yes |
| 3 | `03-playing-english` | Pause button, English track and next track, dark artwork | yes | no |
| 4 | `04-chat` | The home screen of #2 with the chat sheet open over it, no pinned message | yes | no |

Every screenshot is taken in both locales, with the same tracks and chat messages in each. Only the
UI strings change between them ("Next", the chat input's hint). There is no `values-ru`, so `ru` resolves to the default `res/values`.

The track titles, the next tracks, the two artworks and the chat messages are supplied later. Until
then the code holds placeholders, each marked `// TODO(store-screenshots): ...` saying what goes
there. The artworks are image files in the test resources. Demo chat authors use the `yakutia`
flag, which is a drawable; other flags are emoji, which Robolectric may draw without a colour emoji
font.

### Behaviour these states rely on

- **Logo hidden on #1.** In portrait the header logo hides while the default artwork shows
  (`PlayerContent`). In landscape it always shows. So every device is captured in **portrait**.
- **Aurora on #1.** `WinterPlaceholder` starts on a random scene and changes it every 20 seconds.
  The screenshot needs a fixed scene at a fixed scene time, so `Background` takes the placeholder
  as a slot, and the test passes `WinterSceneContent(WinterScene.Aurora, time = { … })`. That skips
  `rememberSceneTime()` and the 20-second loop, whose endless frame loops would keep Compose from
  going idle.
- **Animations frozen.** The tests set `mainClock.autoAdvance = false` and advance the clock by a
  chosen amount before each capture:
  - The artwork drifts and tilts forever (`Artwork`). At time 0 it sits at its extreme (−6 dp,
    −1.5°), so the capture time is picked where it looks level.
  - Coil's `crossfade(true)` and the bottom sheet's slide-in must have finished.
  - `MarqueeText` starts scrolling long titles after about 1.2 s, so the total advance stays below
    that, or the demo titles are short enough not to scroll.
- **Status bar space.** Robolectric draws no system bars and gives no insets, so the top bar would
  sit under the frame's camera. The tests pad the top by a status bar's height (24 dp).

## Design

Three ways were considered:

| | How | Keeps |
|---|---|---|
| A | Instrumented test of the real app on emulators (Gradle Managed Devices) with fake data sources | Real app and system bars; needs fake repositories and ~20 min of emulators |
| B | Google's Compose Preview Screenshot Testing: `@Preview`s rendered by layoutlib | No emulator, no fakes; **can't capture dialogs or popups**, and the chat is a `ModalBottomSheet`, which is a dialog window |
| **C** | **Roborazzi on Robolectric: JVM tests compose the stateless screens with demo values** | **No emulator, no fakes; captures every window, so the chat sheet is included** |

**C is chosen.** B was the first choice, but it can't render the chat sheet. C keeps B's approach
(composables with plain values, no fake data layer) and runs as a JVM test.

- Robolectric draws with Android's real graphics (`@GraphicsMode(NATIVE)`).
- `captureScreenRoboImage()` captures every window, including the bottom sheet's.
- No system bars are drawn; the editor puts each capture in a device frame.

### To try before PR 2

These are expected to work but haven't been run here. A short trial (one test, one device) checks
them first:

- **Blur and shadows.** `Modifier.blur` uses `RenderEffect`, and it and elevation shadows need
  Robolectric's hardware rendering (`robolectric.pixelCopyRenderMode=hardware`). Without it the
  artwork background comes out unblurred.
- **`captureScreenRoboImage()` includes the `ModalBottomSheet` window and its scrim.**
- **Firebase stays off.** The tests use `@Config(application = Application::class)`, so
  `OtonFmApplication` doesn't start Remote Config. `FirebaseInitProvider` may still run from the
  manifest; none of these composables touch Firebase, so it should be harmless.
- **Montserrat and the Sakha letters render.**

### Setup

- **Dependencies:** Roborazzi (1.82.0, the Gradle plugin and `roborazzi-compose`), Robolectric
  (4.18.1), `ui-test-junit4` for `testImplementation` (today it's only `androidTestImplementation`)
  and `coil-test`. Coil is on 3.6.3 and `coil-test` on 3.7.0, so Coil is bumped with it.
- **Gradle:** `testOptions.unitTests.isIncludeAndroidResources = true`, so Robolectric loads fonts,
  strings and drawables; a test `maxHeapSize` of about 2 GB.
- **SDK and JDK:** Robolectric runs at `targetSdk` (36) by default, and SDK 35 and later need JDK
  21, while CI uses 17. The tests pin `sdk = 34` in `app/src/test/resources/robolectric.properties`,
  so CI keeps JDK 17. The layouts don't depend on the SDK level.
- **Images:** the tests have no `SingletonImageLoader.Factory` (the plain `Application`), so they
  set an `ImageLoader` with `FakeImageLoaderEngine` through `SingletonImageLoader.setUnsafe`, with
  an immediate dispatcher so images are in place before the capture. It maps the demo URIs to the
  test images; nothing touches the network.
- **Device × locale:** `@Config` can't be parameterized and the compose rule starts its activity
  before `@Before`. A rule chained before the compose rule calls
  `RuntimeEnvironment.setQualifiers` for each case, with `port` in the qualifiers, because
  `PlayerContent` checks the orientation.

### Devices

The raw captures match the editor's device frames, which crop from the bottom
(`objectFit: cover`, `objectPosition: top`). A capture with a different aspect loses its bottom,
which is where the play and chat buttons are. Play's size rules apply to the editor's export, not to
the captures.

| Folder | Frame aspect | Qualifiers | Capture | Editor export |
|---|---|---|---|---|
| `phone` | 9 : 19.5 | `w360dp-h780dp-port-xxhdpi` | 1080 × 2340 | 1080 × 1920 |
| `tablet7` | 5 : 8 | `w600dp-h960dp-port-xhdpi` | 1200 × 1920 | 1200 × 1920 |
| `tablet10` | 5 : 8 | `w800dp-h1280dp-port-xhdpi` | 1600 × 2560 | 1600 × 2560 |

Play's rules, to check against the Play Console help when uploading: PNG or JPEG without alpha
(the editor writes opaque RGB), each side 320–3840 px, the long side at most twice the short side,
and for tablets at least 1080 px a side.

### Code changes in the app

Split the screens that take ViewModels into a thin stateful wrapper and a stateless composable. No
behaviour changes; `MainActivity` keeps calling the wrappers.

- `MainScreen` → a stateless overload taking `adminStatus: AdminStatusModel?` and two slots,
  `background` (null when the theme draws none) and `player`. The wrapper collects the admin status
  from `AdminStatusViewModel` and fills the slots from `PlayerViewModel`.
- `PlayerContent` → a stateless overload taking `artworkUri`, `title`, `nextTrackTitle`,
  `buttonState`, `onPlayClick`. The stateless background is `Background` itself.
- `ChatScreen` → a stateless overload taking `messages`, `pinnedMessage`, `inputText`, `canSend`,
  `containsProfanity`, `onTextChange`, `onSend`.
- `Background` → a `placeholder` slot, defaulting to the random animated one.
- The `ModalBottomSheet` in `BottomSheetScene` moves into `RouteBottomSheet`, which the screenshot
  test also uses, so the test's sheet stays the same as the app's.

The screenshot tests compose `OtonFmTheme(isDarkMode = true)`, the stateless home screen, and for #4
`RouteBottomSheet` holding the stateless chat.

### Where the files go

```
app/src/test/java/net/afanasev/otonfm/screenshots/
    StoreScreenshotsTest.kt     one test per screenshot, run for each device and locale
    StoreScreenshotData.kt      the demo values, with TODO(store-screenshots) placeholders
app/src/test/resources/
    robolectric.properties      sdk=34
    store-screenshots/artwork-light.png, artwork-dark.png   (placeholders until supplied)

tools/store-screenshots/public/screenshots/android/{phone,tablet7,tablet10}/{ru,en}/NN-name.png
```

The tests write straight into the editor's folder. The captures are committed, so a pull request
that changes the UI shows the new screenshots in its diff, and the editor works on a fresh clone.
They're recorded in CI (Linux), not on a Mac, because the two render slightly differently.

### The editor's decks

Done once, by hand in the editor, and committed in `app-store-screenshots.json`:

- `android` has 5 slides pointing at `/screenshots/android/phone/0N.png`. It becomes 4 slides
  pointing at `/screenshots/android/phone/{locale}/01-idle.png` and so on.
- `android-7` and `android-10` have two slides each with empty screenshots. They point at the
  tablet folders, with portrait layouts in place of `split-landscape`.
- Captions are set per locale.

### Running

`./gradlew :app:recordRoborazziDebug --tests '*StoreScreenshotsTest*'` writes the captures.

The tests are **not** part of `testDebugUnitTest` at first. The first run downloads Robolectric's
Android jars and native runtime (hundreds of MB), PR runs can't write the Gradle cache, and without
record mode Roborazzi checks only that the screens compose. They run only when a Gradle property
(`-PstoreScreenshots`) is set. Adding them to PR CI is decided after measuring their time.

### Editor export from the command line

The editor exports only from the browser, and only the deck that is open (`state.device`) in its
current orientation. Switching decks in the UI also autosaves over `app-store-screenshots.json`. So
the script works like `tests/targets.e2e.ts`:

1. Build and start the editor (`npm run build && npm run start`).
2. In headless Chromium (Playwright, a dev dependency), intercept `/api/project`: serve the
   committed project with `device` set to `android`, then `android-7`, then `android-10`, and drop
   every save.
3. Click **Export bundle** for each and save the zip. Its paths are
   `android/<device>/<WxH>/<locale>/NN-<layout>.png`.
4. Unzip into `media/play-store-<version>/`, renaming the files to the screenshot names.

Run as `npm run export:android`. The editor was scaffolded from a template, so the script is a new
file in `scripts/` and doesn't change the editor's own code. The build fetches the Inter font from
Google Fonts (`next/font/google`), and Playwright needs Chromium installed; both are available on
GitHub's runners.

### Workflow

`.github/workflows/store-screenshots.yml`:

- Triggers: `workflow_dispatch` (any branch, before tagging) and `release: published`.
- Steps: JDK 17 and Gradle as in `ci.yml` → record the screenshots → Node 20, `npm ci`,
  `npx playwright install chromium` → the export → upload the raw and exported images as one
  artifact.
- On a release, also attach the zip to the release (`gh release upload` with `GH_TOKEN`, and
  `contents: write`).
- It doesn't commit anything back. Updating the committed captures stays a normal PR, made from the
  workflow's artifact.

## Pull requests

Stacked, each compiling on its own:

1. **Stateless screens.** Split `MainScreen`, `PlayerContent`, `ChatScreen`, share the bottom sheet,
   and add the background's placeholder slot. No visible change.
2. **Screenshot tests.** Starts with the trial above. Dependencies and Gradle settings; the tests;
   placeholder data and artworks with TODOs; the first captures; the editor decks pointed at the new
   paths.
3. **Editor export script.**
4. **Workflow.**
