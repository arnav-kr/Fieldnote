package dev.fieldnote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* Fieldnote design tokens, from DESIGN.md. Two palettes: Light (default, clean like a health app, with bold
 * saturated accents) and Dark (the original look). Screens read colours through FieldColors, so they follow. */
internal data class FieldPalette(
    val light: Boolean,
    val canvas: Color, val surface: Color, val surfaceHigh: Color, val hairline: Color,
    val ink: Color, val muted: Color, val faint: Color, val darkInk: Color, val accent: Color,
    val sleep: Color, val move: Color, val phone: Color, val heart: Color,
    val good: Color, val bad: Color, val dock: Color,
    /** The hero gradient (Replay): bold, Wrapped-style. */
    val hero: List<Color>, val onHero: Color,
    /** Plain grouped panels (settings rows, chips, bubbles). */
    val panel: Color = surface,
    /** Text and glyphs drawn on an accent fill. */
    val onAccent: Color = darkInk,
    /** A soft accent-tinted fill (plan box, Momo note on dark, selected rows). */
    val accentSoft: Color = surfaceHigh,
    /** Status: steady, watch, drifting. Always shown with a word and a symbol too. */
    val steady: Color = good, val watch: Color = phone, val drift: Color = bad,
    /** Text on a filled status circle. */
    val onStatus: Color = darkInk,
    /** Chart tracks and faint lines. */
    val track: Color = hairline,
    /** Bottom sheets, dialogs and menus. */
    val sheet: Color = surface,
    /** Disabled control fill. */
    val disabled: Color = surfaceHigh,
    /** The bold "Discovery of the day" card. */
    val feature: Color = accent, val onFeature: Color = onAccent,
    /** Momo's lilac (the mascot is the same in both themes). */
    val momo: Color = Color(0xffb5a1ed),
)

internal val LightPalette = FieldPalette(
    light = true,
    canvas = Color(0xfff4f4f7), surface = Color.White, surfaceHigh = Color(0xffeeeef3), hairline = Color(0xffe3e3ea),
    ink = Color(0xff111114), muted = Color(0xff5d5d66), faint = Color(0xff7c7c86), darkInk = Color(0xff111114), accent = Color(0xff6c4dff),
    sleep = Color(0xff5b4dff), move = Color(0xff00a463), phone = Color(0xffe86f00), heart = Color(0xffeb1f62),
    good = Color(0xff008f55), bad = Color(0xffd81b57), dock = Color.White,
    hero = listOf(Color(0xff5b2cff), Color(0xffc13cff), Color(0xffff4f81), Color(0xffff9a3c)), onHero = Color.White,
    panel = Color.White, onAccent = Color.White, accentSoft = Color(0xffefeaff),
    steady = Color(0xff00a463), watch = Color(0xffc26400), drift = Color(0xffd81b57), onStatus = Color.White,
    track = Color(0xffe6e6ee), sheet = Color.White, disabled = Color(0xffdcdce3),
    feature = Color(0xff6c4dff), onFeature = Color.White,
)

internal val DarkPalette = FieldPalette(
    light = false,
    canvas = Color(0xff090909), surface = Color(0xff1b1b1d), surfaceHigh = Color(0xff242426), hairline = Color(0xff2e2e32),
    ink = Color(0xfffaf9f5), muted = Color(0xffb9bab6), faint = Color(0xff8b8c92), darkInk = Color(0xff161619), accent = Color(0xffbeb5fc),
    sleep = Color(0xffa6aeff), move = Color(0xff88dcba), phone = Color(0xffffcd90), heart = Color(0xff9edde3),
    good = Color(0xff88dcba), bad = Color(0xffffa2cd), dock = Color(0xff161617),
    hero = listOf(Color(0xff1d1a2b), Color(0xff1d1a2b)), onHero = Color(0xfffaf9f5),
    panel = Color(0xff242424), onAccent = Color(0xff211d2a), accentSoft = Color(0xff2e2b3d),
    steady = Color(0xff88dcba), watch = Color(0xffffcd90), drift = Color(0xffffa2cd), onStatus = Color(0xff161619),
    track = Color(0xff3a3a3f), sheet = Color(0xff1c1c1f), disabled = Color(0xff3a3a3d),
    feature = Color(0xffbeb5fc), onFeature = Color(0xff211d2a),
)

