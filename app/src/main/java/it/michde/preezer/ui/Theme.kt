package it.michde.preezer.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Palette ispirata all'app Deezer (fatti estratti dal pacchetto ufficiale): nero puro,
// viola brand #A238FF, superfici grigio-viola, testo bianco. Solo valori cromatici,
// nessun marchio/font proprietario.
private val DeezerViolet = Color(0xFFA238FF)       // viola brand
private val DeezerVioletBright = Color(0xFFC77BFF) // viola chiaro (secondary)
private val OnViolet = Color(0xFFFFFFFF)

private val DeezerBlack = Color(0xFF000000)        // background/surface (nero puro)
private val Surface1 = Color(0xFF17161B)           // surfaceContainer
private val Surface2 = Color(0xFF211F26)           // surfaceContainerHigh
private val Surface3 = Color(0xFF2C2A32)           // surfaceContainerHighest
private val OutlineDz = Color(0xFF38353F)
private val OnBlackVariant = Color(0xFFA7A3B0)     // testo secondario

private val Dark = darkColorScheme(
    primary = DeezerViolet,
    onPrimary = OnViolet,
    primaryContainer = DeezerViolet,
    onPrimaryContainer = OnViolet,
    secondary = DeezerVioletBright,
    onSecondary = OnViolet,
    background = DeezerBlack,
    onBackground = Color(0xFFFFFFFF),
    surface = DeezerBlack,
    onSurface = Color(0xFFFFFFFF),
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface3,
    surfaceVariant = Surface1,
    onSurfaceVariant = OnBlackVariant,
    outline = OutlineDz,
    outlineVariant = OutlineDz,
)

private val Light = lightColorScheme(
    primary = Color(0xFF7A1FD6),
    onPrimary = OnViolet,
    primaryContainer = Color(0xFFEEDCFF),
    onPrimaryContainer = Color(0xFF2B0050),
    secondary = DeezerViolet,
    onSecondary = OnViolet,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1B1720),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1720),
    surfaceContainer = Color(0xFFF3EFF7),
    surfaceContainerHigh = Color(0xFFEAE4F1),
    surfaceContainerHighest = Color(0xFFE3DCEC),
    surfaceVariant = Color(0xFFF3EFF7),
    onSurfaceVariant = Color(0xFF5B5566),
    outline = Color(0xFFD6CFE0),
    outlineVariant = Color(0xFFD6CFE0),
)

/** Musica: sempre scura su TV; segue il sistema su dispositivi, scuro di default. */
@Composable
fun PreezerTheme(forceDark: Boolean, content: @Composable () -> Unit) {
    val dark = forceDark || isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !forceDark && !dark ->
            dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
