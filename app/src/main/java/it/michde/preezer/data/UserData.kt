package it.michde.preezer.data

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Backup portatile dei dati utente: preferiti, cronologia e liste importate. Niente credenziali. */
@Serializable
data class PreezerBackup(
    val schema: Int = SCHEMA,
    val exportedAt: Long = 0L,
    val favorites: List<Long> = emptyList(),
    val recent: List<Long> = emptyList(),
    val importedLists: List<ImportedList> = emptyList(),
) {
    companion object {
        const val SCHEMA = 1
    }
}

object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val nameDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun encode(backup: PreezerBackup): String = json.encodeToString(backup)

    fun decode(text: String): PreezerBackup {
        val backup = json.decodeFromString<PreezerBackup>(text)
        require(backup.schema in 1..PreezerBackup.SCHEMA) {
            "Versione backup ${backup.schema} non supportata"
        }
        return backup.copy(
            favorites = backup.favorites.filter { it > 0 }.distinct(),
            recent = backup.recent.filter { it > 0 }.distinct(),
            importedLists = backup.importedLists
                .filter { it.id.isNotBlank() }
                .distinctBy { it.id },
        )
    }

    fun fileName(nowMillis: Long): String {
        val day = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(nameDate)
        return "preezer-backup-$day.json"
    }
}

/** Cache locale di preferiti e cronologia: resta anche cambiando ARL o account Deezer. */
class LocalUserStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("preezer_user", Context.MODE_PRIVATE)

    fun favorites(): Set<Long> = ids("favorites").toSet()

    fun saveFavorites(ids: Collection<Long>) {
        save("favorites", ids.filter { it > 0 }.distinct().sorted())
    }

    fun recent(): List<Long> = ids("recent")

    fun saveRecent(ids: List<Long>) {
        save("recent", ids.filter { it > 0 }.distinct().take(50))
    }

    private fun ids(key: String): List<Long> = prefs.getString(key, "").orEmpty()
        .split(',')
        .mapNotNull { it.trim().toLongOrNull() }
        .filter { it > 0 }
        .distinct()

    private fun save(key: String, ids: Collection<Long>) {
        prefs.edit().putString(key, ids.joinToString(",")).apply()
    }
}