internal val LocalFieldPalette = staticCompositionLocalOf { DarkPalette }

/** Theme choice: "system" (default, follows the phone), "light" or "dark". Saved as the "uiTheme" pref. */
internal object FieldAppearance {
    val choices = listOf("system" to "System (follow phone)", "light" to "Light", "dark" to "Dark")
    /** In memory so a change applies at once; null until first read from prefs. */
    var mode by mutableStateOf<String?>(null)
    fun saved(c: android.content.Context) = c.prefs().getString("uiTheme", "system").orEmpty().ifBlank { "system" }
    fun set(c: android.content.Context, value: String) { c.prefs().edit().putString("uiTheme", value).apply(); mode = value }
}

/** True when the dark palette should show, for the saved choice and the phone's setting. */
@Composable
internal fun fieldIsDark(): Boolean {
    val c = androidx.compose.ui.platform.LocalContext.current
    return when (FieldAppearance.mode ?: FieldAppearance.saved(c)) {
        "light" -> false
        "dark" -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
}

internal object FieldColors {
    private val p @Composable get() = LocalFieldPalette.current
    val Canvas @Composable get() = p.canvas
    val Surface @Composable get() = p.surface
    val SurfaceHigh @Composable get() = p.surfaceHigh
    val Hairline @Composable get() = p.hairline
    val Ink @Composable get() = p.ink
    val Muted @Composable get() = p.muted
    val Faint @Composable get() = p.faint
    val DarkInk @Composable get() = p.darkInk
    val Lilac @Composable get() = p.accent
    val Sleep @Composable get() = p.sleep
    val Move @Composable get() = p.move
    val Phone @Composable get() = p.phone
    val Heart @Composable get() = p.heart
    val Good @Composable get() = p.good
    val Bad @Composable get() = p.bad
    val Panel @Composable get() = p.panel
    val OnAccent @Composable get() = p.onAccent
    val AccentSoft @Composable get() = p.accentSoft
    val Steady @Composable get() = p.steady
    val Watch @Composable get() = p.watch
    val Drift @Composable get() = p.drift
    val OnStatus @Composable get() = p.onStatus
    val Track @Composable get() = p.track
    val Sheet @Composable get() = p.sheet
    val Disabled @Composable get() = p.disabled
}

/** White card with a soft shadow in light mode; a bordered dark card in dark mode. */
@Composable
internal fun Modifier.fieldCard(shape: androidx.compose.ui.graphics.Shape = FieldShapes.Tile): Modifier {
    val p = LocalFieldPalette.current
    return if (p.light) this.shadow(10.dp, shape, ambientColor = Color(0x22000000), spotColor = Color(0x1a1b1060))
    else this.border(1.dp, p.hairline, shape)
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
internal fun FieldPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, play: Boolean = false,
    container: Color = FieldColors.Lilac, content: Color = if (LocalFieldPalette.current.light) Color.White else FieldColors.DarkInk) {
    Button(onClick, modifier.heightIn(min = 48.dp), shape = FieldShapes.Pill,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
        if (play) {
            Canvas(Modifier.size(12.dp)) {
                drawPath(Path().apply { moveTo(size.width * .15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * .15f, size.height); close() }, content)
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
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = FieldType.meta(), maxLines = 1, softWrap = false)
    }
}

/** A 7-bar mini chart: one bar per day, the latest one solid. Missing days are a short faint stub. */
@Composable
internal fun MiniBars(values: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    val empty = FieldColors.Hairline
    val faded = if (LocalFieldPalette.current.light) .28f else .38f
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val max = values.filterNotNull().maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val gap = 4.dp.toPx(); val w = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val h = if (v == null) 3.dp.toPx() else (size.height * (v / max)).toFloat().coerceAtLeast(4.dp.toPx())
            val c = if (v == null) empty else if (i == values.lastIndex) color else color.copy(alpha = faded)
            drawRoundRect(c, Offset(i * (w + gap), size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        }
    }
}
