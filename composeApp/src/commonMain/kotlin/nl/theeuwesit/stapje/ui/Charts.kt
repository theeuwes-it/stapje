package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.Metric
import nl.theeuwesit.stapje.model.Point
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.Stats
import nl.theeuwesit.stapje.model.TimeOfDay
import nl.theeuwesit.stapje.reminder.ReminderLogic
import kotlin.math.roundToInt

// Kleuren voor de grafieken. Goed/slecht loopt van oranje via grijs naar groen: beter te onderscheiden
// bij kleurenblindheid dan rood/groen. Uitgelichte reeksen gebruiken de hoofdkleur van de app.
private val ChartAccent = Color(0xFF2F6F62)
private val ChartBad = Color(0xFFB4562A)
private val ChartNeutral = Color(0xFFDAD8D0)
private val ChartMuted = Color(0xFFB4B2A9)
private val ChartBaseline = Color(0xFFC2C2C2)
private val ChartEmpty = Color(0xFFF0F0EC)

private const val WEEKS = 6
private const val MONTH_DAYS = 30

/** 0 = slecht, 1 = goed, ongeacht of hoog bij deze vraag goed of slecht is. */
private fun goodness(value: Double, highIsGood: Boolean): Float =
    ((if (highIsGood) value else 10 - value) / 10).toFloat().coerceIn(0f, 1f)

private fun goodnessColor(g: Float): Color =
    if (g < 0.5f) lerp(ChartBad, ChartNeutral, g * 2) else lerp(ChartNeutral, ChartAccent, (g - 0.5f) * 2)

private fun hasAny(points: List<Point>) = points.any { it.value != null }

