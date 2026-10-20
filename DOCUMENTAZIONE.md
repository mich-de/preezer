# Preezer — Documentazione completa

App Android (Jetpack Compose) che riproduce e scarica brani completi da Deezer tramite le API private `gw-light`, con generazione ARL e streaming decifrato al volo.

Package: `it.michde.preezer` — APK di test su tablet via ADB.

---

## 1. Analisi dell'APK ufficiale

Da `deezer_9.0.24.5.apkm` sono stati estratti gli endpoint effettivi usati dall'app:

| Endpoint | Uso |
|---|---|
| `https://www.deezer.com/ajax/gw-light.php` | API private (gateway leggero) |
| `https://media.deezer.com/v1/get_url` | Risoluzione URL CDN del brano (media token) |

Riferimento per le chiamate: repository `mich-de/Velune-doped`.

---

## 2. API gw-light — fondamenti

- **Base URL**: `https://www.deezer.com/us/ajax/gw-light.php`
  - Il mirror `/us` è obbligatorio: `www.deezer.com` (root, EU) è protetto da Akamai WAF e risponde **403 Access Denied** a `user.create`.
- **Metodo**: POST, form-urlencoded: `api_version=1.0`, `api_key=<key>`, `input=<json>`, `method=<nome.metodo>`.
- **Cookie di autenticazione**: `arl=<token>` (sessione) e `sid=<sid>` (catturato da **tutti** gli header `Set-Cookie` della risposta di login — il primo è di Akamai `bm_sz`, non è il sid).
- **Risposta**: envelope JSON con campo `error`:
  - successo: `"error": []` (**array vuoto**)
  - errore: `"error": { "code": ..., "message": ... }` (**oggetto**)
  - → tutti i modelli usano parsing tollerante su `JsonElement`.

### Metodo chiave: `song.getData`
Richiede `api_token=<checkForm>` (valore **senza prefisso "a"**) più cookie `sid`.
Restituisce il `TRACK_TOKEN` del brano.

### Risoluzione CDN: `media.deezer.com/v1/get_url`
POST JSON con il track token e il formato richiesto (`MP3_128`, ecc.). Restituisce:
- URL CDN firmato (`.../media/1/1/.../<trackId>/<hash>.mp3?hdnea=...`)
- `cipher: {"type": "BF_CBC_STRIPE"}` → il file è cifrato con lo stripe Blowfish.

---

## 3. Generazione ARL

Procedura implementata in `DeezerApi.generateArl()`:

1. `user.create` via gw-light sul mirror **`/us`** (unico che non viene bloccato da Akamai).
2. La risposta fornisce cookie `arl` e `sid`.
3. Verifica con `deezer.getUserData`.

**Limite noto**: gli ARL generati da account free danno diritto al massimo a **MP3_128**. MP3_320 richiede Premium, FLAC richiede HiFi. Tracce non disponibili al piano free rispondono errore **2002** ("Track token has no sufficient rights") → l'app cade correttamente sull'anteprima 30 s.

---

## 4. Login e sessione

`DeezerClient.login()`:
1. POST `deezer.getUserData` con cookie `arl`.
2. Cattura di **tutti** i `Set-Cookie` (necessario per ottenere `sid`).
3. Estrae `checkForm` (usato come `api_token`) e `USER.OPTIONS.license_token`.

Stato memorizzato in `AppViewModel` (ARL persistita, login riuscito, token).

---

## 5. Streaming del brano completo

Catena di risoluzione (`DeezerClient.resolveStream`):

```
song.getData (api_token=checkForm, cookie sid) → TRACK_TOKEN
        ↓
media.deezer.com/v1/get_url (track token, MP3_128) → URL CDN + cipher BF_CBC_STRIPE
        ↓
ExoPlayer con URI sintetico: deezer://<trackId>?cdn=<urlencoded>
```

- L'URL CDN viene passato a ExoPlayer tramite URI sintetico `deezer://...`, così il `DataSource` custom sa sempre il trackId (serve per derivare la chiave di decrittazione).
- Gli URL `http(s)://` normali (anteprime, copertine) passano dallo stesso DataSource in **pass-through** (nessuna decrittazione).

### Fallback anteprima
Se `get_url` risponde errore 2002 (brano non disponibile per il piano), `PreviewPlayer` riproduce l'anteprima pubblica 30 s (MP3 in chiaro).

---

## 6. Decrittazione BF_CBC_STRIPE (`Crypto.kt`)

Schema noto (confermato identico da `Lunatic16/deezload` e `streamrip`):

- File diviso in **chunk da 2048 byte**.
- Solo ogni **terzo chunk** (indice `% 3 == 0`) è cifrato con **Blowfish-CBC**; gli altri sono in chiaro.
- Ogni chunk è decifrabile **in modo indipendente**.
- IV fisso: `00 01 02 03 04 05 06 07`.
- Chunk finale parziale (< 2048 byte): mai decifrato.

### Derivazione chiave
```
md5 = MD5(trackId).hex            // 32 char esadecimali
key[i] = md5[i] XOR md5[i+16] XOR SECRET[i]   // i = 0..15
SECRET = "g4el58wc0zvf9na1"
```

`StripeDecryptor` è il decrittatore sequenziale: alimentato con byte grezzi restituisce byte chiari, mantenendo il conteggio chunk (parity). Usato sia dal download sia dallo streaming.

---

## 7. Download con tag ID3

