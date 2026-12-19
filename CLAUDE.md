# CLAUDE.md — Preezer

App Android (Jetpack Compose) che riproduce e scarica brani completi da Deezer via API private `gw-light`, con generazione ARL e streaming decifrato al volo. Package `it.michde.preezer`. Ref: `https://github.com/mich-de/Velune-doped.git`, `https://github.com/Lunatic16/deezload`.

Documentazione completa: `DOCUMENTAZIONE.md`.

## Comandi

- Build: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`
- Tablet test: `adb -s 192.168.188.23:34657 install -r app-debug.apk`
- Log utili: `adb -s 192.168.188.23:34657 logcat -d | grep -E "Preezer|PreezerNet|PreezerDS"`
- File scaricati: `/sdcard/Music/Preezer/` (visibili da shell: `adb shell ls /sdcard/Music/Preezer/`)
- Verifica MP3: `ffprobe -show_entries format=duration` + `ffmpeg -v error -i file -f null -` (atteso 0 errori)

## API Deezer (fatti chiave)

- gw-light base: `https://www.deezer.com/us/ajax/gw-light.php` — **il mirror /us è obbligatorio**: root EU risponde 403 Akamai a `user.create`.
- `"error": []` (array) su successo, oggetto su errore → modelli con `JsonElement` tollerante (`GwEnvelope`).
- Login: `deezer.getUserData` con cookie `arl`; **catturare TUTTI i `Set-Cookie`** (il primo è Akamai `bm_sz`, il `sid` è un altro).
- `song.getData` richiede `api_token=<checkForm>` (senza prefisso "a") + cookie `sid` → TRACK_TOKEN.
- `media.deezer.com/v1/get_url` (POST, license_token) → URL CDN firmato + `cipher: BF_CBC_STRIPE`.
- Errore 2002 "Track token has no sufficient rights" = brano non disponibile per free → fallback anteprima 30 s (comportamento corretto).
- ARL free → max MP3_128 (320 = Premium, FLAC = HiFi).

## Crypto BF_CBC_STRIPE (`data/Crypto.kt`)

- Chunk 2048 byte; cifrati solo quelli con indice `% 3 == 0`; Blowfish-CBC, IV `0..7`; chunk finale parziale mai decifrato.
- Key: `md5 = MD5(trackId).hex`; `key[i] = md5[i] xor md5[i+16] xor "g4el58wc0zvf9na1"[i]`.
- `StripeDecryptor.feed()` è l'unica via corretta per decifrare: **gestisce avanzamento contatore chunk**. NON chiamare `Blowfish.decryptChunk` direttamente nel DataSource (causa metallico).

## Bug fixati (non regredire)

1. **Suono metallico**: `DeezerDataSource.read()` chiamava `Blowfish.decryptChunk` senza avanzare `chunkIndex` → ogni chunk (anche in chiaro) decifrato. Fix: `plain = dec?.feed(chunk) ?: chunk`.
2. **Seek**: allineare a chunk 2048 precedente; se server ignora Range (HTTP 200) saltare byte grezzi; `skipInChunk>0` → usare `decryptor.feed()` (non decrypt manuale) per avanzare il contatore.
3. **NPE close()**: `transferEnded()` solo se `transferStarted()` chiamato (flag `transferOpen`).
4. Sid catturato dai Set-Cookie multipli; parse tollerante `"error":[]`.
5. Download falliva silenziosamente: logging in `AppViewModel.download`.

## Architettura

