package dev.natiyoni.tena.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.natiyoni.tena.R
import dev.natiyoni.tena.core.Level

// Blue ink on white, readable in sunlight. Dynamic colour is off on purpose: a wallpaper must not be able
// to change what pink, yellow and green mean.
private val light = lightColorScheme(
    primary = Color(0xFF1F3A6E), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE5F7), onPrimaryContainer = Color(0xFF10264F),
    secondary = Color(0xFF46546C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5F7), onSecondaryContainer = Color(0xFF10264F),
    background = Color.White, onBackground = Color(0xFF16202F),
    surface = Color.White, onSurface = Color(0xFF16202F),
    surfaceVariant = Color(0xFFEDF1F7), onSurfaceVariant = Color(0xFF46546C),
    surfaceContainer = Color(0xFFF1F4F9), surfaceContainerHigh = Color(0xFFE8EDF5), surfaceContainerHighest = Color(0xFFE0E6F0),
    outline = Color(0xFF6B7890), outlineVariant = Color(0xFFCBD3E0),
    error = Color(0xFFA3123F), onError = Color.White,
)

private val dark = darkColorScheme(
    primary = Color(0xFFB2C7F4), onPrimary = Color(0xFF10264F),
    primaryContainer = Color(0xFF2B457A), onPrimaryContainer = Color(0xFFDCE5F7),
    secondary = Color(0xFFBBC6DA), onSecondary = Color(0xFF24304A),
    secondaryContainer = Color(0xFF2B457A), onSecondaryContainer = Color(0xFFDCE5F7),
    background = Color(0xFF111824), onBackground = Color(0xFFE4E9F2),
    surface = Color(0xFF111824), onSurface = Color(0xFFE4E9F2),
    surfaceVariant = Color(0xFF253042), onSurfaceVariant = Color(0xFFBBC6DA),
    surfaceContainer = Color(0xFF1A2332), surfaceContainerHigh = Color(0xFF222D3F), surfaceContainerHighest = Color(0xFF2B374B),
    outline = Color(0xFF8B98AF), outlineVariant = Color(0xFF3B475C),
    error = Color(0xFFFFB1C4), onError = Color(0xFF5E0021),
)

@Composable
fun TenaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (darkTheme) dark else light, content = content)

@Immutable
data class LevelLook(val fill: Color, val ink: Color, val title: Int, val body: Int, val icon: Int)

/**
 * Health workers already read the printed chart booklet by row colour: pink means refer, yellow means treat,
 * green means care at home. The app uses the same colours in both themes, always with words and an icon.
 */
fun look(level: Level): LevelLook = when (level) {
    Level.URGENT_REFERRAL -> LevelLook(Color(0xFFF5A8BE), Color(0xFF4A0019), R.string.level_urgent, R.string.level_urgent_body, R.drawable.ic_warning)
    Level.SAME_DAY -> LevelLook(Color(0xFFF6D667), Color(0xFF332600), R.string.level_same_day, R.string.level_same_day_body, R.drawable.ic_schedule)
    Level.FOLLOW_UP -> LevelLook(Color(0xFFFBEBB0), Color(0xFF332600), R.string.level_follow_up, R.string.level_follow_up_body, R.drawable.ic_schedule)
    Level.HOME_CARE -> LevelLook(Color(0xFFA5D6A0), Color(0xFF0C2E0A), R.string.level_home, R.string.level_home_body, R.drawable.ic_check)
    Level.INCOMPLETE -> LevelLook(Color(0xFFD5DCE8), Color(0xFF16202F), R.string.level_incomplete, R.string.level_incomplete_body, R.drawable.ic_warning)
    Level.AGE_NOT_COVERED -> LevelLook(Color(0xFFD5DCE8), Color(0xFF16202F), R.string.level_age, R.string.level_age_body, R.drawable.ic_warning)
}
