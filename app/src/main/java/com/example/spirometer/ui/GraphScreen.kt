package com.example.spirometer.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.spirometer.data.SpirometerSession
import java.util.Calendar

@Composable
fun GraphScreen(
    sessions: List<SpirometerSession>,
    modifier: Modifier = Modifier,
) {
    var selected by remember { mutableStateOf(GraphRange.DAILY) }

    val points = remember(sessions, selected) {
        buildGraphPoints(sessions, selected)
    }
    val total = remember(points) { points.sumOf { it.value } }

    Column(modifier = modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Graphs", style = MaterialTheme.typography.titleMedium)

        TabRow(selectedTabIndex = selected.ordinal) {
            GraphRange.entries.forEach { range ->
                Tab(
                    selected = selected == range,
                    onClick = { selected = range },
                    text = { Text(range.title) },
                )
            }
        }

        if (sessions.isEmpty()) {
            Text("No sessions recorded yet.")
            Text(
                text = "Record a session first to see graphs.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Total volume: ${total} cc", color = MaterialTheme.colorScheme.onSurfaceVariant)
                VolumeLineChart(points = points)
            }
        }
    }
}

private enum class GraphRange(val title: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
}

private data class GraphPoint(
    val label: String,
    val value: Int,
)

@Composable
private fun VolumeLineChart(
    points: List<GraphPoint>,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) {
        Text(
            text = "No data in this range.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val density = LocalDensity.current
    val maxValue = points.maxOf { it.value }.coerceAtLeast(1)
    val n = points.size

    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }

    val leftPadDp = 8.dp
    val rightPadDp = 8.dp
    val topPadDp = 10.dp
    val bottomPadDp = 22.dp // x-axis labels

    val touchRadiusPx = with(density) { 14.dp.toPx() }

    val primary = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface

    val labelPaint = remember(labelColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor.toArgb()
            textAlign = Paint.Align.LEFT
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        selectedIndex?.let { idx ->
            val p = points.getOrNull(idx) ?: return@let
            Text(
                text = "${p.label}: ${p.value} cc",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Canvas(
            modifier = modifier
                .fillMaxWidth()
                .height(180.dp)
                .pointerInput(points, maxValue) {
                    detectTapGestures { tap ->
                        val leftPad = with(density) { leftPadDp.toPx() }
                        val rightPad = with(density) { rightPadDp.toPx() }
                        val topPad = with(density) { topPadDp.toPx() }
                        val bottomPad = with(density) { bottomPadDp.toPx() }

                        val chartLeft = leftPad
                        val chartRight = size.width - rightPad
                        val chartTop = topPad
                        val chartBottom = size.height - bottomPad

                        val chartWidth = (chartRight - chartLeft).coerceAtLeast(1f)
                        val chartHeight = (chartBottom - chartTop).coerceAtLeast(1f)

                        fun xForIndex(i: Int): Float {
                            if (n <= 1) return chartLeft
                            return chartLeft + (i.toFloat() / (n - 1).toFloat()) * chartWidth
                        }

                        fun yForValue(value: Int): Float {
                            val frac = (value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
                            return chartBottom - frac * chartHeight
                        }

                        var bestIndex: Int? = null
                        var bestDist2 = Float.POSITIVE_INFINITY

                        points.forEachIndexed { i, p ->
                            val dx = tap.x - xForIndex(i)
                            val dy = tap.y - yForValue(p.value)
                            val d2 = dx * dx + dy * dy
                            if (d2 < bestDist2) {
                                bestDist2 = d2
                                bestIndex = i
                            }
                        }

                        selectedIndex = if (bestIndex != null && bestDist2 <= touchRadiusPx * touchRadiusPx) {
                            bestIndex
                        } else {
                            null
                        }
                    }
                }
        ) {
            val leftPad = leftPadDp.toPx()
            val rightPad = rightPadDp.toPx()
            val topPad = topPadDp.toPx()
            val bottomPad = bottomPadDp.toPx()

            val chartLeft = leftPad
            val chartRight = size.width - rightPad
            val chartTop = topPad
            val chartBottom = size.height - bottomPad

        val chartWidth = (chartRight - chartLeft).coerceAtLeast(1f)
        val chartHeight = (chartBottom - chartTop).coerceAtLeast(1f)

        fun xForIndex(i: Int): Float {
            if (n <= 1) return chartLeft
            return chartLeft + (i.toFloat() / (n - 1).toFloat()) * chartWidth
        }

        fun yForValue(value: Int): Float {
            val frac = (value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
            return chartBottom - frac * chartHeight
        }

        // Subtle horizontal grid lines.
        val gridStroke = Stroke(width = 1.dp.toPx())
        for (j in 0..2) {
            val y = chartTop + (j / 2f) * chartHeight
            drawLine(
                color = gridColor,
                start = androidx.compose.ui.geometry.Offset(chartLeft, y),
                end = androidx.compose.ui.geometry.Offset(chartRight, y),
                strokeWidth = gridStroke.width,
            )
        }

        val linePath = Path()
        points.forEachIndexed { i, p ->
            val x = xForIndex(i)
            val y = yForValue(p.value)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }

        // Fill area under the line (stock-style).
        val areaPath = Path().apply {
            addPath(linePath)
            lineTo(chartRight, chartBottom)
            lineTo(chartLeft, chartBottom)
            close()
        }
        drawPath(
            path = areaPath,
            color = primary.copy(alpha = 0.16f),
            style = Fill,
        )

        // Main line.
        drawPath(
            path = linePath,
            color = primary,
            style = Stroke(width = 2.dp.toPx()),
        )

        // Points + selection highlight.
        val pointRadius = 3.dp.toPx()
        val selectedRadius = 6.dp.toPx()
        points.forEachIndexed { i, p ->
            val center = androidx.compose.ui.geometry.Offset(xForIndex(i), yForValue(p.value))
            if (selectedIndex == i) {
                drawCircle(color = primary, radius = selectedRadius, center = center)
                drawCircle(color = surface, radius = selectedRadius * 0.55f, center = center)
            }
            drawCircle(color = primary, radius = pointRadius, center = center)
        }

        // X-axis labels: show all for <= 12 points, otherwise show a few anchors.
        val labelIndices: List<Int> = if (n <= 12) {
            (0 until n).toList()
        } else {
            listOf(0, (n - 1) / 4, (n - 1) / 2, (3 * (n - 1)) / 4, n - 1)
                .distinct()
                .sorted()
        }

        with(density) {
            labelPaint.textSize = 11.sp.toPx()
        }

        val labelBaseline = size.height - 6.dp.toPx()
        labelIndices.forEach { i ->
            val label = points[i].label
            val x = xForIndex(i)
            val textWidth = labelPaint.measureText(label)
            val textX = (x - textWidth / 2f).coerceIn(0f, (size.width - textWidth).coerceAtLeast(0f))
            drawContext.canvas.nativeCanvas.drawText(label, textX, labelBaseline, labelPaint)
        }
        }
    }
}

private fun buildGraphPoints(
    sessions: List<SpirometerSession>,
    range: GraphRange,
): List<GraphPoint> {
    val now = Calendar.getInstance()
    return when (range) {
        GraphRange.DAILY -> buildDailyPoints(sessions, now)
        GraphRange.WEEKLY -> buildWeeklyPoints(sessions, now)
        GraphRange.MONTHLY -> buildMonthlyPoints(sessions, now)
        GraphRange.YEARLY -> buildYearlyPoints(sessions, now)
    }
}

private fun buildDailyPoints(sessions: List<SpirometerSession>, now: Calendar): List<GraphPoint> {
    val startOfDay = startOfDayMillis(now.timeInMillis)
    val endOfDay = startOfDay + DAY_MS

    val buckets = IntArray(24)
    sessions.forEach { s ->
        val t = s.startedAt
        if (t < startOfDay || t >= endOfDay) return@forEach
        val hour = ((t - startOfDay) / HOUR_MS).toInt().coerceIn(0, 23)
        buckets[hour] += volumeCc(s)
    }

    return (0 until 24).map { hour ->
        GraphPoint(label = hour.toString(), value = buckets[hour])
    }
}

private fun buildWeeklyPoints(sessions: List<SpirometerSession>, now: Calendar): List<GraphPoint> {
    val startOfWeek = startOfWeekMillis(now.timeInMillis)
    val endOfWeek = startOfWeek + 7L * DAY_MS

    val buckets = IntArray(7)
    sessions.forEach { s ->
        val t = startOfDayMillis(s.startedAt)
        if (t < startOfWeek || t >= endOfWeek) return@forEach
        val dayIndex = ((t - startOfWeek) / DAY_MS).toInt().coerceIn(0, 6)
        buckets[dayIndex] += volumeCc(s)
    }

    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    return (0 until 7).map { i ->
        GraphPoint(label = labels[i], value = buckets[i])
    }
}

private fun buildMonthlyPoints(sessions: List<SpirometerSession>, now: Calendar): List<GraphPoint> {
    val monthStart = startOfMonthMillis(now.timeInMillis)
    val daysInMonth = daysInMonth(now)
    val monthEnd = monthStart + daysInMonth.toLong() * DAY_MS

    val buckets = IntArray(daysInMonth)
    sessions.forEach { s ->
        val t = startOfDayMillis(s.startedAt)
        if (t < monthStart || t >= monthEnd) return@forEach
        val dayIndex = ((t - monthStart) / DAY_MS).toInt().coerceIn(0, daysInMonth - 1)
        buckets[dayIndex] += volumeCc(s)
    }

    return (1..daysInMonth).map { day ->
        GraphPoint(label = day.toString(), value = buckets[day - 1])
    }
}

private fun buildYearlyPoints(sessions: List<SpirometerSession>, now: Calendar): List<GraphPoint> {
    val yearStart = startOfYearMillis(now.timeInMillis)
    val nextYearStart = run {
        val c = Calendar.getInstance().apply {
            timeInMillis = yearStart
            add(Calendar.YEAR, 1)
        }
        c.timeInMillis
    }

    val buckets = IntArray(12)
    sessions.forEach { s ->
        val t = s.startedAt
        if (t < yearStart || t >= nextYearStart) return@forEach
        val c = Calendar.getInstance().apply { timeInMillis = t }
        val monthIndex = c.get(Calendar.MONTH).coerceIn(0, 11)
        buckets[monthIndex] += volumeCc(s)
    }

    val labels = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return (0 until 12).map { i ->
        GraphPoint(label = labels[i], value = buckets[i])
    }
}

private fun volumeCc(session: SpirometerSession): Int {
    var volume = 0
    if (session.ir1Detected == 1) volume += 600
    if (session.ir2Detected == 1) volume += 300
    if (session.ir3Detected == 1) volume += 300
    return volume
}

private const val DAY_MS = 24L * 60L * 60L * 1000L
private const val HOUR_MS = 60L * 60L * 1000L

private fun startOfDayMillis(timeMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = timeMs }
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun startOfWeekMillis(timeMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = timeMs }
    c.firstDayOfWeek = Calendar.MONDAY
    c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun startOfMonthMillis(timeMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = timeMs }
    c.set(Calendar.DAY_OF_MONTH, 1)
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun startOfYearMillis(timeMs: Long): Long {
    val c = Calendar.getInstance().apply { timeInMillis = timeMs }
    c.set(Calendar.MONTH, Calendar.JANUARY)
    c.set(Calendar.DAY_OF_MONTH, 1)
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun daysInMonth(now: Calendar): Int {
    val c = Calendar.getInstance().apply { timeInMillis = now.timeInMillis }
    return c.getActualMaximum(Calendar.DAY_OF_MONTH)
}
