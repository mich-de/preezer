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
- `player/PreviewPlayer.kt` — full-track-first con fallback anteprima 30 s.
- `ui/AppViewModel.kt` — ARL persistita (SharedPreferences `arl`, `arl_email`, `arl_password`, `arl_username`), `loginState`, `download()` via MediaStore, `useGeneratedArl()`, `clearArl()`, stato `downloadingIds`/`downloadedIds`/`snack`.
- `ui/Screens.kt` — `SettingsScreen`: ARL in uso + "Account in uso" (email/password/username copiabili) + Genera ARL con "Usa questo ARL".
- `ui/Components.kt` — `TrackRow` con icona download dinamica (spinner/✓). `ui/Icons.kt` — icone vector custom (no material-icons).
- `ui/PreezerApp.kt` — Scaffold + SnackbarHost.

## Download (MediaStore)

- Salvataggio in **`Music/Preezer`** via `MediaStore.Audio.Media` (RELATIVE_PATH + IS_PENDING). `AppViewModel.saveToMusic()`.
- Non usare `getExternalFilesDir` (non visibile fuori dall'app).
- Snackbar conferma "Salvato in Music/Preezer: <nome>".

## Note

- Log debug `android.util.Log` ancora presenti (`Preezer`, `PreezerNet`, `PreezerDS`) — da rimuovere in produzione.
- ARL = credenziale di sessione, trattarla come password.
- ARL incollate manualmente non hanno email/password associata (note solo per quelle generate in-app).
