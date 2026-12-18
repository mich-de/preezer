package it.michde.preezer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** "La tua musica": playlist YouTube Music importate, I miei Shazam, preferiti Deezer. */
@Composable
fun LibraryScreen(actions: Actions) {
    val vm = actions.vm
    var ytLink by remember { mutableStateOf("") }
    var shazamText by remember { mutableStateOf("") }
    var shazamEmail by remember { mutableStateOf(vm.shazamEmail) }
    var shazamLink by remember { mutableStateOf("") }
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()
            if (text.isNullOrBlank()) vm.importFileText("") else vm.importFileText(text)
        }
    }

    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    RefreshBox(
        refreshing = refreshing,
        onRefresh = {
            if (!refreshing) {
                refreshing = true
                scope.launch {
                    try {
                        if (vm.arl.isNotEmpty()) vm.refreshLibraryNow()
                        vm.reloadImports()
                    } finally {
                        refreshing = false
                    }
                }
            }
        },
    ) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), state = rememberLazyListState()) {
        item {
            Text(
                "La tua musica",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            )
            Text(
                "Le tue playlist YouTube Music e i tuoi Shazam, riproducibili qui e in Android Auto.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item { SectionTitle("YouTube Music") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val deviceCode = vm.ytDeviceCode
                when {
                    vm.ytConnected -> {
                        Text(
                            "Accesso attivo: playlist, brani piaciuti e cronologia del tuo account.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.syncYt() }, enabled = !vm.importing) {
                                Text("Sincronizza le mie playlist")
                            }
                            TextButton(onClick = { vm.clearYt() }) { Text("Rimuovi accesso") }
                        }
                    }
                    deviceCode != null && vm.googleCodePurpose == "yt" -> {
                        GoogleCodeCard(vm)
                    }
                    else -> {
                        Button(onClick = { vm.startYtDeviceLogin() }, enabled = !vm.importing) {
                            Text("Accedi con Google (codice)")
                        }
                        Text(
                            "Ti mostro un codice da approvare in Chrome con il tuo account Gmail: " +
                                "niente login dentro l'app, nessuna password salvata.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                OutlinedTextField(
                    value = ytLink,
                    onValueChange = { ytLink = it },
                    label = { Text("Oppure incolla link playlist YouTube") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { vm.importYtLink(ytLink); ytLink = "" },
                    enabled = ytLink.isNotBlank() && !vm.importing,
                ) { Text("Importa playlist dal link") }
            }
        }

        item { SectionTitle("Shazam") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.shazamConnected) {
                    Text(
                        "Accesso Shazam attivo" +
                            if (vm.shazamEmail.isNotBlank()) " (${vm.shazamEmail})" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.syncShazam() }, enabled = !vm.importing) {
                            Text("Sincronizza i miei Shazam")
                        }
                        TextButton(onClick = { vm.clearShazam() }) { Text("Rimuovi accesso") }
                    }
                } else if (vm.ytDeviceCode != null && vm.googleCodePurpose == "shazam") {
                    GoogleCodeCard(vm)
                } else {
                    Button(onClick = { vm.startShazamGoogleLogin() }, enabled = !vm.importing) {
                        Text("Accedi a Shazam con Google")
                    }
                    Text(
                        "Se nell'app Shazam sei entrato con Google, questa è la via giusta: " +
                            "codice da approvare in Chrome, come per YouTube Music.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Oppure accedi con email: deve essere quella dell'account Shazam " +
                            "(controlla in Shazam: Impostazioni > account). Ti arriva un link: " +
                            "aprilo, o copialo e incollalo qui sotto.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = shazamEmail,
                        onValueChange = { shazamEmail = it },
                        label = { Text("Email account Shazam") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { vm.sendShazamEmailLink(shazamEmail) },
                        enabled = shazamEmail.contains("@") && !vm.importing,
                    ) { Text("Accedi con email: inviami il link") }
                    OutlinedTextField(
                        value = shazamLink,
                        onValueChange = { shazamLink = it },
                        label = { Text("Link ricevuto via email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { vm.completeShazamLogin(shazamLink); shazamLink = "" },
                        enabled = shazamLink.isNotBlank() && !vm.importing,
                    ) { Text("Completa accesso Shazam") }
                }
                Text(
                    "Ripiego: da Shazam condividi un brano verso Preezer, oppure incolla qui link Shazam " +
                        "o righe \"Artista - Titolo\" (anche tante insieme).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = shazamText,
                    onValueChange = { shazamText = it },
                    label = { Text("Link Shazam o lista brani") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.importShazamText(shazamText); shazamText = "" },
                        enabled = shazamText.isNotBlank() && !vm.importing,
                    ) { Text("Aggiungi ai miei Shazam") }
                    TextButton(
                        onClick = { filePicker.launch(arrayOf("text/*")) },
                        enabled = !vm.importing,
                    ) { Text("Importa da file") }
                }
            }
        }

        if (vm.importing) {
            item {
                Row(
                    Modifier.padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text("Importazione e abbinamento brani in corso…")
                }
            }
        }

        item { SectionTitle("Liste importate") }
        if (vm.importedLists.isEmpty()) {
            item {
                Text(
                    "Ancora nessuna lista: accedi a YouTube Music o aggiungi i tuoi Shazam qui sopra.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(vm.importedLists.size) { i ->
            val list = vm.importedLists[i]
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(list.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${list.matched}/${list.songs.size} brani riproducibili",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { vm.open(Screen.ImportedDetail(list.id, list.title)) }) {
                    Text("Apri")
                }
                TextButton(onClick = { vm.deleteImported(list.id) }) { Text("Elimina") }
            }
        }

        item { SectionTitle("Deezer") }
        item {
            TextButton(onClick = { vm.open(Screen.Favorites) }) {
                Text("Preferiti Deezer")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    }
}


/** Codice Google: resta a schermo con countdown fino a scadenza vera (~30 min). */
@Composable
private fun GoogleCodeCard(vm: AppViewModel) {
    val context = LocalContext.current
    val code = vm.ytDeviceCode ?: return
    val left = vm.googleCodeSecondsLeft
    Text("1. Apri google.com/device in Chrome")
    Text(
        code.userCode,
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.ExtraBold,
    )
    Text(
        if (vm.googleCodeExpired) {
            "Codice scaduto. Tocca «Nuovo codice»: hai circa 30 minuti per inserirlo."
        } else {
            "2. Inserisci questo codice e approva con il tuo account Gmail. " +
                "Scade tra ${left / 60}:${(left % 60).toString().padStart(2, '0')} — " +
                "con calma, aprire Chrome non annulla niente. Poi torna qui."
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.googleCodeExpired) {
            Button(onClick = {
                if (vm.googleCodePurpose == "shazam") vm.startShazamGoogleLogin()
                else vm.startYtDeviceLogin()
            }) { Text("Nuovo codice") }
        } else {
            Button(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUrl)))
            }) { Text("Apri google.com/device") }
            TextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("codice Google", code.userCode))
            }) { Text("Copia codice") }
        }
        TextButton(onClick = { vm.cancelYtDeviceLogin() }) { Text("Annulla") }
    }
    if (!vm.googleCodeExpired) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("In attesa della tua approvazione…")
        }
    }
}

