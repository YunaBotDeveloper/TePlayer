package app.yunaplayer

import android.app.UiModeManager
import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils

/** The user's choice between light and dark. */
enum class ThemeChoice(val label: String) { LIGHT("Light"), DARK("Dark"), SYSTEM("Follow system") }

/** With a font given, Typography fills in the bold "emphasized" styles. Without one they look like the normal ones. */
private val typography = Typography(fontFamily = FontFamily.SansSerif)

private var chosen by mutableStateOf<ThemeChoice?>(null) // null until it is changed, the saved one counts until then

private fun settings(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

@Composable
fun themeChoice(): ThemeChoice {
    val context = LocalContext.current
    val saved = remember { settings(context).getString("theme", null) }
    return chosen ?: ThemeChoice.entries.find { it.name == saved } ?: ThemeChoice.SYSTEM
}

fun chooseTheme(context: Context, choice: ThemeChoice) {
    chosen = choice
    settings(context).edit { putString("theme", choice.name) }
    if (Build.VERSION.SDK_INT >= 31) { // Android draws the launch screen before the app runs, so it has to know as well
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (choice) {
                ThemeChoice.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeChoice.DARK -> UiModeManager.MODE_NIGHT_YES
                ThemeChoice.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
        )
    }
}

/** Everything the app shows goes in here. */
@Composable
fun YunaPlayerTheme(content: @Composable () -> Unit) {
    val activity = LocalActivity.current as ComponentActivity
    val dark = when (themeChoice()) {
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }
    // The icons in the system bars must stay readable, and the activity is not recreated for a change. enableEdgeToEdge itself
    // goes back to the style of its first call whenever the phone is turned, so repeat it then.
    DisposableEffect(dark, LocalConfiguration.current) {
        val transparent = android.graphics.Color.TRANSPARENT
        val bars = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        activity.enableEdgeToEdge(bars, bars)
        onDispose {}
    }
    MaterialExpressiveTheme(colorScheme = if (dark) night else day, typography = typography, content = content)
}

// Black and white, like Mochy and SimpMusic: the colour on a page comes from its covers.
private val ink = Color(0xFF111111)
private val paper = Color(0xFFF4F4F4)
private val night = darkColorScheme(
    primary = paper, onPrimary = ink, primaryContainer = Color(0xFF2C2C2C), onPrimaryContainer = paper, inversePrimary = ink,
    secondary = Color(0xFFC8C8C8), onSecondary = ink, secondaryContainer = Color(0xFF2A2A2A), onSecondaryContainer = paper,
    tertiary = Color(0xFFC8C8C8), onTertiary = ink, tertiaryContainer = Color(0xFF2A2A2A), onTertiaryContainer = paper,
    background = Color.Black, onBackground = paper, surface = Color.Black, onSurface = paper,
    surfaceVariant = Color(0xFF2A2A2A), onSurfaceVariant = Color(0xFFABABAB), surfaceTint = paper,
    inverseSurface = paper, inverseOnSurface = ink, outline = Color(0xFF727272), outlineVariant = Color(0xFF333333),
    surfaceDim = Color.Black, surfaceBright = Color(0xFF303030), surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0F0F0F),
    surfaceContainer = Color(0xFF151515), surfaceContainerHigh = Color(0xFF1D1D1D), surfaceContainerHighest = Color(0xFF282828),
)
private val day = lightColorScheme(
    primary = ink, onPrimary = Color.White, primaryContainer = Color(0xFFE6E6E6), onPrimaryContainer = ink, inversePrimary = paper,
    secondary = Color(0xFF444444), onSecondary = Color.White, secondaryContainer = Color(0xFFE6E6E6), onSecondaryContainer = ink,
    tertiary = Color(0xFF444444), onTertiary = Color.White, tertiaryContainer = Color(0xFFE6E6E6), onTertiaryContainer = ink,
    background = Color.White, onBackground = ink, surface = Color.White, onSurface = ink,
    surfaceVariant = Color(0xFFE6E6E6), onSurfaceVariant = Color(0xFF5C5C5C), surfaceTint = ink,
    inverseSurface = ink, inverseOnSurface = paper, outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFFD2D2D2),
    surfaceDim = Color(0xFFDCDCDC), surfaceBright = Color.White, surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainer = Color(0xFFF3F3F3), surfaceContainerHigh = Color(0xFFEDEDED), surfaceContainerHighest = Color(0xFFE5E5E5),
)

/** The strongest colour of a cover. Takes a few milliseconds, and the picture must not be a hardware bitmap. */
fun mainColor(cover: Bitmap): Color? {
    if (Build.VERSION.SDK_INT < 27) return null // shortcut: Android 8.0 keeps the app's colours, WallpaperColors is newer
    val main = WallpaperColors.fromBitmap(cover)
    return listOfNotNull(main.primaryColor, main.secondaryColor, main.tertiaryColor).map { Color(it.toArgb()) }.maxBy { hct(it)[1] }
}

/**
 * The colours of the full-screen player. Hue and strength come from the cover, the brightness is fixed: every cover gives a clear
 * colour, a grey one stays grey, and the text is always as easy to read.
 */
fun ColorScheme.tintedBy(cover: Color): ColorScheme {
    val (hue, strength) = hct(cover)
    fun c(chroma: Float, tone: Float) = Color(ColorUtils.M3HCTToColor(hue, minOf(chroma, strength), tone))
    return if (surface.luminance() < .5f) copy(
        surface = c(32f, 8f), onSurface = c(8f, 96f), onSurfaceVariant = c(16f, 80f), surfaceContainerHighest = c(40f, 22f),
        primary = c(48f, 85f), onPrimary = c(48f, 15f), primaryContainer = c(48f, 85f), onPrimaryContainer = c(48f, 15f),
        secondaryContainer = c(40f, 25f), onSecondaryContainer = c(8f, 96f),
    ) else copy(
        surface = c(40f, 88f), onSurface = c(40f, 10f), onSurfaceVariant = c(40f, 30f), surfaceContainerHighest = c(40f, 80f),
        primary = c(60f, 35f), onPrimary = c(8f, 100f), primaryContainer = c(60f, 35f), onPrimaryContainer = c(8f, 100f),
        secondaryContainer = c(40f, 78f), onSecondaryContainer = c(40f, 10f),
    )
}

private fun hct(color: Color) = FloatArray(3).also { ColorUtils.colorToM3HCT(color.toArgb(), it) }
