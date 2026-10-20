# Preezer

Unofficial Deezer client for Android with a Deezer-inspired UI (dark theme, brand purple), built with Jetpack Compose. Italian interface.

> Not affiliated with or endorsed by Deezer. Personal use only — see [Disclaimer](#disclaimer).

## Features

- **Deezer-style interface**: pure-black surfaces, purple `#A238FF` accents, bold typography, no proprietary logos/fonts.
- **4 tabs**: Home, Explore, Favorites, Search — bottom bar on phones, side rail on tablets/TV (≥600dp) for remote-friendly navigation.
- **Home**: Flow hero, mixes, chart albums, artists, top tracks.
- **Explore**: genres, radio/mixes, chart playlists, top tracks.
- **Favorites**: synced with your Deezer account (add/remove hearts anywhere, optimistic UI with rollback on error).
- **Full-screen player**: artwork, seek bar, prev/next, shuffle, repeat-one, download, open-in-Deezer — plus a floating violet mini player (pill) with play, heart, prev/next; tap it to expand.
- **Search**: tracks, artists, albums, playlists.
- **Streaming**: 30 s previews without login; full tracks with a valid ARL (stream URL resolution via `gw-light`, decrypted on the fly).
- **Downloads**: tracks saved to MediaStore with progress and a downloaded indicator.
- **ARL management**: paste an existing ARL or generate a disposable account in-app (Settings, outside the tab bar).

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin (JDK 17, AGP 9, compile/target SDK 36, minSdk 26) |
| UI | Jetpack Compose (BOM), Material 3 |
| Playback | Media3 / ExoPlayer |
| Network | Ktor client (OkHttp engine) + kotlinx.serialization |
| Images | Coil |

## Build

```bash
./gradlew assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

Install on a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Unit tests: `./gradlew test`.

## ARL (authentication)

ARL is Deezer's session token. **Treat it like a password.**

- Stored only in the app's `SharedPreferences` (`preezer`), never logged.
- In Settings you can paste your own ARL, or generate one (email/password are stored only for accounts created in-app, so you can log back in).
- Remove it anytime with the "clear" action in Settings.

## Project layout

```
app/src/main/java/it/michde/preezer/
├── data/      # public API + gw-light client, models, crypto
├── player/    # ExoPlayer integration, stream resolution/decryption
└── ui/        # Compose screens, components, theme, player screen
```

Docs (Italian): `DOCUMENTAZIONE.md` (Deezer protocol/API notes), `CLAUDE.md` (development notes and commands).

## Disclaimer

This project talks to Deezer's public and private (gw-light) APIs for personal, non-commercial use. It is not affiliated with Deezer S.A.; music previews and metadata are provided by Deezer. Private API usage may break without notice, and account restrictions are possible — use at your own risk.
