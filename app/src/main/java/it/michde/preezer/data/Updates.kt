package it.michde.preezer.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Controllo aggiornamenti tramite GitHub Releases del repository [REPO].
 *
 * Una release è considerata aggiornamento se:
 * - non è draft né prerelease;
 * - il tag (`vX.Y.Z` oppure `X.Y.Z`) è più recente della versione installata;
 * - contiene un asset `.apk`.
 *
 * Il repository è privato: l'API GitHub risponde 404 senza credenziali. In quel caso
 * serve un token GitHub (lettura repo) salvato dall'utente nelle Impostazioni; il token
 * resta solo in locale e non viene mai scritto nei log.
 */
object UpdateChecker {
    const val REPO = "mich-de/preezer"
    const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    const val API_ASSET = "https://api.github.com/repos/$REPO/releases/assets/"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    data class Asset(
        val id: Long = 0,
        val name: String = "",
        @SerialName("browser_download_url") val browserDownloadUrl: String = "",
        val size: Long = 0,
    )

    @Serializable
    data class Release(
        @SerialName("tag_name") val tagName: String = "",
        val name: String = "",
        val body: String = "",
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("html_url") val htmlUrl: String = "",
        val assets: List<Asset> = emptyList(),
    )

    data class AvailableUpdate(
        val version: String,
        val tag: String,
        val notes: String,
        val pageUrl: String,
        val assetId: Long,
        val assetName: String,
        val downloadUrl: String,
        val size: Long,
    )

    /** `v1.4.0`, `1.4`, `1.4.0-beta` → lista di numeri; vuota se il tag non è numerico. */
    fun parseVersion(value: String): List<Int> {
        val cleaned = value.trim().removePrefix("v").removePrefix("V")
        val match = Regex("""^(\d+(?:\.\d+)*)""").find(cleaned) ?: return emptyList()
        return match.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
    }

