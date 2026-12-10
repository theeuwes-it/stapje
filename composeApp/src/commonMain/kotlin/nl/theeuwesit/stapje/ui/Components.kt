package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF2F6F62),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBE2),
    onPrimaryContainer = Color(0xFF0B2A23),
    secondary = Color(0xFF52635E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE8E3),
    onSecondaryContainer = Color(0xFF101F1B),
    tertiary = Color(0xFFA4552F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE0D0),
    onTertiaryContainer = Color(0xFF3A1607),
    background = Color(0xFFF4F6F4),
    onBackground = Color(0xFF191C1B),
    surface = Color(0xFFF4F6F4),
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFE1E6E3),
    onSurfaceVariant = Color(0xFF424946),
)

// Donkere tegenhanger van dezelfde groene en oranje tinten. De surfaceContainer-kleuren staan er
// expliciet bij: de standaardwaarden van Material zijn paarsig en vallen in het donker op.
private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF8FD3C2),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF1A5246),
    onPrimaryContainer = Color(0xFFCDEBE2),
    secondary = Color(0xFFB6CCC5),
    onSecondary = Color(0xFF213530),
    secondaryContainer = Color(0xFF384B46),
    onSecondaryContainer = Color(0xFFDDE8E3),
    tertiary = Color(0xFFFFB693),
    onTertiary = Color(0xFF561F05),
    tertiaryContainer = Color(0xFF4E2F22),
    onTertiaryContainer = Color(0xFFFFE0D0),
    background = Color(0xFF101413),
    onBackground = Color(0xFFE0E3E1),
    surface = Color(0xFF101413),
    onSurface = Color(0xFFE0E3E1),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C4),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3F4945),
    surfaceContainerLowest = Color(0xFF0B0F0E),
    surfaceContainerLow = Color(0xFF181D1B),
    surfaceContainer = Color(0xFF1C2120),
    surfaceContainerHigh = Color(0xFF262B2A),
    surfaceContainerHighest = Color(0xFF313635),
)

/** Kleuren die Material niet kent: kaarten, scores en grafieken. */
@Immutable
data class StapjeColors(
    val card: Color,
    /** Score 0..10: slecht, midden, goed. */
    val scoreBad: Color,
    val scoreMiddle: Color,
    val scoreGood: Color,
    /** Tekst op een gekozen scoreknop. */
    val onScore: Color,
    // Grafieken. Goed/slecht loopt van oranje via grijs naar groen: beter te onderscheiden
    // bij kleurenblindheid dan rood/groen. Uitgelichte reeksen gebruiken de hoofdkleur van de app.
    val chartAccent: Color,
    val chartBad: Color,
    val chartNeutral: Color,
    val chartMuted: Color,
    val chartBaseline: Color,
    val chartEmpty: Color,
    /** Getal in een heatmapvakje bij een uitgesproken (erg goede of slechte) kleur. */
    val heatTextOnStrong: Color,
    /** Getal in een heatmapvakje bij een kleur rond het midden. */
    val heatTextOnWeak: Color,
) {
    /** g: 0 = slecht, 1 = goed. */
    fun goodnessColor(g: Float): Color =
        if (g < 0.5f) lerp(chartBad, chartNeutral, g * 2) else lerp(chartNeutral, chartAccent, (g - 0.5f) * 2)
}

private val LightStapjeColors = StapjeColors(
    card = Color.White,
    scoreBad = Color(0xFFD0533F),
    scoreMiddle = Color(0xFFE0A526),
    scoreGood = Color(0xFF3E9B6A),
    onScore = Color.White,
    chartAccent = Color(0xFF2F6F62),
    chartBad = Color(0xFFB4562A),
    chartNeutral = Color(0xFFDAD8D0),
    chartMuted = Color(0xFFB4B2A9),
    chartBaseline = Color(0xFFC2C2C2),
    chartEmpty = Color(0xFFF0F0EC),
    heatTextOnStrong = Color.White,
    heatTextOnWeak = Color(0xFF2C2C2A),
)

private val DarkStapjeColors = StapjeColors(
    card = Color(0xFF1C2120),
    scoreBad = Color(0xFFE57360),
    scoreMiddle = Color(0xFFE8B84A),
    scoreGood = Color(0xFF5DB888),
    onScore = Color(0xFF101413),
    chartAccent = Color(0xFF7CCBB7),
    chartBad = Color(0xFFE0875C),
    chartNeutral = Color(0xFF4A504E),
    chartMuted = Color(0xFF5E6563),
    chartBaseline = Color(0xFF5C6461),
    chartEmpty = Color(0xFF262B2A),
    heatTextOnStrong = Color(0xFF101413),
    heatTextOnWeak = Color(0xFFE0E3E1),
)

private val LocalStapjeColors = staticCompositionLocalOf { LightStapjeColors }

/** De extra app-kleuren bij het huidige (lichte of donkere) thema. */
val stapjeColors: StapjeColors
    @Composable @ReadOnlyComposable get() = LocalStapjeColors.current

/** Volgt de lichte of donkere modus van het toestel of de browser. */
@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStapjeColors provides if (darkTheme) DarkStapjeColors else LightStapjeColors) {
        MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, content = content)
    }
}

/** Kleur voor een score 0..10. Bij pijn is hoog slecht, bij energie/gevoel is hoog goed. */
@Composable
@ReadOnlyComposable
fun scoreColor(value: Int, highIsGood: Boolean): Color {
    val c = stapjeColors
    val goodness = (if (highIsGood) value else 10 - value) / 10f
    return if (goodness < 0.5f) {
        lerp(c.scoreBad, c.scoreMiddle, goodness * 2)
    } else {
        lerp(c.scoreMiddle, c.scoreGood, (goodness - 0.5f) * 2)
    }
}

@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = stapjeColors.card),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

/** Grote - en + knoppen met stappen van een half uur. */
@Composable
fun HoursStepper(
    value: Double,
    onChange: (Double) -> Unit,
    min: Double = 0.0,
    max: Double = 16.0,
    step: Double = 0.5,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(
            onClick = { onChange((value - step).coerceAtLeast(min)) },
            enabled = value > min,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(52.dp),
        ) { Text("-", fontSize = 24.sp) }
        Text(
            "${formatHours(value)} uur",
            modifier = Modifier.widthIn(min = 104.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
        )
        FilledTonalButton(
            onClick = { onChange((value + step).coerceAtMost(max)) },
            enabled = value < max,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(52.dp),
        ) { Text("+", fontSize = 24.sp) }
    }
}

/** Vraag met een rij van 0 t/m 10: één tik om te antwoorden. */
@Composable
fun ScoreQuestion(
    title: String,
    lowLabel: String,
    highLabel: String,
    value: Int?,
    highIsGood: Boolean,
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (value != null) {
                Text(
                    "$value",
                    fontWeight = FontWeight.Bold,
                    color = scoreColor(value, highIsGood),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in 0..10) {
                val selected = value == i
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) scoreColor(i, highIsGood) else MaterialTheme.colorScheme.surfaceVariant,
                        )
                        .clickable { onChange(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$i",
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) stapjeColors.onScore else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(lowLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(highLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Klein gekleurd label, bijv. "Pijn 5". */
@Composable
fun ScoreBadge(label: String, value: Int, highIsGood: Boolean) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(scoreColor(value, highIsGood).copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            "$label $value",
            style = MaterialTheme.typography.labelMedium,
            color = scoreColor(value, highIsGood),
            fontWeight = FontWeight.SemiBold,
        )
    }
}
