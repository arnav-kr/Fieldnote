package dev.fieldnote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Fieldnote design tokens, from DESIGN.md. New and polished screens use these instead of literal values. */
internal object FieldColors {
    val Canvas = Color(0xff090909)
    val Surface = Color(0xff1b1b1d)
    val SurfaceHigh = Color(0xff242426)
    val Hairline = Color(0xff2e2e32)
    val Ink = Color(0xfffaf9f5)
    val Muted = Color(0xffb9bab6)
    val Faint = Color(0xff7d7e84)
    val DarkInk = Color(0xff161619)
    val Lilac = Color(0xffbeb5fc)
    val ReplayTint = Color(0xff1d1a2b)
    val Sleep = Color(0xffa6aeff)
    val Move = Color(0xff88dcba)
    val Phone = Color(0xffffcd90)
    val Heart = Color(0xff9edde3)
    val Steady = Color(0xff88dcba)
    val Watch = Color(0xffffcd90)
    val Drift = Color(0xffffa2cd)
}

internal object FieldSpace { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 20.dp; val group = 28.dp }

internal object FieldShapes {
    val Card = RoundedCornerShape(22.dp)
    val Tile = RoundedCornerShape(20.dp)
    val Row = RoundedCornerShape(17.dp)
    val Pill = RoundedCornerShape(50)
}

/** Sizes from DESIGN.md's type table; the family comes from FieldTheme. */
internal object FieldType {
    @Composable fun display() = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
    @Composable fun section() = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    @Composable fun cardTitle() = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight(650))
    @Composable fun body() = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp)
    @Composable fun action() = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    @Composable fun meta() = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    @Composable fun number() = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
    @Composable fun overline(): TextStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}

/** Section title with an optional trailing note, on the 4 dp grid. */
@Composable
internal fun SectionHeader(title: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = FieldSpace.s), verticalAlignment = Alignment.Bottom) {
        Text(title, style = FieldType.section(), color = FieldColors.Ink)
        Spacer(Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = FieldType.meta(), color = FieldColors.Faint)
    }
}

/** Primary pill button: 48 dp tall, ripple, optional play glyph drawn to size (no font glyphs). */
@Composable
internal fun FieldPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, play: Boolean = false) {
    Button(onClick, modifier.heightIn(min = 48.dp), shape = FieldShapes.Pill,
        colors = ButtonDefaults.buttonColors(containerColor = FieldColors.Lilac, contentColor = FieldColors.DarkInk),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
        if (play) {
            Canvas(Modifier.size(12.dp)) {
                drawPath(Path().apply { moveTo(size.width * .15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * .15f, size.height); close() }, FieldColors.DarkInk)
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = FieldType.action())
    }
}

/** Small rounded label used for stats and deltas. */
@Composable
internal fun FieldPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = FieldShapes.Pill, color = color.copy(alpha = .14f), contentColor = color) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = FieldType.meta())
    }
}

/** A 7-bar mini chart: one bar per day, the latest one solid. Missing days are a short faint stub. */
@Composable
internal fun MiniBars(values: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val max = values.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val gap = 4.dp.toPx(); val w = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val h = if (v == null) 3.dp.toPx() else (size.height * (v / max)).toFloat().coerceAtLeast(4.dp.toPx())
            val c = if (v == null) FieldColors.Hairline else if (i == values.lastIndex) color else color.copy(alpha = .38f)
            drawRoundRect(c, Offset(i * (w + gap), size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        }
    }
}