- `data/DeezerClient.kt` — gw-light client: `login()`, `resolveStream()`, `downloadTrackBytes()` (byte MP3+ID3), `downloadTrack()` (file diretto), `buildId3v23Tag()`. Log tag `PreezerNet`.
- `data/DeezerApi.kt` — REST pubblica + `generateArl()` (user.create su /us, account generato outlook.com).
- `data/GwModels.kt` — `GwEnvelope.error: JsonElement`, `StreamPlan`.
- `data/Crypto.kt` — `Blowfish` + `StripeDecryptor`.
- `player/DeezerDataSource.kt` — ExoPlayer DataSource: URI sintetico `deezer://<trackId>?cdn=<urlencoded>`, decrittazione al volo, pass-through per http(s). Log `PreezerDS`.
- `player/PlaybackEngine.kt` — motore unico di processo (singleton): un solo ExoPlayer condiviso da UI e servizio, coda = playlist nativa (MediaItem `preezer://track/<id>` + metadata), stato Compose per la UI, persistenza coda/indice/posizione (`preezer_playback`) per resumption, skip su errore senza loop.
- `player/ResolvingDataSource.kt` — risolve `preezer://track/<id>` al caricamento (thread di loading, bloccante): completo via `resolveStream` → `DeezerDataSource`, altrimenti anteprima fresca → HTTP pass-through. Cache risoluzioni ~4 min, invalidata su errore. `PreviewExpiry` = scadenza URL anteprime.
- `player/PlaybackService.kt` — `MediaLibraryService` foreground `mediaPlayback`: albero auto in italiano (Preferiti/Recenti solo con ARL, Top brani, Playlist in classifica, Radio, Generi; liste ≤50, preferiti/recenti ≤30 id), ricerca + voice query in `onSetMediaItems`, contesto lista nel mediaId (`player/MediaIds.kt`) per ricostruire la coda, `onPlaybackResumption` dalla coda salvata.
- `player/TrackMediaItems.kt` — mapping Track→MediaItem/metadata (titolo/artista/album/artwork/durata).
- `ui/AppViewModel.kt` — ARL persistita (SharedPreferences `arl`, `arl_email`, `arl_password`, `arl_username`), `loginState`, `download()` via MediaStore, `useGeneratedArl()`, `clearArl()`, stato `downloadingIds`/`downloadedIds`/`snack`.
- `ui/Screens.kt` — `SettingsScreen`: ARL in uso + "Account in uso" (email/password/username copiabili) + Genera ARL con "Usa questo ARL".
- `ui/Components.kt` — `TrackRow` con icona download dinamica (spinner/✓). `ui/Icons.kt` — icone vector custom (no material-icons).
- `ui/PreezerApp.kt` — Scaffold + SnackbarHost.

## Download (MediaStore)

