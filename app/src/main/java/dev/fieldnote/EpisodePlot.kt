package dev.fieldnote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun EpisodePlot(focus: Event, rows: List<Event>) {
    val from = focus.start - 15 * MIN
    val until = focus.end + 15 * MIN
    val lanes = listOf("location" to "Movement", "app" to "Apps", "heart" to "Heart rate")
    val ink = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val items = rows.filter { it.end >= from && it.start <= until }
    if (items.none { e -> lanes.any { it.first == e.source } }) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 76.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Caption(clock(from))
            Caption(clock(until))
        }
        lanes.forEach { (key, name) ->
            val lane = items.filter { it.source == key }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(76.dp), style = MaterialTheme.typography.labelMedium)
                if (lane.isEmpty()) Caption("No readings")
                else
                    Canvas(
                        Modifier.fillMaxWidth().height(30.dp).semantics {
                            contentDescription =
                                name +
                                    ", " +
                                    lane.size +
                                    " recorded observations. Values listed below."
                        }
                    ) {
                        fun x(t: Long) =
                            ((t - from).toFloat() / (until - from)).coerceIn(0f, 1f) * size.width
                        val y = size.height / 2
                        drawLine(guide, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        val min = lane.minOf { it.value }
                        val spread = (lane.maxOf { it.value } - min).coerceAtLeast(1.0)
                        lane.forEach { e ->
                            val yy =
                                if (key == "heart")
                                    (size.height * (0.8 - 0.6 * (e.value - min) / spread)).toFloat()
                                else y
                            if (e.end > e.start)
                                drawLine(
                                    ink,
                                    Offset(x(e.start), yy),
                                    Offset(x(e.end), yy),
                                    5.dp.toPx(),
                                    StrokeCap.Round,
                                )
                            else drawCircle(ink, 3.dp.toPx(), Offset(x(e.start), yy))
                        }
                    }
            }
        }
    }
}
