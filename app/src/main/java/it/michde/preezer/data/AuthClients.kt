package it.michde.preezer.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val authJson = Json { ignoreUnknownKeys = true }

private fun formBody(params: Map<String, String>): String =
    params.entries.joinToString("&") {
        URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
    }

/** POST form/JSON -> (codice HTTP, corpo). */
internal suspend fun httpPost(
    url: String,
    body: String,
    contentType: String,
    headers: Map<String, String> = emptyMap(),
): Pair<Int, String> = withContext(Dispatchers.IO) {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15_000; readTimeout = 30_000
        doOutput = true
        setRequestProperty("Content-Type", contentType)
        setRequestProperty("User-Agent", YtMusicClient.UA)
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
    }
    conn.outputStream.use { it.write(body.toByteArray()) }
    val code = conn.responseCode
    val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
        ?.bufferedReader()?.readText().orEmpty()
    code to text
}

internal suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> =
    withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("User-Agent", YtMusicClient.UA)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        code to text
    }

private fun parseJson(text: String): JsonObject =
    runCatching { authJson.parseToJsonElement(text).jsonObject }.getOrElse { JsonObject(emptyMap()) }

private fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        ?.takeIf { it.isNotBlank() }

/**
 * Accesso Google con codice dispositivo (come l'app YouTube TV): l'utente approva
 * il codice in Chrome vero su google.com/device, niente login in WebView (bloccato
 * da Google). Credenziali pubbliche del client TV, usate da client open source
 * (yt-dlp, YouTube.js): possono ruotare, in quel caso va aggiornato qui.
 * Token solo in locale (SharedPreferences), mai nei log.
 */
