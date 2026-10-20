package it.michde.preezer

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import it.michde.preezer.ui.AppViewModel
import it.michde.preezer.ui.PreezerApp
import it.michde.preezer.ui.PreezerTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            PreezerTheme(forceDark = isTv) { PreezerApp(vm) }
        }
    }

    /** Le anteprime non continuano in background, né sopra l'app Deezer quando le si passa l'ascolto. */
    override fun onStop() {
        super.onStop()
        vm.player.pause()
    }
}
