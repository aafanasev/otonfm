# AGENTS.md

This file provides guidance to coding agents, such as Claude Code and Codex, when working with code in this repository. `CLAUDE.md` imports it. If a change makes something in this file wrong, update it in the same PR.

## Overview

OTON FM is the Android app for a live radio station, built with Jetpack Compose, Navigation 3, Media3, and Firebase. It is a single Gradle module (`:app`) with the root package `net.afanasev.otonfm`.

## Commands

```bash
./gradlew :app:assembleDebug        # build the debug APK
./gradlew :app:installDebug         # install on a connected device
./gradlew :app:testDebugUnitTest    # run all unit tests
./gradlew :app:lintDebug            # run lint
./gradlew :app:minifyReleaseWithR8  # check the R8 release build without signing an APK

# Run one test class, or one test by its backticked name
./gradlew :app:testDebugUnitTest --tests 'net.afanasev.otonfm.player.fsm.PlayerReducerTest'
./gradlew :app:testDebugUnitTest --tests '*PlayerReducerTest.starts Idle*'

# Record the Play Store screenshots, with no emulator. Needs JDK 21
./gradlew -PstoreScreenshots :app:recordRoborazziDebug

# Log every player state transition to logcat under the RadioPlayer tag
adb shell setprop log.tag.RadioPlayer DEBUG
```

CI (`.github/workflows/ci.yml`) runs `testDebugUnitTest`, `lintDebug`, `assembleDebug`, and `minifyReleaseWithR8` on every PR that changes the app or its build files, so all four must pass. `.github/workflows/apk-size.yml` comments on those PRs, except ones that change only tests, with how much it changes the release APK and Play download size, and doesn't fail when they grow. Both start only for the files in their `paths` lists: add a new module or build file there.

## Architecture

### Package dependencies

Top-level packages are independent features. Keep dependencies pointing this way:

```
                 MainActivity + MainScreen + MainRoutes
                                 │
  adminstatus  menu  player  chat ─▶ auth  theme  contacts  notifications
                                 │
                              common
```

- Features must not import each other. The only exception is `chat` → `auth.data`, for `UserModel` and the `users` collection.
- `MainActivity` owns navigation and connects features through callbacks. `MainScreen` assembles the home screen from the top bar, player, and chat button.
- Features must not import `MainActivity` or `MainRoutes`. Services open the app with `getLaunchIntentForPackage`.
- `common` must not import any feature.

### Player

Playback is a state machine in `player/fsm`, documented in `docs/player-fsm.png`. Update that diagram when transitions change.

```
PlayerViewModel, PlaybackService ──▶ RadioPlayer ──▶ reduce() ──▶ new PlayerState + effects
                                          ▲                                 │
                                          └── events ◀── PlayerEffectHandler ┘
```

- `reduce()` is pure, with no I/O, clocks, or Android calls. All playback decisions belong there, and side effects are returned as `PlayerEffect`s.
- `RadioPlayer` is an app-scoped singleton that processes events one at a time on the main thread. It outlives the UI so that notification, Bluetooth, and Android Auto changes are tracked with no screen alive.
- `PlaybackService` owns the ExoPlayer and attaches it to `RadioPlayer`. `PlayerViewModel` starts the service lazily on the first play, and player commands issued before then wait in `PlayerEffectHandler`.
- The order of calls in `StartPlayback`, `StopPlayback`, and `StopForRetry` is deliberate. The reducer relies on `playWhenReady` to tell its own actions from an outside pause, so read the comments in `PlayerEffect.kt` before changing them.
- `PlayerButtonState` is a UI simplification of `Playback` and lives in `PlayButton.kt`. The FSM must not depend on it. Keep the mapping in `PlayerViewModel`, because its `StateFlow` drops equal values and prevents needless recomposition.
- The stream's media item sets only the artist (the station name), never a title. Media3 gives media item metadata priority over stream metadata, so a fixed title would stop the track name from updating.

### Artwork

- The screens pass `null` when there's no artwork. Coil's `fallback` and `error` images show the bundled `default_artwork` drawable, for both missing and failed artwork.
- Only Media3 (the notification, lock screen, and Android Auto) needs the default as a URI, so `DEFAULT_ARTWORK_URI` lives in `PlaybackService`. Media3 loads artwork itself and doesn't get Coil's fallback for failed downloads.
- The default artwork is a PNG, not the vector logo, because Media3 needs a bitmap it can decode.
- Build resource URIs from the resource id (`android.resource://<applicationId>/<resId>`). Coil 3 can't load the `.../drawable/<name>` form.

