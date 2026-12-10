package fr.hybridcoach.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.hybridcoach.R
import fr.hybridcoach.data.PlannedWorkout
import fr.hybridcoach.domain.Sport
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

internal val Lime = Color(0xFFF8FF79)
private val PisteInk = Color(0xFF171A10)
private val PisteFont = FontFamily(Font(R.font.piste_display, FontWeight.Black, FontStyle.Italic))

internal val Sport.color: Color
    get() = when (this) {
        Sport.RUN -> Lime
        Sport.STRENGTH -> Color(0xFFD9C8FF)
        Sport.RACE -> Color(0xFFFFC48A)
        Sport.REST -> Color(0xFFC5CDBE)
        Sport.OTHER -> Color(0xFFA8DEDC)
    }

internal val Sport.icon: ImageVector
    get() = when (this) {
        Sport.RUN -> Icons.AutoMirrored.Filled.DirectionsRun
        Sport.STRENGTH -> Icons.Default.FitnessCenter
        Sport.RACE -> Icons.Default.Flag
        Sport.REST -> Icons.Default.Bedtime
        Sport.OTHER -> Icons.Default.Bolt
    }

@Composable
internal fun Sport.ink(): Color =
    if (MaterialTheme.colorScheme.background == PisteLight.background) {
        when (this) {
            Sport.RUN -> Color(0xFF515A19)
            Sport.STRENGTH -> Color(0xFF5C437D)
            Sport.RACE -> Color(0xFF844420)
            Sport.REST -> Color(0xFF4D6550)
            Sport.OTHER -> Color(0xFF285D5C)
        }
    } else color

private val PisteDark = darkColorScheme(
    primary = Lime, onPrimary = PisteInk,
    primaryContainer = Color(0xFF363D1F), onPrimaryContainer = Lime,
    secondary = Color(0xFFD9C8FF), secondaryContainer = Color(0xFF38304A),
    onSecondaryContainer = Color(0xFFF1E7FF),
    background = Color(0xFF111210), onBackground = Color(0xFFF7F4ED),
    surface = Color(0xFF191B17), onSurface = Color(0xFFF7F4ED),
    surfaceVariant = Color(0xFF292C25), onSurfaceVariant = Color(0xFFB8BAAE),
    surfaceContainerLowest = Color(0xFF111210), surfaceContainerLow = Color(0xFF191B17),
    surfaceContainer = Color(0xFF20221D), surfaceContainerHigh = Color(0xFF282B24),
    surfaceContainerHighest = Color(0xFF30332B),
    outline = Color(0xFF919486), outlineVariant = Color(0xFF36392F),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF532923),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val PisteLight = lightColorScheme(
    primary = Color(0xFF485017), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9EFAB), onPrimaryContainer = Color(0xFF2A300D),
    secondary = Color(0xFF5C437D), secondaryContainer = Color(0xFFECE3F6),
    onSecondaryContainer = Color(0xFF352249),
    background = Color(0xFFF5F4EB), onBackground = Color(0xFF22231C),
    surface = Color(0xFFFFFDF7), onSurface = Color(0xFF22231C),
    surfaceVariant = Color(0xFFE8E8DA), onSurfaceVariant = Color(0xFF56594E),
    surfaceContainerLowest = Color(0xFFFFFDF8), surfaceContainerLow = Color(0xFFFFFDF7),
    surfaceContainer = Color(0xFFF0EFE5), surfaceContainerHigh = Color(0xFFE8E7DC),
    surfaceContainerHighest = Color(0xFFDFE1D2), outline = Color(0xFF707365),
    outlineVariant = Color(0xFFD0D1C2),
)

private val DefaultType = Typography()
private val PisteType = Typography(
    displayLarge = TextStyle(
        fontFamily = PisteFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
        fontSize = 62.sp, lineHeight = 61.sp, letterSpacing = (-2.8).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = PisteFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
        fontSize = 42.sp, lineHeight = 42.sp, letterSpacing = (-1.6).sp,
    ),
    headlineLarge = DefaultType.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
    headlineMedium = DefaultType.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
    titleLarge = DefaultType.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.35).sp),
    titleMedium = DefaultType.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = DefaultType.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.75.sp),
)

@Composable
fun HybridTheme(theme: String, content: @Composable () -> Unit) {
    val dark = if (theme == "system") isSystemInDarkTheme() else theme != "light"
    MaterialTheme(
        colorScheme = if (dark) PisteDark else PisteLight,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(5.dp), small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(15.dp),
            extraLarge = RoundedCornerShape(20.dp),
        ),
        typography = PisteType,
        content = content,
    )
}

@Composable
internal fun PistePanel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, color,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun PisteTile(icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Surface(modifier.size(36.dp), shape = MaterialTheme.shapes.small, color = tint.copy(alpha = 0.14f)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
internal fun PisteWeekStrip(
    week: LocalDate,
    selected: LocalDate,
    workouts: Map<LocalDate, List<PlannedWorkout>>,
    select: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(7) { index ->
            val day = week.plusDays(index.toLong())
            val shortName = day.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.FRENCH)
            val sessions = workouts[day].orEmpty()
            val active = day == selected
            val tile by animateColorAsState(
                if (active) colors.primary else colors.surfaceContainerHigh,
                tween(PisteMotion.Quick), label = "Jour sélectionné",
            )
            val ink = if (active) colors.onPrimary else colors.onSurface
            Surface(
                selected = active, onClick = { select(day) },
                modifier = Modifier.weight(1f).heightIn(min = 58.dp).semantics {
                    contentDescription = "${dateLabel(day.toString())}, ${sessions.size} séance(s)"
                },
                shape = MaterialTheme.shapes.small, color = tile, contentColor = ink,
            ) {
                Column(
                    Modifier.padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(shortName.trimEnd('.'), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), maxLines = 1)
                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
                    if (sessions.isEmpty()) Spacer(Modifier.size(4.dp))
                    else Surface(
                        Modifier.size(4.dp), shape = RoundedCornerShape(50),
                        color = if (active) ink else sessions.first().sport.ink(),
                    ) {}
                }
            }
        }
    }
}

internal object PisteMotion {
    const val Quick = 155
    const val Enter = 235
    const val Exit = 155
}