- Salvataggio in **`Music/Preezer`** via `MediaStore.Audio.Media` (RELATIVE_PATH + IS_PENDING). `AppViewModel.saveToMusic()`.
- Non usare `getExternalFilesDir` (non visibile fuori dall'app).
- Snackbar conferma "Salvato in Music/Preezer: <nome>".

## Android Auto / background (1.1.0)

- Dipendenza `media3-session` stessa versione Media3; manifest: service esportato `MediaLibraryService`+`MediaBrowserService`, `foregroundServiceType=mediaPlayback`, permessi `FOREGROUND_SERVICE(_MEDIA_PLAYBACK)`, `POST_NOTIFICATIONS` (richiesta gentile in MainActivity), `WAKE_LOCK`; meta-data `com.google.android.gms.car.application` → `res/xml/automotive_app_desc.xml` (`<uses name="media"/>`).
- MainActivity NON mette più in pausa in `onStop` (musica continua in background/auto). Pausa esplicita solo passando l'ascolto all'app Deezer ufficiale da UI.
- App sideloadata: in Android Auto serve "Sorgenti sconosciute" nelle impostazioni sviluppatore dell'app Android Auto, altrimenti Preezer non compare.
- ARL letto da SharedPreferences `preezer` anche dal servizio (via PlaybackEngine); mai in log. Senza ARL: niente Preferiti/Recenti in auto, liste pubbliche + anteprime.

## Note

- Log debug `android.util.Log` ancora presenti (`Preezer`, `PreezerNet`, `PreezerDS`) — da rimuovere in produzione.
- ARL = credenziale di sessione, trattarla come password.
- ARL incollate manualmente non hanno email/password associata (note solo per quelle generate in-app).

## Import YouTube Music / Shazam (1.3.0)

- `data/AuthClients.kt`: `YtOAuth` device-code (client TV pubblico, youtube.com/o/oauth2, token in prefs `yt_access/yt_refresh/yt_expires`, refresh automatico); `ShazamAuth` link email (POST services/configuration/.../web/auth, customtoken -> Firebase signInWithCustomToken, sessione in prefs `shazam_*`, deep-link `preezer://shazam-login` + incolla link), fetch libreria best-effort Firestore/RTDB/discovery v4 con parsing generico.
- `data/Imports.kt`: `YtMusicClient` Innertube WEB_REMIX (Bearer OAuth preferito, SAPISIDHASH da cookie come ripiego; senza accesso solo playlist da link), parser generici renderer, `ImportStore` liste+cache match in `preezer_imports`, parsing Shazam og:title/slug/testo.
- UI tab "La tua musica" (`ui/LibraryScreen.kt`) con card accesso YT/Shazam, share intent SEND text/plain, browse auto `section:imported`/`imported:<id>`.
- Verificato anonimo: device-code YouTube risponde (google.com/device); shazam.com/myshazam reindirizza ad /apps (libreria web chiusa), login privacy = email magic link + Firebase. Da verificare col suo account: token TV su Innertube WEB_REMIX, callback deep-link Shazam, schema libreria account.

## Backup e persistenza (1.6.0)

- `data/UserData.kt`: `PreezerBackup` (schema 1: preferiti, cronologia, liste importate; nessuna credenziale), `BackupCodec` (JSON pretty, validazione schema/id, nome file `preezer-backup-YYYY-MM-DD.json`), `LocalUserStore` (SharedPreferences `preezer_user`: cache preferiti e cronologia).
- `AppViewModel`: `favoriteIds`/`recentPlayedIds` partono dalla cache locale; `refreshLibrary()` unisce server + locale e riaggiunge all'account i preferiti locali mancanti; `clearArl()` non cancella più preferiti/cronologia; `restoreBackup(text)` fonde backup e, se loggato, sincronizza i preferiti; `FavoritesScreen`, Home e `PlaybackService` leggono la cache locale unita al server.
- `SettingsScreen`: "Backup e ripristino" con `CreateDocument("application/json")` (salva anche su Google Drive/Gmail) e `OpenDocument` per importare.
- Auto Backup: `AndroidManifest` con `fullBackupContent`/`dataExtractionRules` che includono solo `preezer_imports.xml` e `preezer_user.xml`; `preezer.xml` (ARL, password, token) escluso dal backup cloud.
- `PlaybackService.onStartCommand`: fallback a 2,5 s che promuove il servizio in foreground (usa la notifica Media3 esistente o una minimale) per evitare `ForegroundServiceDidNotStartInTimeException` se il buffering supera i 5 s.

## Player a schermo intero (1.6.1)

- `PreezerApp`: `PlayerScreen` è overlay fuori dallo `Scaffold` (copre barra inferiore e navigazione); sfondo opaco (base `background` + gradiente) e `WindowInsets.safeDrawing`.
- Copertina in `Box(Modifier.weight(1f))` quadrata adattiva: si riduce se lo spazio verticale è poco, così i controlli non si schiacciano; testi con colore esplicito `onSurface`, icone trasporto e azioni ingrandite.

## Artisti e "This Is" (1.7.0)

- `TrackRow`/`trackItems` accettano `onArtist`: il nome artista (in viola) apre `Screen.ArtistDetail`; collegato in Home, Esplora, Cerca, Preferiti, Liste importate, Album, Playlist, Radio, Genere e artista.
- Il nome artista è cliccabile anche nel player a schermo intero (`PlayerScreen.onArtist`, chiude il player e apre l'artista) e nel mini player.
- `ArtistScreen` mostra banner `This Is <artista>` (mix casuale dei top brani) sopra "Brani più ascoltati"; `DeezerApi.artistTop` limite 50.

## Player vinile picture-disc e gesture (1.8.0 / 1.8.3)

- `PlayerScreen` + `res/drawable-nodpi/vinyl_*`: giradischi 3D fotorealistico Picture-Disc (copertina su tutta la superficie del disco, 240 micro-solchi, anello dead-wax lucido, riflesso diagonale anisotropico, perno 3D in acciaio e braccetto 3D in alluminio satinato `vinyl_tonearm.png` imperniato sullo snodo cardanico), barra di avanzamento `NeonSeekBar` con bagliore neon viola, icone sottili arrotondate e tasto Play/Pausa con alone radiale; tocco sullo snodo = Play/Pausa, swipe orizzontale sul disco = cambia brano con scratch, doppio tocco = cuore, swipe giù e Predictive Back = chiudi player.
- `PreezerApp` + `AndroidManifest`: swipe su/sinistra/destra sul `MiniPlayer`; `HorizontalPager` tra le 4 schede principali; `PredictiveBackHandler` (`enableOnBackInvokedCallback=true`) e swipe da bordo sinistro con anteprima live della schermata precedente.
- `Components` / `PlaybackEngine` / `AppViewModel`: swipe sulle righe `TrackRow` (destra = `enqueueNext` subito dopo il brano in corso, sinistra = Preferiti) e pull-to-refresh (`RefreshBox`/`Loader`) su Home, Esplora, La tua musica, Preferiti, Cerca e dettagli.

## Android Auto spinner infinito (1.8.1)

- Sintomo (Michele, auto reale): audio in riproduzione ma schermo Android Auto in caricamento continuo.
- Cause nel codice: artwork XL 1000px su ogni MediaItem (`Track.artworkUri` preferiva `coverXl`); callback browse senza tetto (API con timeout 30 s = spinner per mezzo minuto, future completata solo a fine rete); `DeezerDataSource.open` restituiva `LENGTH_UNSET` (caricamento/seek ignoti a ExoPlayer) e `read` restituiva al massimo 2 KB per chiamata; LoadControl di default (buffer 50 s) teneva lo stato BUFFERING a lungo.
- Fix: copertina media 250px in metadata auto/notifica; ogni callback `PlaybackService` completa entro 8 s con fallback (lista vuota/item originali), `onSearch` notifica sempre, cache contenitori playlist/radio/generi, liste importate lette su IO; lunghezza reale residua da Content-Length e letture aggregate fino a riempire la richiesta; LoadControl 15/50 s, playback 1,5 s, target 8 MB; timeout risoluzione stream 8 s (completo) / 5 s (anteprima).
- Base: GitHub main 1.8.0 (versionCode 11) → 1.8.1 (12). La copia locale vecchia 1.3.1+Top100 parziale è stata sostituita dal main attuale; Top100 non incluso.
- 1.8.2 login fix: Innertube browse con Bearer NON deve portare `?key=` (rifiuto 400/403, sync vuota con "accesso attivo"); syncYt non ingoia più gli errori, rinnovo forzato+retry su 401/403. Shazam signInWithIdp: provare access_token prima di id_token (aud TV non registrata nel Firebase Shazam, 400 INVALID_IDP_RESPONSE verificato anonimo con payload fittizi; apiKey valida), mai riavviare device-code in automatico dopo rifiuto.

## Grafiche Nano Banana e Karaoke Live futuristico (1.9.0 / 1.9.1)

- Grafiche complete generate con Nano Banana: nuova icona adattiva vinile neon viola con braccetto a "P" (`ic_launcher_bg_art.webp` + `ic_launcher_fg_art.webp` + icona monocromatica Material You), nuovo banner Android TV 16:9 (`drawable-xhdpi/banner.webp`), artwork olografici per `FlowHero`, `MixCard`, `MixBanner` e `GenreCard` (`bg_flow_hero.webp`, `bg_card_violet/sunset/ocean/emerald.webp`), texture macro-fotografica reale dei micro-solchi in `vinyl_overlay.png`, e illustrazione olografica `art_fallback_cover.webp` per stati vuoti (`EmptyStateArt`) e fallback copertine.
- `data/Lyrics.kt`: `LyricsRepository` + `LyricsParser` con doppia sorgente (prima Deezer `song.getLyrics` `LYRICS_SYNC_JSON`, poi fallback pubblico `LRCLIB` standard/Enhanced LRC) e distribuzione sillabica parola-per-parola (`LyricWord`) con cache in memoria.
- `ui/KaraokeStage.kt` + `PlayerScreen.kt`: palco olografico 3D con griglia prospettica cyber, scanline laser, vinile semitrasparente rotante sullo sfondo, sweep laser neon ciano-viola-magenta lettera-per-lettera a 30fps, countdown intro strumentale e seek al tocco su qualsiasi riga; in `1.9.1` aggiunto `FullScreenKaraokeOverlay` a tutto schermo attivabile con gesture (**swipe verso l'alto** dal player o dalla pillola anteprima lyrics in basso, oppure **pinch-out** a due dita sul palco testi) e chiudibile con **swipe verso il basso** dall'intestazione, **pinch-in** a due dita o **Predictive Back** (più swipe sinistra/destra sull'intestazione per cambiare brano).