### Network

- All HTTP goes through the one shared `OkHttpClient`, `Http.client` in `player/net`: the stream (`PlaybackService`), the track data (`MetadataRepository`), the artwork on screen (Coil, set up in `OtonFmApplication`), and the artwork Media3 loads for the notification, lock screen and Android Auto (the session's bitmap loader).
- Don't build another `OkHttpClient`. For other timeouts, use a `newBuilder()` copy of `Http.client`, which shares its connection pool and interceptors, including the relay's (see Relay).
- It lives in `player` because only the player makes HTTP requests; Firebase and Credential Manager use their own networking. If another feature needs HTTP, move the client to `common/net`.

### Relay

radio.co is blocked in Russia, so there the stream, the track data and the artwork can come from our relay, which passes radio.co through.

- Two Remote Config parameters control it, set in the console only under a "Country/Region is in Russia" condition. `relay_base_url` is the relay's address; empty, the default, turns the relay off. Listeners outside Russia must never use the relay, even as a fallback, so the address isn't in the code. `relay_first` makes requests start on the relay while nothing is remembered.
- The fallback is one application interceptor on `Http.client`, `RelayInterceptor`, so every caller and every `newBuilder()` copy gets it. Neither the state machine nor the callers know about the relay.
- `RelayFallback` holds the rule, the URL mapping and one memory for all requests: the address that answered last, kept until the process ends. A request tries it, or the one `relay_first` picks, and the other once if that fails. A failed first attempt points the memory at the other address, and when both fail the memory is cleared. Only the stream's first attempt counts as failed while it waits for headers, because the player gives up on a hanging stream by canceling it, so the next stream starts on the other address. Track data and artwork fail on their own timeouts and fall back within the request, and a second attempt never moves the memory while it waits.
- Only `s4.radio.co/<station>/listen`, `public.radio.co/stations/<station>/status` and `next`, and `images.radio.co` have relay copies. Other addresses, such as `media.radio.co` artwork, pass through untouched.
- Track data and artwork count as answered once the whole body has arrived, so the interceptor reads a body of up to 5 MB before returning. A larger body counts as answered at 5 MB and is passed on as it arrives, without the fallback for a later stall. The stream counts once its headers arrive; if it ends or fails within 256 KB, the next stream request starts on the other address. Blocking in Russia lets the connection open, then cuts it off after about 16 KB.
- A non-2xx status is a failure; a 2xx block page isn't. A canceled call isn't retried and changes nothing, apart from the stream's mark while it waits. OkHttp's call timeout cancels the call, so it doesn't fall back or move the memory either: the track data's 12 s call timeout covers both attempts, and its 6 s connect and read timeouts apply to each.
- The interceptor must fail only with `IOException`s: OkHttp wraps anything else.

### Firebase

- Firestore collections are read and written directly by the repositories in each feature's `data` package.
- Firestore models need default values. Boolean fields named `isX` need `@JvmField` so they keep that field name in Firestore.
- Every Firestore model needs a `-keepclassmembers` rule in `app/proguard-rules.pro`, or it breaks only in release builds.
- The pinned message query needs a Firestore composite index on `messages`: `isPinned` ascending, `createdAt` descending.
- Remote Config parameters are read only through `common/config/RemoteConfig`, which alone fetches and activates. Each parameter is typed there, with its default: a `StateFlow` when readers react to changes, otherwise a plain property read on each use. Add a parameter there rather than calling `Firebase.remoteConfig` from a feature.
- The chat's "Send an audio" card is the `audio_submission` parameter, a JSON object shared with the iOS app, whose repository documents it. The card opens a Telegram bot through a `tg://` link, so it shows only while a Telegram app is installed. The `tg` intent in the manifest's `queries` makes that visible on Android 11 and later. Texts left out of the parameter come from the app's translated strings.
- `OtonFmApplication` starts `RemoteConfig` on every process start, including Android Auto and pushes with no activity. A fetch reaches the server at most every 6 hours in release builds, and a real-time listener applies changes published in the console within about a minute while the app is in the foreground. The API key must allow both the Firebase Remote Config API and the Firebase Remote Config Realtime API.
- `@Secret` from the sekret plugin marks fields to hide from generated `toString()` output.

### Analytics

All analytics events go through `common/log/Logger`. Log events that lead to a fix or a product decision, not routine navigation or recovery.

Event parameters must be stable codes:
- Never log exception messages. They are free text, can contain ids such as a Firebase UID, and get cut at 100 characters. Log a category such as `MetadataRepository`'s `failureType` or a Firebase error code instead, and leave the full error to logcat.
- Never log class names (`javaClass.simpleName`, `::class.simpleName`). Release builds obfuscate them.
- Enum `name`s are fine, but renaming a constant changes the reported value. This applies to `ThemeMode` (`theme_select` and the `theme` user property) and `ErrorReason` (`playback_error`, `play_btn_click`).
- `listen_session` is sent when listening ends, by `ListenSessionTracker`. The reducer marks entering Playing and leaving the active states; the tracker times the session and credits its start and stop to the controller that sent the command. `PlaybackService` reports controllers through `PlayerEvent.ControllerCommand`.
- Chat reliability is read from `chat_message_send` and `chat_load` (both with `duration_ms`) against `chat_error`. Offline, Firestore waits instead of failing, so the send and the messages load each report a `*_timeout` chat error after 15 s. The messages listener includes metadata changes so the server's copy can be timed even when it matches the cache.
- The `state` value of `play_btn_click` is spelled out in `AnalyticsEvent.PlayButtonClick.state`, matching earlier `toString()` values so reports stay continuous. Add a value there when adding a `Playback` state.

### Performance

- Firebase Performance Monitoring records app start (`_app_start`) and screen rendering with no app code. With one Activity, screen rendering is a single `MainActivity` row.
- Collection is off in debug builds (`app/src/debug/AndroidManifest.xml`): they start far slower than release builds and report the same app id and version.
- The Performance Gradle plugin isn't applied. It only adds network traces, by rewriting every OkHttp call site, the never-ending stream included.
- The SDK fetches its own settings from the `fireperf` Remote Config namespace. That's separate from the app's parameters in `RemoteConfig`.

## UI

- A screen that reads a ViewModel, such as `PlayerContent`, is a thin wrapper around a stateless overload of the same name that takes plain values. Keep ViewModel reads in the wrapper; previews and the store screenshots (`docs/plans/store-screenshots.md`) draw the stateless overload.
- Shared components such as `Pill` and `MarqueeText` live in `common/ui/components`. Reuse them instead of building another capsule or scrolling text.
- While there's no artwork, the player background shows the winter scenes in `player/ui/components/background/winter`, which rotate every 20 seconds. The older gradients stay in the code; `WINTER_SCENES` in `Background.kt` switches back to them. Scenes draw positions as functions of time and read the clock only while drawing, so frames redraw without recomposing.
- The system bar icons and scrims follow the app's theme, not the system's dark mode. `MainActivity` gives `enableEdgeToEdge` `SystemBarStyle.auto` styles that read the theme, and applies them again when it changes.
- Play Console warns that the app uses deprecated edge-to-edge APIs (`setStatusBarColor`, `setNavigationBarColor`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`). androidx's own `enableEdgeToEdge()` makes those calls, and `WindowCompat.enableEdgeToEdge` makes the same ones, so the warning stays.
- Use theme colors and `MaterialTheme.typography` styles, not hard-coded colors or `sp` sizes. Screens change only the font weight of a style.
- The app font is Montserrat (`common/ui/style/Type.kt`). A replacement font must cover the Sakha letters ҕ ҥ һ ө ү ӈ, as well as Russian.

### Store screenshots

- `StoreScreenshotsTest` draws the stateless screens on the JVM with Robolectric and Roborazzi, from the demo values in `StoreScreenshotData`. It writes straight into `tools/store-screenshots/public/screenshots/android`, which the store screenshot editor reads.
- `npm run export:android` in `tools/store-screenshots` frames and captions them, and writes the images to upload to `media/play-store-<versionName>`.
- `.github/workflows/store-screenshots.yml` runs both when started by hand and when a release is published. Its images are in the run's artifact, and attached to the release.
- The tests are off without `-PstoreScreenshots`, so `testDebugUnitTest` and CI skip them. With it, only they run.
- Record them on Linux: a Mac renders slightly differently, which would change every image.
- The test clock doesn't advance by itself, because the artwork's drift never ends. Coil's crossfade ignores that clock, so the test's image interceptor skips it.

## Strings

The default locale (`res/values`) is a mix of Russian and Sakha, and English is in `res/values-en`. Add user-facing strings to both.

Uppercase translated text with the app's locale (`toUpperCase(Locale.current)`), not with locale-free uppercasing.

## Code style

Don't add extension functions to global types such as `String`, `Int`, or `List`; they show up in autocomplete everywhere. Put the logic on the app's own type instead, such as a companion factory `TrackTitle.parse(title)` rather than `String.toTrackTitle()`. Extensions on the app's own types, like `Playback.toButtonState()`, are fine.

Add code only for a reason you can state:
- Don't guard against cases that can't happen, such as an `AtomicBoolean` around code that `Application.onCreate` runs once.
- Don't clean up values the app controls, such as trimming a Remote Config value.
- Explain any choice that isn't obvious in the PR description.

## Planning a change

Plan before writing code when a change adds behaviour in more than one place, replaces a library, or depends on a server or the Firebase console. Agree each step with the user before going to the next; in an unattended run, put the choices and your recommendation in the plan instead. When you start from someone else's plan, such as one written for the iOS app, first agree which parts this app needs.

1. **List what the change touches:** every code path involved, and the library each one uses.
   - Example: the relay fallback touched four kinds of HTTP request made through three libraries. Seen side by side, it was clear that one OkHttp client with one interceptor could serve all four.
2. **Write the behaviour down** as rules and a table of scenarios. Include failures, cancellation and concurrent requests.
3. **Offer two or three designs, and recommend one.**
   - Include one that drops a constraint you'd otherwise take for granted, such as refactoring first or replacing a library.
   - Say which constraints each design keeps.
4. **Reproduce the failure as users see it** before designing a fix, with a local server, a device setting or a test.
   - Example: blocking in Russia turned out to let the stream start, then stall after about 16 KB, rather than refuse the connection.
5. **Write the plan to a file and have another agent review it** before implementing. Put it in `docs/plans/<topic>.md`, or in a comment on the issue when planning one with `plan-issue`.
6. **Ship it as stacked PRs.** Shared setup goes in its own PR first, such as a dependency update or a new Remote Config parameter.

## Commits and pull requests

- Each commit should compile on its own.
- A PR description includes a test plan that separates the automated checks run from the device checks, and leaves unchecked anything not yet tested.

## Agent workflow

Issues and PRs go through these steps. The instructions for each are in `.claude/skills`.

| Step | Started by | Skill |
|---|---|---|
| Plan | `plan` label, then `/plan <feedback>` comments on the issue | `plan-issue` |
| Implement | `implement` label | `implement-issue` |
| Review | a push to a PR that isn't a draft | `review-pr` |
| Learn | Mondays at 3 PM in Seattle, or "Run workflow" in the Actions tab | `weekly-lessons` |

### Unattended runs

When nobody is in the conversation to answer (`weekly-lessons` may change tests, lint rules and this file without an issue):
- Don't wait for approval. If something essential is unclear, comment on the issue with the question and stop.
- Run these before opening a PR: the four Gradle tasks CI runs (see Commands).
- Never delete or weaken a test to make it pass. If a test is wrong, say why in the PR.
- Don't change `.github/`, `.claude/`, dependencies, signing, `google-services.json` or the app version unless the issue asks for it.
- After 3 failed attempts at the same problem, open a draft PR that says what failed, and stop.
- Never merge a PR or push to `main`.

### Review checklist

The `review-pr` skill checks these, in this order. The list is here rather than in the skill because `weekly-lessons` adds to it, and Claude Code refuses edits under `.claude/` in the workflows.

1. Does it do what the issue or plan asks, and nothing unrelated?
2. Bugs: wrong results, crashes, races, leaks, broken callers.
3. Failure cases of code that loads, caches or waits for something: what happens when a response is empty or an error page, when the network is gone or stalls, and when a step never finishes?
4. Rules in this file that it breaks, and statements here that it makes wrong.
5. Changed behaviour without a test, where a test is practical.
6. Tests that were deleted or weakened without a stated reason.

### Responding to review

- Before changing code, read the PR description, the issue it links to and the latest "Plan vN" comment there. If a review comment conflicts with the plan, say so instead of changing it, unless the owner wrote it.
- Before pushing a fix, run the checks listed under "Unattended runs" that you're able to run.
- The repository owner's comments are decisions. If you disagree, say so once and wait for an answer.
- Cloud sessions post under the owner's account. A comment marked as written by Claude Code isn't the owner's decision.
- A reviewer agent's comments are suggestions. Check each one first, then fix it or reply with the reason it's wrong.
- Fix only what the comment asks. Suggest other findings as a new issue.
- For a bug, add a test that fails without the fix.
- After 3 rounds of fixes, stop and summarize what is still open.
