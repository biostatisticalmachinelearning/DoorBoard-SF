package doorboard.app.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import doorboard.app.ui.theme.BoardColors
import doorboard.core.model.WeatherIcon
import kotlin.math.cos
import kotlin.math.sin

/** Simple vector weather icons, drawn in code so no icon library is needed. */
@Composable
fun WeatherGlyph(icon: WeatherIcon, isDay: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (icon) {
            WeatherIcon.CLEAR -> if (isDay) sun(center, size.minDimension * 0.42f) else moon(center, size.minDimension * 0.38f)
            WeatherIcon.MOSTLY_CLEAR -> {
                celestial(isDay, Offset(size.width * 0.42f, size.height * 0.42f), size.minDimension * 0.34f)
                cloud(Offset(size.width * 0.66f, size.height * 0.72f), size.minDimension * 0.42f, BoardColors.Cloud)
            }
            WeatherIcon.PARTLY_CLOUDY -> {
                celestial(isDay, Offset(size.width * 0.36f, size.height * 0.36f), size.minDimension * 0.3f)
                cloud(Offset(size.width * 0.56f, size.height * 0.64f), size.minDimension * 0.7f, BoardColors.Cloud)
            }
            WeatherIcon.CLOUDY -> {
                cloud(Offset(size.width * 0.62f, size.height * 0.46f), size.minDimension * 0.55f, BoardColors.CloudDark)
                cloud(Offset(size.width * 0.46f, size.height * 0.62f), size.minDimension * 0.75f, BoardColors.Cloud)
            }
            WeatherIcon.FOG -> fog()
            WeatherIcon.DRIZZLE -> {
                topCloud()
                drops(count = 3, length = 0.06f)
            }
            WeatherIcon.RAIN -> {
                topCloud()
                drops(count = 3, length = 0.16f)
            }
            WeatherIcon.HEAVY_RAIN -> {
                topCloud(BoardColors.CloudDark)
                drops(count = 4, length = 0.22f)
            }
            WeatherIcon.SHOWERS -> {
                celestial(isDay, Offset(size.width * 0.3f, size.height * 0.26f), size.minDimension * 0.22f)
                topCloud()
                drops(count = 2, length = 0.16f)
            }
            WeatherIcon.THUNDERSTORM -> {
                topCloud(BoardColors.CloudDark)
                bolt()
            }
            WeatherIcon.SNOW -> {
                topCloud()
                flakes()
            }
        }
    }
}

private fun DrawScope.celestial(isDay: Boolean, c: Offset, r: Float) = if (isDay) sun(c, r) else moon(c, r * 0.9f)

private fun DrawScope.sun(c: Offset, r: Float) {
    drawCircle(BoardColors.Sun, radius = r * 0.55f, center = c)
    val stroke = r * 0.13f
    repeat(8) { i ->
        val a = Math.toRadians(i * 45.0)
        val start = Offset(c.x + (r * 0.72f * cos(a)).toFloat(), c.y + (r * 0.72f * sin(a)).toFloat())
        val end = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
        drawLine(BoardColors.Sun, start, end, strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

private fun DrawScope.moon(c: Offset, r: Float) {
    val path = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(c, r))
    }
    val cut = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.45f, c.y - r * 0.35f), r * 0.85f))
    }
    val crescent = Path().apply { op(path, cut, androidx.compose.ui.graphics.PathOperation.Difference) }
    drawPath(crescent, BoardColors.Moon)
}

/** A cloud whose bounding box is centred on [c] with width [w]. */
private fun DrawScope.cloud(c: Offset, w: Float, color: androidx.compose.ui.graphics.Color) {
    val h = w * 0.5f
    val left = c.x - w / 2
    val bottom = c.y + h / 2
    drawRoundRect(
        color,
        topLeft = Offset(left, bottom - h * 0.55f),
        size = Size(w, h * 0.55f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * 0.28f),
    )
    drawCircle(color, radius = h * 0.42f, center = Offset(left + w * 0.34f, bottom - h * 0.5f))
    drawCircle(color, radius = h * 0.55f, center = Offset(left + w * 0.6f, bottom - h * 0.58f))
}

private fun DrawScope.topCloud(color: androidx.compose.ui.graphics.Color = BoardColors.Cloud) =
    cloud(Offset(size.width * 0.52f, size.height * 0.4f), size.minDimension * 0.82f, color)

private fun DrawScope.drops(count: Int, length: Float) {
    val top = size.height * 0.66f
    val span = size.width * 0.5f
    val startX = size.width * 0.5f - span / 2
    repeat(count) { i ->
        val x = startX + span * (i + 0.5f) / count
        drawLine(
            BoardColors.Rain,
            Offset(x, top),
            Offset(x - size.width * 0.06f, top + size.height * length + size.height * 0.04f),
            strokeWidth = size.minDimension * 0.07f,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.bolt() {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.56f, h * 0.56f)
        lineTo(w * 0.40f, h * 0.78f)
        lineTo(w * 0.52f, h * 0.78f)
        lineTo(w * 0.44f, h * 0.98f)
        lineTo(w * 0.66f, h * 0.70f)
        lineTo(w * 0.54f, h * 0.70f)
        lineTo(w * 0.62f, h * 0.56f)
        close()
    }
    drawPath(path, BoardColors.Bolt)
}

private fun DrawScope.flakes() {
    val r = size.minDimension * 0.05f
    listOf(0.32f to 0.76f, 0.52f to 0.86f, 0.72f to 0.76f).forEach { (x, y) ->
        drawCircle(BoardColors.TextPrimary, radius = r, center = Offset(size.width * x, size.height * y))
    }
}

private fun DrawScope.fog() {
    val stroke = size.minDimension * 0.08f
    listOf(0.3f to 0.8f, 0.5f to 0.9f, 0.7f to 0.75f).forEach { (y, widthFrac) ->
        val half = size.width * widthFrac / 2
        drawLine(
            BoardColors.Cloud,
            Offset(size.width / 2 - half, size.height * y),
            Offset(size.width / 2 + half, size.height * y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** Little "broadcast" arcs that mark a real-time prediction. */
@Composable
fun LiveGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round)
        val origin = Offset(0f, size.height)
        drawCircle(BoardColors.Live, radius = size.minDimension * 0.12f, center = Offset(size.width * 0.12f, size.height * 0.88f))
        listOf(0.5f, 0.9f).forEach { r ->
            val radius = size.minDimension * r
            drawArc(
                BoardColors.Live,
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(origin.x - radius, origin.y - radius),
                size = Size(radius * 2, radius * 2),
                style = stroke,
            )
        }
    }
}

/** A small clock face marking a timetable (scheduled) time. */
@Composable
fun ScheduledGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2
        val stroke = r * 0.22f
        drawCircle(BoardColors.Scheduled, radius = r - stroke / 2, center = center, style = Stroke(stroke))
        drawLine(BoardColors.Scheduled, center, Offset(center.x, center.y - r * 0.55f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(BoardColors.Scheduled, center, Offset(center.x + r * 0.4f, center.y), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}