@Composable
fun ImportedDetailScreen(screen: Screen.ImportedDetail, actions: Actions) {
    val vm = actions.vm
    val list = vm.importedLists.firstOrNull { it.id == screen.id }
    if (list == null) {
        Centered { Text("Lista non più presente") }
        return
    }
    Loader("imported-${list.id}-${list.songs.size}", load = {
        val ids = list.songs.mapNotNull { it.deezerId }
        if (ids.isEmpty()) emptyList() else vm.api.tracksByIds(ids)
    }) { tracks ->
        val byId = tracks.associateBy { it.id }
        val ordered = list.songs.mapNotNull { it.deezerId?.let(byId::get) }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
            item {
                Text(
                    list.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(16.dp),
                )
                if (ordered.isNotEmpty()) {
                    Row(
                        Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = { vm.player.play(ordered, 0) }) { Text("Riproduci tutto") }
                        Button(onClick = { vm.player.playMix(ordered) }) { Text("Mix") }
                    }
                }
            }
            trackItems(ordered, vm, actions.openTrack, onArtist = { actions.artist(it) })
            val unmatched = list.songs.filter { it.deezerId == null }
            if (unmatched.isNotEmpty()) {
                item { SectionTitle("Non trovati su Deezer") }
                items(unmatched.size) { i ->
                    val s = unmatched[i]
                    Text(
                        "${s.artist} - ${s.title}".trim(' ', '-'),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
