# OTON.FM

Android app for [OTON.FM](https://oton.fm/), a live internet radio station playing Sakha and international music.

- [Website](https://oton.fm/)
- [Google Play](https://play.google.com/store/apps/details?id=net.afanasev.otonfm)
- [App Store](https://apps.apple.com/us/app/oton-fm/id6745034507)

<p>
  <img src="media/play-store-v2/ru/01-feature-graphic.png" alt="OTON.FM feature graphic" width="820">
</p>

<p>
  <img src="media/play-store-v2/ru/01-hero.png" alt="Player before playback starts" width="160">
  <img src="media/play-store-v2/ru/02-device-bottom.png" alt="Player showing the current and next track" width="160">
  <img src="media/play-store-v2/ru/03-device-top.png" alt="Player with a Sakha song's artwork" width="160">
  <img src="media/play-store-v2/ru/04-device-bottom.png" alt="Player with the track's cover art" width="160">
  <img src="media/play-store-v2/ru/05-hero.png" alt="Listener chat" width="160">
</p>

## Features

- Live stream with the current track, next track, and artwork
- Background playback with media notification, Bluetooth, and Android Auto support
- Automatic reconnection when the stream drops
- Live chat with Google sign-in, profiles with a country flag, and pinned messages
- Station status banner and push notifications
- System, light, dark, and artwork themes
- Russian and English interface

## Tech stack

Kotlin, Jetpack Compose, Material 3, Navigation 3, Media3 (ExoPlayer), OkHttp, Coil, DataStore, and Firebase (Auth, Firestore, Messaging, Analytics, Crashlytics).

## Getting started

You need JDK 17 or newer and the Android SDK with platform 37. The app runs on Android 8.0 (API 26) and above.

```bash
./gradlew :app:assembleDebug      # build the debug APK
./gradlew :app:installDebug       # install on a connected device
./gradlew :app:testDebugUnitTest  # run unit tests
./gradlew :app:lintDebug          # run lint
```

> [!WARNING]
> Debug and release builds use the same Firebase project, so chat messages and profile changes from a debug build are visible to real users.

Google sign-in only works when your signing certificate's SHA-1 is registered in the Firebase project.

## Architecture

The app is a single Gradle module, organized into independent feature packages:

```
          MainActivity + MainScreen + MainRoutes
                          │
  adminstatus  menu  player  chat ─▶ auth  theme  contacts
                          │
                       common
```

`MainActivity` owns navigation and connects the features through callbacks. Features don't import each other, except `chat`, which uses the user model from `auth.data`.

Playback is driven by a state machine in `player/fsm`. It stays in sync with the notification, Bluetooth, and Android Auto even when no screen is open.

![Player state machine](docs/player-fsm.png)