/** Rangschikt kleine grafieken in twee kolommen. */
@Composable
private fun <T> TwoColumns(items: List<T>, content: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { Box(Modifier.weight(1f)) { content(it) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ChartHeader(title: String, detail: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(
        detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun AxisLabels(start: String, end: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(start, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(end, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Kolom met afgeronde bovenkant en rechte onderkant op de basislijn. */
private fun DrawScope.column(x: Float, width: Float, top: Float, bottom: Float, color: Color) {
    val r = minOf(3.dp.toPx(), width / 2, (bottom - top) / 2).coerceAtLeast(0f)
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                left = x, top = top, right = x + width, bottom = bottom,
                topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
                bottomLeftCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = CornerRadius.Zero,
            ),
        )
    }
    drawPath(path, color)
}

/** Index van de dichtstbijzijnde kolom of dag bij een tik op x. */
private fun indexAt(x: Float, width: Float, count: Int): Int =
    (x / width * count).toInt().coerceIn(0, count - 1)

// ---------------------------------------------------------------------------------------------
// A. Gemiddelde per week
// ---------------------------------------------------------------------------------------------

/** Per vraag de weekgemiddelden van de laatste 6 weken; deze week uitgelicht. */
@Composable
fun WeeklyAveragesCard(entries: Map<String, DayEntry>, settings: Settings, today: LocalDate, subtitle: String) {
    val data = settings.activeMetrics
        .map { it to Stats.weeklyAverages(entries, it.id, today, WEEKS) }
        .filter { hasAny(it.second) }
    Section("Gemiddelde per week", subtitle = subtitle) {
        if (data.isEmpty()) {
            Text(
                "Zodra je scores invult, zie je hier per week het gemiddelde.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            TwoColumns(data) { (metric, weeks) -> WeekColumns(metric, weeks) }
        }
    }
}

@Composable
private fun WeekColumns(metric: Metric, weeks: List<Point>) {
    var selected by remember(weeks) { mutableStateOf<Int?>(null) }
    val current = weeks.last().value
    val previous = weeks[weeks.lastIndex - 1].value
    val detail = selected?.let { i ->
        val label = if (i == weeks.lastIndex) "deze week" else "wk ${weeks[i].date.shortLabel()}"
        "$label: ${weeks[i].value?.let(::formatOneDecimal) ?: "geen"}"
    } ?: buildString {
        // "Deze week" staat al onder de uitgelichte kolom.
        append(current?.let(::formatOneDecimal) ?: "nog niets")
        if (current != null && previous != null) {
            val delta = current - previous
            val better = if (metric.highIsGood) delta > 0 else delta < 0
            val sign = if (delta >= 0) "+" else "−"
            append(" ($sign${formatOneDecimal(kotlin.math.abs(delta))}")
            if (delta.roundToTenths() != 0) append(if (better) ", beter" else ", minder")
            append(")")
        }
    }
    val description = "${metric.name}, gemiddelde per week: " +
        weeks.joinToString("; ") { "week van ${it.date.shortLabel()} ${it.value?.let(::formatOneDecimal) ?: "geen"}" }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChartHeader(metric.name, detail)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics { contentDescription = description }
                .pointerInput(weeks) {
                    detectTapGestures { o ->
                        val i = indexAt(o.x, size.width.toFloat(), weeks.size)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            val slot = size.width / weeks.size
            val barWidth = minOf(slot * 0.6f, 24.dp.toPx())
            val bottom = size.height - 1.dp.toPx()
            weeks.forEachIndexed { i, p ->
                val v = p.value ?: return@forEachIndexed
                val top = bottom - (v / 10 * (bottom - 2.dp.toPx())).toFloat().coerceAtLeast(2.dp.toPx())
                val highlighted = i == weeks.lastIndex || i == selected
                column(i * slot + (slot - barWidth) / 2, barWidth, top, bottom, if (highlighted) ChartAccent else ChartMuted)
            }
            drawLine(ChartBaseline, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        }
        AxisLabels(weeks.first().date.shortLabel(), "deze week")
    }
}

private fun Double.roundToTenths(): Int = (this * 10).roundToInt()

// ---------------------------------------------------------------------------------------------
// B. Deze week per dagdeel
// ---------------------------------------------------------------------------------------------

/** Rij per vraag, kolom per dagdeel van elke werkdag (en elke andere dag met gegevens) van deze week. */
@Composable
fun WeekHeatmapCard(entries: Map<String, DayEntry>, settings: Settings, today: LocalDate) {
    val metrics = settings.activeMetrics
    if (metrics.isEmpty()) return
    val start = Stats.weekStart(today)
    val days = (0..6).map { start.plus(it, DateTimeUnit.DAY) }
        .filter { ReminderLogic.isWorkday(it, settings) || it.toString() in entries }
    if (days.isEmpty()) return

    Section("Deze week per dagdeel", subtitle = "Per vraag een vakje per ochtend, middag en avond") {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val dayGap = 6.dp
            val cellGap = 2.dp
            fun cellWidth(label: Dp) =
                ((maxWidth - label - dayGap * (days.size - 1) - cellGap * 2 * days.size) / (3 * days.size)).coerceAtLeast(6.dp)
            // Op een smal scherm staat de naam boven de rij, zodat de vakjes breed genoeg zijn voor de cijfers.
            val sideLabel = minOf(96.dp, maxWidth * 0.28f)
            val namesAbove = cellWidth(sideLabel) < 16.dp
            val labelWidth = if (namesAbove) 0.dp else sideLabel
            val cell = cellWidth(labelWidth)
            val dayWidth = cell * 3 + cellGap * 2
            val showNumbers = cell >= 16.dp

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Spacer(Modifier.width(labelWidth))
                    days.forEachIndexed { i, d ->
                        if (i > 0) Spacer(Modifier.width(dayGap))
                        Text(
                            DAY_SHORT[d.dayOfWeek.isoDayNumber - 1],
                            modifier = Modifier.width(dayWidth),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            fontWeight = if (d == today) FontWeight.Bold else null,
                            color = if (d == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (cell >= 12.dp) {
                    Row {
                        Spacer(Modifier.width(labelWidth))
                        days.forEachIndexed { i, _ ->
                            if (i > 0) Spacer(Modifier.width(dayGap))
                            TimeOfDay.entries.forEachIndexed { k, t ->
                                if (k > 0) Spacer(Modifier.width(cellGap))
                                Text(
                                    t.label.take(1).lowercase(),
                                    modifier = Modifier.width(cell),
                                    textAlign = TextAlign.Center,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                metrics.forEach { metric ->
                    val description = metric.name + ": " + days.joinToString("; ") { d ->
                        val values = TimeOfDay.entries.mapNotNull { t ->
                            entries[d.toString()]?.scores?.get(t)?.get(metric.id)?.let { "${t.label.lowercase()} $it" }
                        }
                        "${d.shortDayLabel()} " + values.ifEmpty { listOf("niet ingevuld") }.joinToString(", ")
                    }
                    if (namesAbove) {
                        Text(
                            metric.name,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
                        if (!namesAbove) {
                            Text(
                                metric.name,
                                modifier = Modifier.width(labelWidth),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        days.forEachIndexed { i, d ->
                            if (i > 0) Spacer(Modifier.width(dayGap))
                            TimeOfDay.entries.forEachIndexed { k, t ->
                                if (k > 0) Spacer(Modifier.width(cellGap))
                                val v = entries[d.toString()]?.scores?.get(t)?.get(metric.id)
                                HeatCell(v, metric.highIsGood, cell, showNumbers)
                            }
                        }
                    }
                }
                HeatLegend()
            }
        }
    }
}

@Composable
private fun HeatCell(value: Int?, highIsGood: Boolean, width: Dp, showNumber: Boolean) {
    val g = value?.let { goodness(it.toDouble(), highIsGood) }
    Box(
        Modifier
            .size(width, 26.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(g?.let(::goodnessColor) ?: ChartEmpty),
        contentAlignment = Alignment.Center,
    ) {
        if (value != null && showNumber) {
            Text(
                "$value",
                fontSize = 11.sp,
                color = if (g!! > 0.75f || g < 0.25f) Color.White else Color(0xFF2C2C2A),
            )
        }
    }
}

@Composable
private fun HeatLegend() {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val label = @Composable { text: String ->
            Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        label("slecht")
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach {
            Box(Modifier.size(14.dp, 10.dp).clip(RoundedCornerShape(2.dp)).background(goodnessColor(it)))
        }
        label("goed")
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(14.dp, 10.dp).clip(RoundedCornerShape(2.dp)).background(ChartEmpty))
        label("niet ingevuld")
    }
}

// ---------------------------------------------------------------------------------------------
// C. Afgelopen 30 dagen
// ---------------------------------------------------------------------------------------------

/** Per vraag de daggemiddelden met een lijn voor het gemiddelde over 7 dagen, en de gewerkte uren. */
@Composable
fun MonthTrendCard(entries: Map<String, DayEntry>, settings: Settings, today: LocalDate) {
    val data = settings.activeMetrics
        .map { Triple(it, Stats.dailyAverages(entries, it.id, today, MONTH_DAYS), Stats.rollingAverages(entries, it.id, today, MONTH_DAYS)) }
        .filter { hasAny(it.second) }
    val hours = Stats.hoursPerDay(entries, today, MONTH_DAYS)
    if (data.isEmpty() && !hasAny(hours)) return

    Section(
        "Afgelopen 30 dagen",
        subtitle = "Punten: gemiddelde van een dag. Lijn: gemiddelde over 7 dagen. Tik voor de waarden.",
    ) {
        TwoColumns(data) { (metric, daily, rolling) -> TrendLine(metric, daily, rolling) }
        if (hasAny(hours)) HoursColumns(hours, settings.fullDayHours)
    }
}

@Composable
private fun TrendLine(metric: Metric, daily: List<Point>, rolling: List<Point>) {
    var selected by remember(daily) { mutableStateOf<Int?>(null) }
    val detail = selected?.let { i ->
        "${daily[i].date.shortLabel()}: ${daily[i].value?.let(::formatOneDecimal) ?: "–"} / lijn ${rolling[i].value?.let(::formatOneDecimal) ?: "–"}"
    } ?: "lijn nu ${rolling.last().value?.let(::formatOneDecimal) ?: "–"}"
    val description = "${metric.name}, afgelopen 30 dagen. Gemiddelde over 7 dagen: " +
        "${rolling.first().value?.let(::formatOneDecimal) ?: "geen"} op ${rolling.first().date.shortLabel()}, " +
        "nu ${rolling.last().value?.let(::formatOneDecimal) ?: "geen"}."

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChartHeader(metric.name, detail)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .semantics { contentDescription = description }
                .pointerInput(daily) {
                    detectTapGestures { o ->
                        val i = indexAt(o.x, size.width.toFloat(), daily.size)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            val step = size.width / daily.size
            val pad = 3.dp.toPx()
            fun x(i: Int) = step * i + step / 2
            fun y(v: Double) = (pad + (1 - v / 10) * (size.height - 2 * pad)).toFloat()

            // Middenlijn op 5 als houvast; de schaal loopt altijd van 0 tot 10.
            drawLine(
                ChartBaseline, Offset(0f, y(5.0)), Offset(size.width, y(5.0)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            selected?.let { i -> drawLine(ChartBaseline, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx()) }
            daily.forEachIndexed { i, p -> p.value?.let { drawCircle(ChartMuted, 2.5.dp.toPx(), Offset(x(i), y(it))) } }

            // Lijn met onderbrekingen waar 7 dagen lang niets is ingevuld.
            val path = Path()
            var drawing = false
            rolling.forEachIndexed { i, p ->
                val v = p.value
                if (v == null) {
                    drawing = false
                } else if (!drawing) {
                    path.moveTo(x(i), y(v)); drawing = true
                } else {
                    path.lineTo(x(i), y(v))
                }
            }
            drawPath(path, ChartAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            selected?.let { i ->
                rolling[i].value?.let {
                    drawCircle(Color.White, 5.dp.toPx(), Offset(x(i), y(it)))
                    drawCircle(ChartAccent, 4.dp.toPx(), Offset(x(i), y(it)))
                }
            }
        }
        AxisLabels(daily.first().date.shortLabel(), "vandaag")
    }
}

@Composable
private fun HoursColumns(hours: List<Point>, fullDayHours: Double) {
    var selected by remember(hours) { mutableStateOf<Int?>(null) }
    val max = maxOf(hours.maxOf { it.value ?: 0.0 }, fullDayHours, 1.0)
    val worked = hours.mapNotNull { it.value }
    val detail = selected?.let { i ->
        "${hours[i].date.shortDayLabel()}: ${hours[i].value?.let { "${formatHours(it)} uur" } ?: "niet ingevuld"}"
    } ?: "${formatHours(worked.sum())} uur in 30 dagen"
    val description = "Gewerkte uren per dag, afgelopen 30 dagen: in totaal ${formatHours(worked.sum())} uur " +
        "op ${worked.count { it > 0 }} dagen."

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChartHeader("Gewerkt", detail)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics { contentDescription = description }
                .pointerInput(hours) {
                    detectTapGestures { o ->
                        val i = indexAt(o.x, size.width.toFloat(), hours.size)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            val slot = size.width / hours.size
            val barWidth = (slot - 2.dp.toPx()).coerceIn(1.dp.toPx(), 16.dp.toPx())
            val bottom = size.height - 1.dp.toPx()
            // Stippellijn op een hele werkdag.
            val fullY = bottom - (fullDayHours / max * (bottom - 2.dp.toPx())).toFloat()
            drawLine(
                ChartBaseline, Offset(0f, fullY), Offset(size.width, fullY), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            hours.forEachIndexed { i, p ->
                val v = p.value ?: return@forEachIndexed
                if (v <= 0) return@forEachIndexed
                val top = bottom - (v / max * (bottom - 2.dp.toPx())).toFloat()
                column(i * slot + (slot - barWidth) / 2, barWidth, top, bottom, if (i == selected) ChartAccent else ChartMuted)
            }
            drawLine(ChartBaseline, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
        }
        AxisLabels(hours.first().date.shortLabel(), "stippellijn: hele werkdag (${formatHours(fullDayHours)} uur)")
    }
}