`DeezerClient.downloadTrack()`:
1. `resolveStream` → URL CDN.
2. GET del file cifrato intero (`ByteArray`).
3. `StripeDecryptor.feed()` + `finish()` → MP3 chiaro.
4. Scarica la copertina (se presente).
5. Costruisce un tag **ID3v2.3** (TIT2, TPE1, TALB, APIC copertina) e scrive `Artista - Titolo.mp3` in `getExternalFilesDir/Download`.

Verificato: il file prodotto dall'app supera `ffmpeg -f null` con **0 errori**, durata e bitrate corretti.

---

## 8. Player (`DeezerDataSource`)

`DataSource` custom per ExoPlayer (`BaseDataSource`):

- **open()**
  - URI `http(s)` → pass-through.
  - URI `deezer://<trackId>?cdn=<url>` → connessione all'URL CDN.
  - Seek allineato al chunk precedente: `aligned = position - position % 2048`, poi `Range: bytes=<aligned>-`.
  - Se il server ignora il Range (HTTP 200) → salto i byte grezzi e riallineo il decrittatore.
  - Se la posizione richiesta è interna a un chunk (`skipInChunk > 0`): legge e decifra il primo chunk **passando per `decryptor.feed()`** (così il contatore chunk avanza) e scarta i byte precedenti sull'output chiaro.
- **read()**
  - Legge chunk grezzi da 2048 byte e li passa a `decryptor.feed(chunk)`, che:
    - decifra solo gli chunk con indice `% 3 == 0`;
    - **avanza il conteggio chunk** (fondamentale);
    - gestisce i chunk finali parziali.
- **close()**: chiude stream/connessione, emette `transferEnded()` solo se `transferStarted()` era stato chiamato (evita NPE).

---

## 9. Bug risolti (cronologia)

| # | Sintomo | Causa | Fix |
|---|---|---|---|
| 1 | `user.create` 403 | Akamai blocca `www.deezer.com` (EU) | Base URL spostata su `www.deezer.com/us/ajax/gw-light.php` |
| 2 | Login non riuscito | `sid` non catturato (primo Set-Cookie è di Akamai) | Cattura di tutti i `Set-Cookie` della risposta |
| 3 | Parse crash su risposta gw-light | `"error": []` (array) vs oggetto | `GwEnvelope.error` come `JsonElement` tollerante |
| 4 | NPE in `DeezerDataSource.close()` | `transferEnded()` senza `transferStarted()` | Flag `transferOpen` |
| 5 | Seek con suono metallico | Seek non allineato + handling HTTP 200 (Range ignorato) | Allineamento a chunk 2048 + skip byte grezzi + riallineamento decrittatore |
| 6 | **Suono metallico persistente** | In `read()` si chiamava `Blowfish.decryptChunk` direttamente: il contatore `chunkIndex` del decryptor **non avanzava** e quindi veniva decifrato *ogni* chunk, anche quelli in chiaro | `read()` ora usa `dec?.feed(chunk)?: chunk` (avanzamento + parity corretti); `open()` con `skipInChunk` usa altresì `feed()` |

Il bug 6 produceva ~40 errori `UnexpectedDiscontinuityException` al secondo nell'audio sink di ExoPlayer; dopo il fix: **0 errori**.

### Verifiche offline effettuate
- Download diretto del file CDN cifrato e decrittazione con schema `i % 3 == 0` (chunk 2048, Blowfish-CBC, IV 0-7): file risultante valido (MP3 128 kbps, 44.1 kHz).
- Confronto con `Lunatic16/deezload`: derivazione chiave e schema stripe identici (conferma algoritmo).
- File scaricato dall'app: `ffmpeg -f null` con 0 errori, durata corretta.

---

## 10. Struttura del progetto

```
preezer/app/src/main/java/it/michde/preezer/
├── data/
│   ├── DeezerClient.kt      # gw-light: login, song.getData, get_url, download+ID3
│   ├── DeezerApi.kt         # REST pubblica + generateArl (mirror /us)
│   ├── GwModels.kt          # modelli tolleranti (GwEnvelope.error: JsonElement), StreamPlan
│   └── Crypto.kt            # Blowfish (deriveKey, decryptChunk) + StripeDecryptor
├── player/
│   ├── DeezerDataSource.kt  # DataSource ExoPlayer con decrittazione al volo
│   └── PreviewPlayer.kt     # playback full-track-first con fallback anteprima 30 s
├── ui/
│   ├── AppViewModel.kt      # stato ARL, login, download()
│   └── ...                  # Compose UI (Home, Cerca, Impostazioni, mini-player)
└── MainActivity.kt
```

Output APK: `preezer/app/build/outputs/apk/debug/app-debug.apk`
Installazione di test: `adb -s 192.168.188.23:34657 install -r app-debug.apk`

---

## 11. Note e limiti

- ARL generati free → max **MP3_128** (320 = Premium, FLAC = HiFi).
- Brani non disponibili (errore 2002) → fallback anteprima 30 s, comportamento corretto.
- Log di debug `android.util.Log` ancora presenti in `DeezerDataSource.kt`, `PreviewPlayer.kt`, `DeezerClient.kt` (`Preezer`, `PreezerDS`, `PreezerNet`) — da rimuovere/attutare in produzione.
- L'uso delle API private Deezer è a rischio (possibili cambi/blocchi lato server); ARL = credenziale di sessione: trattarla come una password.