    /** `true` se [remote] è una versione più recente di [current] (confronto numerico). */
    fun isNewer(remote: String, current: String): Boolean {
        val r = parseVersion(remote)
        val c = parseVersion(current)
        if (r.isEmpty()) return false
        for (i in 0 until maxOf(r.size, c.size, 3)) {
            val a = r.getOrElse(i) { 0 }
            val b = c.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    fun parseRelease(body: String): Release? =
        runCatching { json.decodeFromString<Release>(body) }.getOrNull()

    fun pickApk(assets: List<Asset>): Asset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.isNotBlank() }
        return apks.firstOrNull { it.name.contains("release", ignoreCase = true) && !it.name.contains("unsigned", ignoreCase = true) }
            ?: apks.firstOrNull { it.name.contains("preezer", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    /** Traduce una release GitHub nell'aggiornamento disponibile, o null se non ce n'è uno. */
    fun availableFrom(release: Release, currentVersion: String): AvailableUpdate? {
        if (release.draft || release.prerelease) return null
        if (!isNewer(release.tagName, currentVersion)) return null
        val apk = pickApk(release.assets) ?: return null
        val version = release.tagName.trim().removePrefix("v").removePrefix("V")
        return AvailableUpdate(
            version = version,
            tag = release.tagName.trim(),
            notes = release.body.trim().take(1500),
            pageUrl = release.htmlUrl,
            assetId = apk.id,
            assetName = apk.name,
            downloadUrl = apk.browserDownloadUrl,
            size = apk.size,
        )
    }

    /**
     * Legge l'ultima release e restituisce l'aggiornamento se più recente di [currentVersion].
     * @throws IOException con messaggio leggibile su errori di rete/autenticazione.
     */
    suspend fun fetchLatest(currentVersion: String, token: String, userAgent: String): AvailableUpdate? {
        val http = newClient(30_000)
        try {
            val response = http.get(API_LATEST) {
                header("Accept", "application/vnd.github+json")
                header("X-GitHub-Api-Version", "2022-11-28")
                header("User-Agent", userAgent)
                if (token.isNotBlank()) header("Authorization", "Bearer ${token.trim()}")
            }
            val text = response.bodyAsText()
            val code = response.status.value
            if (response.status == HttpStatusCode.NotFound) {
                throw IOException(
                    if (token.isBlank()) {
                        "Nessuna release pubblicata, oppure repository privato: serve un token GitHub nelle Impostazioni"
                    } else {
                        "Nessuna release pubblicata nel repository"
                    },
                )
            }
            if (code == 401) throw IOException("Token GitHub non valido o scaduto")
            if (code == 403) {
                throw IOException(
                    if (text.contains("rate limit", ignoreCase = true)) {
                        "Limite richieste GitHub raggiunto: riprova più tardi"
                    } else {
                        "Accesso al repository negato: controlla il token GitHub"
                    },
                )
            }
            if (!response.status.isSuccess()) throw IOException("GitHub: errore $code")
            val release = parseRelease(text) ?: throw IOException("Risposta GitHub non leggibile")
            return availableFrom(release, currentVersion)
        } finally {
            http.close()
        }
    }

    /** Nome file locale stabile per l'APK di una versione. */
    fun apkFileName(version: String): String {
        val safe = version.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "update" }
        return "preezer-$safe.apk"
    }

    /**
     * Scarica l'APK dell'aggiornamento in `cacheDir/updates` e restituisce il file.
     * Con token e id asset usa l'API GitHub (funziona anche con repo privato).
     */
    suspend fun downloadApk(
        context: Context,
        update: AvailableUpdate,
        token: String,
        userAgent: String,
        onProgress: (Int) -> Unit = {},
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".apk") || f.name.endsWith(".tmp")) f.delete()
        }
        val target = File(dir, apkFileName(update.version))
        val tmp = File(dir, target.name + ".tmp")
        val viaApi = token.isNotBlank() && update.assetId != 0L
        val url = if (viaApi) "${API_ASSET}${update.assetId}" else update.downloadUrl
        val http = newClient(600_000)
        try {
            http.prepareGet(url) {
                header("User-Agent", userAgent)
                if (viaApi) {
                    header("Accept", "application/octet-stream")
                    header("Authorization", "Bearer ${token.trim()}")
                }
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    throw IOException("Download non riuscito (HTTP ${response.status.value})")
                }
                val total = response.contentLength() ?: update.size
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var lastPercent = -1
                tmp.outputStream().buffered().use { out ->
                    while (true) {
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n == -1) break
                        if (n > 0) {
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) {
                                val percent = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            http.close()
        }
        if (tmp.length() < 10_000) {
            tmp.delete()
            throw IOException("APK scaricato non valido")
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("Impossibile salvare l'APK scaricato")
        }
        return target
    }

    private fun newClient(requestTimeoutMs: Long): HttpClient = HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = requestTimeoutMs
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 60_000
        }
    }
}

/** Verifica e installazione dell'APK scaricato tramite il package installer di sistema. */
object UpdateInstaller {

    /** @return null se l'APK è valido per l'aggiornamento, altrimenti il motivo del rifiuto. */
    fun verifyApk(context: Context, file: File, currentVersionCode: Long): String? {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, 0)
        } ?: return "L'APK scaricato non è valido"
        if (info.packageName != context.packageName) return "L'APK scaricato non è Preezer"
        if (currentVersionCode > 0 && PackageInfoCompat.getLongVersionCode(info) < currentVersionCode) {
            return "L'APK scaricato è più vecchio della versione installata"
        }
        return null
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Avvia il package installer di sistema; richiede il permesso "app sconosciute". */
    fun install(context: Context, file: File): Result<Unit> = runCatching {
        if (!canInstall(context)) throw IllegalStateException("Consenti l'installazione di app sconosciute e riprova")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Apre la schermata di sistema per consentire l'installazione di app sconosciute a Preezer. */
    fun openInstallPermissionSettings(context: Context): Boolean = runCatching {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
