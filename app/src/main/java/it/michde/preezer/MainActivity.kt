package it.michde.preezer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import it.michde.preezer.ui.AppViewModel
import it.michde.preezer.ui.PreezerApp
import it.michde.preezer.ui.PreezerTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Gentile: se negato, la musica suona lo stesso (niente notifica visibile).
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Notifica di riproduzione (controlli anche da lock screen): richiesta una
        // volta, senza insistere se l'utente la nega.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            PreezerTheme(forceDark = isTv) { PreezerApp(vm) }
        }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.handleSharedText(it) }
        }
        // Link di accesso Shazam via email aperto direttamente in Preezer.
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.toString()?.let { vm.handleSharedText(it) }
        }
    }

    // Niente pausa in onStop: la riproduzione continua in background e in Android Auto,
    // gestita dal PlaybackService. Passare l'ascolto all'app Deezer ufficiale mette in
    // pausa esplicitamente da UI (vedi PreezerApp), così non si sovrappongono.
}
