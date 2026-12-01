package doorboard.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Board palette: near-black ground, high-contrast text, a few meaningful accents. */
object BoardColors {
    val Background = Color(0xFF0B0D10)
    val Surface = Color(0xFF151A21)
    val SurfaceRaised = Color(0xFF1E252E)
    val TextPrimary = Color(0xFFF2F4F7)
    val TextSecondary = Color(0xFF9AA3AE)
    val TextMuted = Color(0xFF6B7480)

    /** Real-time predictions (the green Google Maps uses for live departures). */
    val Live = Color(0xFF4ADE80)

    /** Timetable-only times. */
    val Scheduled = Color(0xFF8A939E)

    val Rain = Color(0xFF4EA8FF)
    /** Low rain chances: still blue, but quieter. */
    val RainDim = Color(0xFF3A79B8)
    /** Wind speeds and their key. Windy hours use [Windy]. */
    val WindText = Color(0xFFE3CC5A)
    val Windy = Color(0xFFFFB547)
    val Sun = Color(0xFFFFC94D)
    val Moon = Color(0xFFE6E1C5)
    val Cloud = Color(0xFFC9D1DA)
    val CloudDark = Color(0xFF8C96A3)
    val Bolt = Color(0xFFFFD93D)

    val WarningBg = Color(0xFF8E1B1B)
    val WarningText = Color(0xFFFFFFFF)
    val AdvisoryBg = Color(0xFF4A3410)
    val AdvisoryText = Color(0xFFFFD58A)
    val InfoBg = Color(0xFF1F2B38)
    val InfoText = Color(0xFFD5E3F2)

    val LeaveChip = Color(0xFF2B6CB0)
    val LastTag = Color(0xFFFFB547)
    val Stale = Color(0xFFFF6B6B)

    /** The advisory icon and popup. */
    val AlertRed = Color(0xFFFF5252)
    val AlertBoxBg = Color(0xFF7A1414)
    val InfoBoxBg = Color(0xFF123A63)
    val AdvisoryBoxBg = Color(0xFF5A3A06)
}

private val TabularNums = "tnum"

/** Type sizes chosen for reading from about 1.5 m away. */
object BoardType {
    val Clock = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TabularNums, lineHeight = 30.sp)
    val Minutes = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TabularNums, lineHeight = 32.sp)
    val Label = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
    val CardTitle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
    val Small = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = TabularNums)
    val Tiny = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontFeatureSettings = TabularNums)
    val BigTemp = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TabularNums, lineHeight = 44.sp)
    val HourTemp = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TabularNums, lineHeight = 18.sp)
}

@Composable
fun DoorBoardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = BoardColors.Background,
            surface = BoardColors.Surface,
            onBackground = BoardColors.TextPrimary,
            onSurface = BoardColors.TextPrimary,
            primary = BoardColors.Live,
        ),
        content = content,
    )
}
