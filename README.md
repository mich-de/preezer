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
- **Android Auto & background playback**: media session service with browse tree (Favorites, Recently played, Top tracks, chart playlists, Radios, Genres), voice search ("play … on Preezer"), playback resumption, notification/lock-screen controls. Music keeps playing when the app is backgrounded; phone and car share the same queue.

## Tech stack

| Layer | Choice |
|---|---|
| Language | Kotlin (JDK 17, AGP 9, compile/target SDK 36, minSdk 26) |
| UI | Jetpack Compose (BOM), Material 3 |
| Playback | Media3 / ExoPlayer + MediaLibrarySession (Android Auto) |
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

## Android Auto

Preezer is a media app for Android Auto: connect the phone and pick **Preezer** in the
car's media sources. Browse Favorites / Recently played (need a valid ARL), Top tracks,
chart playlists, Radios and Genres; tapping a track queues the whole list it came from.
Voice: "play <song> on Preezer". Without an ARL, public lists still work and tracks
play as 30 s previews.

> **Sideloaded app**: Android Auto only shows apps installed from Google Play by
> default. To see Preezer, enable unknown sources in the Android Auto app:
> Android Auto settings → tap **Version** repeatedly to unlock developer settings →
> ⋮ → **Developer settings** → enable **Unknown sources**. Then reconnect.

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

## La tua musica (1.3.0)

- **YouTube Music**: accesso Google con codice dispositivo (approvi il codice in Chrome su google.com/device; token solo in locale, rimovibile, refresh automatico) per importare playlist personali, brani piaciuti e cronologia via Innertube; oppure incolla il link di una playlist pubblica/non in elenco senza account. Il login in WebView è bloccato da Google e non è più usato.
- **Shazam**: accesso con link via email (stesso flusso di shazam.com/privacy; sessione Firebase solo in locale, rimovibile) e lettura libreria account dove raggiungibile; in ripiego condividi un brano da Shazam verso Preezer, incolla link Shazam o righe `Artista - Titolo`, o importa un file di testo. Nessuna API/export ufficiale Shazam e libreria web chiusa: la lista locale è "I miei Shazam".
- I brani vengono abbinati a Deezer (cache locale); i non trovati restano visibili come non abbinati. Liste importate anche in Android Auto ("La tua musica").

## Android Auto (1.8.1)

- Fix schermo in caricamento continuo con audio in riproduzione: copertine leggere (250px) in auto, risposte browse con timeout e fallback, lunghezza stream reale e buffer di riproduzione più corti.

## Login YouTube Music / Shazam (1.8.2)

- YouTube Music: sync con token OAuth senza parametro `key` Innertube (con Bearer causava rifiuto e sync vuota con accesso attivo), rinnovo forzato e ritentativo su 401/403, errori veri per sezione mostrati in app.
- Shazam con Google: scambio Firebase provando prima access_token poi id_token (l'id_token del client TV ha audience non riconosciuta dal Firebase Shazam); niente nuovo codice in automatico se rifiutato, messaggio con causa e via email guidata.