object YtOAuth {
    private const val CLIENT_ID =
        "861556708454-d6dlm3lh05idd8npek18k6be8ba3oc68.apps.googleusercontent.com"
    private const val CLIENT_SECRET = "SboVhoG9s0rNafixCSGGKXAT"
    // openid/email/profile servono anche per l'accesso Shazam con Google
    // (scambio token con Firebase): un solo codice per entrambi.
    private const val SCOPE =
        "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content " +
            "https://www.googleapis.com/auth/youtube openid email profile"

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val intervalSec: Int,
        val expiresInSec: Int,
    )

    data class Tokens(val access: String, val refresh: String, val expiresAtMs: Long, val idToken: String = "")

    suspend fun requestCode(): DeviceCode {
        val (code, text) = httpPost(
            "https://www.youtube.com/o/oauth2/device/code",
            formBody(
                mapOf(
                    "client_id" to CLIENT_ID,
                    "scope" to SCOPE,
                    "device_id" to UUID.randomUUID().toString(),
                    "device_model" to "ytlr:preezer",
                ),
            ),
            "application/x-www-form-urlencoded",
        )
        val j = parseJson(text)
        if (code !in 200..299 || j.str("device_code") == null) {
            throw IOException("Google: impossibile ottenere il codice di accesso (errore $code)")
        }
        return DeviceCode(
            deviceCode = j.str("device_code")!!,
            userCode = j.str("user_code").orEmpty(),
            verificationUrl = j.str("verification_url") ?: "https://www.google.com/device",
            intervalSec = j["interval"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 5,
            expiresInSec = j["expires_in"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1800,
        )
    }

    sealed interface Poll {
        data class Pending(val slowDown: Boolean = false) : Poll
        data class Done(val tokens: Tokens) : Poll
    }

    /**
     * Un tentativo di polling. ATTENZIONE: questo endpoint legacy vuole il
     * parametro "code", non "device_code" (con device_code risponde subito
     * invalid_request e il codice spariva dopo pochi secondi).
     */
    suspend fun pollOnce(deviceCode: String): Poll {
        val (code, text) = httpPost(
            "https://www.youtube.com/o/oauth2/token",
            formBody(
                mapOf(
                    "client_id" to CLIENT_ID,
                    "client_secret" to CLIENT_SECRET,
                    "code" to deviceCode,
                    "grant_type" to "http://oauth.net/grant_type/device/1.0",
                ),
            ),
            "application/x-www-form-urlencoded",
        )
        val j = parseJson(text)
        j.str("access_token")?.let { access ->
            val expiresIn = j["expires_in"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 3600
            return Poll.Done(
                Tokens(
                    access, j.str("refresh_token").orEmpty(),
                    System.currentTimeMillis() + expiresIn * 1000,
                    j.str("id_token").orEmpty(),
                ),
            )
        }
        return when (j.str("error")) {
            "authorization_pending" -> Poll.Pending()
            "slow_down" -> Poll.Pending(slowDown = true)
            "access_denied" -> throw IOException("Accesso negato su Google: riprova e approva il codice")
            "expired_token" -> throw IOException("Codice scaduto: richiedine uno nuovo")
            else -> if (code in 200..299) Poll.Pending()
            else throw IOException("Google: accesso non riuscito (errore $code)")
        }
    }

    suspend fun refresh(refreshToken: String): Tokens {
        val (code, text) = httpPost(
            "https://oauth2.googleapis.com/token",
            formBody(
                mapOf(
                    "client_id" to CLIENT_ID,
                    "client_secret" to CLIENT_SECRET,
                    "refresh_token" to refreshToken,
                    "grant_type" to "refresh_token",
                ),
            ),
            "application/x-www-form-urlencoded",
        )
        val j = parseJson(text)
        val access = j.str("access_token") ?: throw IOException(
            when (j.str("error")) {
                "invalid_grant" -> "Accesso YouTube Music revocato o scaduto (invalid_grant): " +
                    "tocca «Rimuovi accesso» e rifai l'accesso con codice"
                else -> "Rinnovo accesso YouTube Music fallito (errore $code" +
                    (j.str("error")?.let { ", $it" } ?: "") + "): riprova, se persiste rifai l'accesso"
            },
        )
        val expiresIn = j["expires_in"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 3600
        return Tokens(access, j.str("refresh_token") ?: refreshToken,
            System.currentTimeMillis() + expiresIn * 1000)
    }
}

/**
 * Accesso Shazam con link via email (lo stesso flusso di shazam.com/privacy:
 * POST /services/configuration/.../web/auth -> email con customtoken ->
 * Firebase signInWithCustomToken). La libreria web (myshazam) non esiste più:
 * si prova a leggere i dati account da Firestore/RTDB/discovery con il token
 * dell'utente. Token solo in locale, mai nei log.
 */
object ShazamAuth {
    // Chiave web pubblica del progetto Firebase di Shazam (dal sito shazam.com).
    private const val FIREBASE_API_KEY = "AIzaSyCyLYwyWBmSKLkMPPbBMkE7CPejfOKhsiU"
    private const val FIREBASE_PROJECT = "api-project-1020531999467"

    data class Session(val idToken: String, val refreshToken: String, val uid: String, val email: String)

    /** Estrae il customtoken da un link email Shazam (o testo che lo contiene). */
    fun extractCustomToken(text: String): String? =
        Regex("""customtoken=([A-Za-z0-9._\-]+)""").find(text)?.groupValues?.get(1)

    /**
     * Invia l'email di accesso. Prima prova callback deep-link verso Preezer
     * (il link apre direttamente l'app), altrimenti callback ufficiale Shazam
     * (l'utente copia il link dall'email e lo incolla in Preezer).
     * @return true se vale il deep-link.
     */
    suspend fun sendEmailLink(email: String): Boolean {
        val deep = "preezer://shazam-login?key={key}&customtoken={customtoken}"
        val (deepOk, deepErr) = postAuth(email, deep)
        if (deepOk) return true
        val official = "https://www.shazam.com/validate-email/web_mobile" +
            "?key={key}&customtoken={customtoken}&redirect=/privacy/submit/download"
        val (officialOk, officialErr) = postAuth(email, official)
        if (officialOk) return false
        val detail = (officialErr ?: deepErr).orEmpty()
        throw IOException(
            if (detail.contains("not found", true) || detail.contains("no user", true) ||
                detail.contains("unknown", true) || detail.contains("404")
            ) {
                "Shazam non trova un account con questa email. Se nell'app Shazam sei " +
                    "entrato con Google, usa qui sopra «Accedi a Shazam con Google». " +
                    "Altrimenti controlla in Shazam: Impostazioni > account, e usa quella email"
            } else {
                "Shazam: email non inviata (${detail.take(60)}). Se nell'app Shazam sei entrato con Google, " +
                    "usa «Accedi a Shazam con Google»; altrimenti controlla in Shazam " +
                    "(Impostazioni > account) con che email sei entrato"
            },
        )
    }

    /** @return (ok, dettaglio errore grezzo per distinguere email sconosciuta). */
    private suspend fun postAuth(email: String, callback: String): Pair<Boolean, String?> {
        val body = """{"email":${jsonString(email)},"locale":"it","inid":"${UUID.randomUUID()}",""" +
            """"callback":${jsonString(callback)},"userAgent":${jsonString(YtMusicClient.UA)}}"""
        val (code, resp) = httpPost(
            "https://www.shazam.com/services/configuration/v1/it/IT/web/auth",
            body, "application/json",
            mapOf("Origin" to "https://www.shazam.com", "Referer" to "https://www.shazam.com/privacy"),
        )
        return (code in 200..299) to if (code in 200..299) null else "$code $resp"
    }

    /**
     * Accesso Shazam con Google: scambia il token Google (ottenuto col codice
     * dispositivo, scope openid/email/profile) con una sessione Firebase del
     * progetto Shazam (provider google.com, verificato attivo via
     * createAuthUri). Serve a chi nell'app Shazam è entrato con Google:
     * per lui il login email non trova nessun account.
     */
    suspend fun signInWithGoogle(accessToken: String, idToken: String): Session {
        if (accessToken.isBlank() && idToken.isBlank()) throw IOException("Prima approva il codice Google")
        // Prima access_token, poi id_token: Firebase verifica entrambi lato
        // Google, ma l'id_token del client TV ha audience non registrata nel
        // progetto Firebase di Shazam e viene rifiutato (400). L'access_token
        // ha una verifica diversa e può passare.
        val attempts = listOfNotNull(
            accessToken.takeIf { it.isNotBlank() }?.let { "access_token=$it&providerId=google.com" },
            idToken.takeIf { it.isNotBlank() }?.let { "id_token=$it&providerId=google.com" },
        )
        var lastCode = 0
        var lastDetail = ""
        for (postBody in attempts) {
            val (code, resp) = httpPost(
                "https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=$FIREBASE_API_KEY",
                """{"postBody":${jsonString(postBody)},"requestUri":"https://www.shazam.com/privacy",""" +
                    """"returnSecureToken":true,"returnIdpCredential":true}""",
                "application/json",
            )
            val j = parseJson(resp)
            j.str("idToken")?.let { token ->
                return Session(
                    token, j.str("refreshToken").orEmpty(), j.str("localId").orEmpty(),
                    j.str("email").orEmpty(),
                )
            }
            lastCode = code
            lastDetail = (j["error"] as? JsonObject)?.str("message").orEmpty()
            if (lastDetail.contains("OPERATION_NOT_ALLOWED")) break
        }
        throw IOException(shazamGoogleError(lastCode, lastDetail))
    }

    /** Messaggio con causa vera Firebase, senza token. */
    fun shazamGoogleError(code: Int, detail: String): String = when {
        detail.contains("OPERATION_NOT_ALLOWED") ->
            "Shazam ha disattivato l'accesso Google da app terze (errore $code): " +
                "usa «Accedi con email» con l'email dell'account Shazam"
        detail.contains("INVALID_IDP_RESPONSE") || detail.contains("audience", true) ->
            "Shazam rifiuta il token Google ottenuto col codice (errore $code: " +
                "il suo sistema non riconosce questo tipo di accesso Google). " +
                "Usa «Accedi con email»: metti l'email con cui sei entrato in Shazam " +
                "(controlla in Shazam: Impostazioni > account); se è il tuo Gmail, " +
                "metti quello e apri il link che ti arriva"
        detail.isNotBlank() ->
            "Accesso Shazam con Google non riuscito (errore $code: ${detail.take(100)}). " +
                "Prova «Accedi con email» con l'email dell'account Shazam"
        else ->
            "Accesso Shazam con Google non riuscito (errore $code). " +
                "Prova «Accedi con email» con l'email dell'account Shazam"
    }

    private fun jsonString(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** Completa l'accesso dal link email: customtoken -> sessione Firebase. */
    suspend fun completeFromLink(text: String, email: String): Session {
        val custom = extractCustomToken(text)
            ?: throw IllegalArgumentException(
                "Link non riconosciuto: incolla il link ricevuto via email da Shazam",
            )
        val (code, resp) = httpPost(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken?key=$FIREBASE_API_KEY",
            """{"token":${jsonString(custom)},"returnSecureToken":true}""",
            "application/json",
        )
        val j = parseJson(resp)
        val idToken = j.str("idToken")
            ?: throw IOException(
                if (code == 400) "Link Shazam scaduto o già usato: richiedi una nuova email"
                else "Accesso Shazam non riuscito (errore $code)",
            )
        return Session(idToken, j.str("refreshToken").orEmpty(), j.str("localId").orEmpty(), email)
    }

    suspend fun refresh(session: Session): Session {
        if (session.refreshToken.isBlank()) return session
        val (_, resp) = httpPost(
            "https://securetoken.googleapis.com/v1/token?key=$FIREBASE_API_KEY",
            formBody(mapOf("grant_type" to "refresh_token", "refresh_token" to session.refreshToken)),
            "application/x-www-form-urlencoded",
        )
        val j = parseJson(resp)
        val idToken = j.str("id_token") ?: return session
        return session.copy(
            idToken = idToken,
            refreshToken = j.str("refresh_token") ?: session.refreshToken,
            uid = j.str("user_id") ?: session.uid,
        )
    }

    /**
     * Legge la libreria dell'account provando le superfici note (Firestore, RTDB,
     * discovery v4) con il token dell'utente. Parsing generico titolo/artista.
     */
    suspend fun fetchLibrary(sessionIn: Session): Pair<Session, List<ImportedSong>> {
        val session = refresh(sessionIn)
        val auth = mapOf("Authorization" to "Bearer ${session.idToken}")
        val uid = session.uid
        val urls = mutableListOf<String>()
        if (uid.isNotBlank()) {
            for (path in listOf(
                "users/$uid/tags", "users/$uid/shazams", "users/$uid/library",
                "users/$uid/songs", "users/$uid/tracks", "library/$uid/tags",
                "tags/$uid", "users/$uid",
            )) {
                urls += "https://firestore.googleapis.com/v1/projects/$FIREBASE_PROJECT" +
                    "/databases/(default)/documents/$path?pageSize=300"
            }
            for (path in listOf("users/$uid/tags", "users/$uid/shazams", "users/$uid/library", "users/$uid")) {
                urls += "https://$FIREBASE_PROJECT.firebaseio.com/$path.json"
            }
            urls += "https://www.shazam.com/discovery/v4/it/IT/web/-/tag/$uid?limit=300"
        }
        for (url in urls) {
            val (code, text) = runCatching { httpGet(url, auth) }.getOrNull() ?: continue
            if (code !in 200..299 || text.length < 20) continue
            val songs = parseLibraryJson(text)
            if (songs.isNotEmpty()) return session to songs
        }
        throw IOException(
            "Accesso Shazam ok, ma la libreria non è leggibile da app terze " +
                "(Shazam ha chiuso la libreria web). I brani restano importabili " +
                "condividendo da Shazam verso Preezer",
        )
    }

    /** Estrae brani da JSON di forma ignota: oggetti con titolo+artista/sottotitolo. */
    fun parseLibraryJson(text: String): List<ImportedSong> {
        val root = runCatching { authJson.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ImportedSong>()
        fun firestoreValue(el: JsonElement?): String? {
            val obj = el as? JsonObject ?: return null
            return obj.str("stringValue") ?: obj.str("integerValue")
        }
        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    // Documento Firestore: {fields:{title:{stringValue:..},...}}
                    val fields = el["fields"] as? JsonObject
                    if (fields != null) {
                        val title = firestoreValue(fields["title"]) ?: firestoreValue(fields["name"])
                            ?: firestoreValue(fields["trackTitle"]) ?: firestoreValue(fields["songTitle"])
                        val artist = firestoreValue(fields["subtitle"]) ?: firestoreValue(fields["artist"])
                            ?: firestoreValue(fields["artistName"]) ?: ""
                        if (!title.isNullOrBlank()) {
                            out += ImportedSong(ImportParse.cleanTitle(title), ImportParse.cleanArtist(artist))
                        }
                    }
                    val title = el.str("title") ?: el.str("trackTitle") ?: el.str("songTitle")
                    val artist = el.str("subtitle") ?: el.str("artist") ?: el.str("artistName")
                    if (!title.isNullOrBlank() && !artist.isNullOrBlank() && el["fields"] == null) {
                        out += ImportedSong(
                            ImportParse.cleanTitle(title), ImportParse.cleanArtist(artist),
                            sourceId = el.str("key") ?: el.str("id") ?: "",
                        )
                    }
                    el.values.forEach(::walk)
                }
                is JsonArray -> el.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return out.filter { it.title.isNotBlank() }
            .distinctBy { ImportParse.matchKey(it) }.take(300)
    }
}
