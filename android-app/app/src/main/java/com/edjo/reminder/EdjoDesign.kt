package com.edjo.reminder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The design system, in one place.
 *
 * Mido, Dec 16: one look on every screen — the chat, the call, the settings, the tabs, the
 * notifications, the app icon and the site. Black ground, one cyan, quiet surfaces that read as
 * paper rather than as cards, and type that is comfortable to read in Arabic.
 *
 * Nothing here talks to the network or to Android; it is only tokens and the few components every
 * screen shares. A screen that needs something new adds it here first, then uses it.
 */
object Edjo {

    /** Colour. The cyan is the single accent: an eye, a mark, a state — never a background. */
    object Color {
        val bg = androidx.compose.ui.graphics.Color(0xFF000000)
        val bgAlt = androidx.compose.ui.graphics.Color(0xFF08080B)
        val surface = androidx.compose.ui.graphics.Color(0xFF101014)
        val surfaceAlt = androidx.compose.ui.graphics.Color(0xFF16161C)
        val bubble = androidx.compose.ui.graphics.Color(0xFF1B1B21)
        val line = androidx.compose.ui.graphics.Color(0xFF23232B)
        val lineSoft = androidx.compose.ui.graphics.Color(0xFF17171D)
        val accent = androidx.compose.ui.graphics.Color(0xFF20FAFD)
        val accentSoft = androidx.compose.ui.graphics.Color(0x1F20FAFD)
        val text = androidx.compose.ui.graphics.Color(0xFFF4F6F8)
        val dim = androidx.compose.ui.graphics.Color(0xFF9A9AA6)
        val faint = androidx.compose.ui.graphics.Color(0xFF6C6C78)
        val ok = androidx.compose.ui.graphics.Color(0xFF1ED760)
        val warn = androidx.compose.ui.graphics.Color(0xFFFFB020)
        val danger = androidx.compose.ui.graphics.Color(0xFFFF4D4F)
    }

    /** Corner radii. One card radius, one field radius, one pill. */
    object Radius {
        val card = 18.dp
        val sheet = 28.dp
        val field = 26.dp
        val bubble = 20.dp
        val chip = 14.dp
    }

    /** Spacing scale. Screens use these instead of picking numbers. */
    object Space {
        val xxs = 4.dp
        val xs = 6.dp
        val sm = 10.dp
        val md = 16.dp
        val lg = 22.dp
        val xl = 28.dp
        val screen = 18.dp
    }

    /** Type scale, sized for Arabic at arm's length. */
    object Type {
        val hero = 26.sp
        val title = 20.sp
        val section = 16.sp
        val body = 15.sp
        val bodySm = 13.5.sp
        val caption = 12.sp
        val micro = 11.sp
        val bodyLine = 23.sp
        val bodySmLine = 20.sp
    }

    /** Motion. Fast for taps, base for arrival, slow for a state change worth watching. */
    object Motion {
        const val fast = 140
        const val base = 220
        const val slow = 340
    }

    /** A tinted pill for a state: dot + short label. */
    enum class Tone { Idle, Live, Warn, Bad }

    fun toneColor(tone: Tone): androidx.compose.ui.graphics.Color = when (tone) {
        Tone.Idle -> Color.dim
        Tone.Live -> Color.ok
        Tone.Warn -> Color.warn
        Tone.Bad -> Color.danger
    }
}

/** Light-mode ground, for the one light theme the settings still offer. */
private val EdjoLight = mapOf(
    "bg" to Color(0xFFF6F7F9),
    "bgAlt" to Color(0xFFFFFFFF),
    "surface" to Color(0xFFFFFFFF),
    "surfaceAlt" to Color(0xFFF1F3F6),
    "bubble" to Color(0xFFE9ECF1),
    "line" to Color(0xFFDDE1E7),
    "lineSoft" to Color(0xFFEDF0F4),
    "text" to Color(0xFF101318),
    "dim" to Color(0xFF5A6472),
    "faint" to Color(0xFF8A94A3)
)

/** Resolved colours for the screen being drawn: the black ground, or the light one. */
data class EdjoPalette(
    val bg: Color,
    val bgAlt: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val bubble: Color,
    val line: Color,
    val lineSoft: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color
)

val EdjoDarkPalette = EdjoPalette(
    bg = Edjo.Color.bg,
    bgAlt = Edjo.Color.bgAlt,
    surface = Edjo.Color.surface,
    surfaceAlt = Edjo.Color.surfaceAlt,
    bubble = Edjo.Color.bubble,
    line = Edjo.Color.line,
    lineSoft = Edjo.Color.lineSoft,
    text = Edjo.Color.text,
    dim = Edjo.Color.dim,
    faint = Edjo.Color.faint,
    accent = Edjo.Color.accent
)

val EdjoLightPalette = EdjoPalette(
    bg = EdjoLight.getValue("bg"),
    bgAlt = EdjoLight.getValue("bgAlt"),
    surface = EdjoLight.getValue("surface"),
    surfaceAlt = EdjoLight.getValue("surfaceAlt"),
    bubble = EdjoLight.getValue("bubble"),
    line = EdjoLight.getValue("line"),
    lineSoft = EdjoLight.getValue("lineSoft"),
    text = EdjoLight.getValue("text"),
    dim = EdjoLight.getValue("dim"),
    faint = EdjoLight.getValue("faint"),
    accent = Color(0xFF0A8F92)
)

val LocalEdjoPalette = staticCompositionLocalOf { EdjoDarkPalette }

@Composable
fun edjo(): EdjoPalette = LocalEdjoPalette.current

/** The ground every screen stands on: black, one faint cyan breath at the top. */
@Composable
fun EdjoBackground(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val p = edjo()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bg, p.bgAlt)))
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(320.dp)
                .background(Brush.radialGradient(colors = listOf(p.accent.copy(alpha = 0.05f), Color.Transparent), radius = 720f))
        )
        content()
    }
}

/** Wraps a screen in the design system: palette, typography and the default text style. */
@Composable
fun EdjoTheme(dark: Boolean = true, accent: Color = Edjo.Color.accent, content: @Composable () -> Unit) {
    val palette = if (dark) EdjoDarkPalette.copy(accent = accent) else EdjoLightPalette.copy(accent = accent)
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.Black,
            secondary = palette.accent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.dim,
            outline = palette.line,
            error = Edjo.Color.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            secondary = palette.accent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.dim,
            outline = palette.line,
            error = Edjo.Color.danger
        )
    }
    CompositionLocalProvider(
        LocalEdjoPalette provides palette,
        LocalTextStyle provides TextStyle(
            color = palette.text,
            fontSize = Edjo.Type.body,
            lineHeight = Edjo.Type.bodyLine
        )
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** The light header every screen opens with: a title, an optional line under it, optional trailing. */
@Composable
fun EdjoHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val p = edjo()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = Edjo.Type.hero, fontWeight = FontWeight.Bold, maxLines = 1)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = p.dim, fontSize = Edjo.Type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Edjo.Space.sm))
            trailing()
        }
    }
}

/** A small grey label that names the group of things under it. */
@Composable
fun EdjoSectionLabel(text: String, modifier: Modifier = Modifier) {
    val p = edjo()
    Text(
        text,
        modifier = modifier.padding(start = 2.dp, bottom = Edjo.Space.xs),
        color = p.faint,
        fontSize = Edjo.Type.micro,
        fontWeight = FontWeight.Bold
    )
}

/** A surface: the one card shape in the app. */
@Composable
fun EdjoCard(
    modifier: Modifier = Modifier,
    corner: androidx.compose.ui.unit.Dp = Edjo.Radius.card,
    padding: PaddingValues = PaddingValues(Edjo.Space.md),
    fill: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = edjo()
    val shape = RoundedCornerShape(corner)
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = fill ?: p.surface,
        border = BorderStroke(1.dp, p.line),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** A state line: a dot and a word, or a short sentence in the quiet grey. */
@Composable
fun EdjoStatusLine(text: String, tone: Edjo.Tone = Edjo.Tone.Idle, modifier: Modifier = Modifier) {
    val p = edjo()
    val c = Edjo.toneColor(tone)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(c, CircleShape))
        Spacer(Modifier.width(Edjo.Space.xs))
        Text(text, color = if (tone == Edjo.Tone.Idle) p.dim else c, fontSize = Edjo.Type.caption, fontWeight = FontWeight.Medium)
    }
}

/** A pill: a dot and a label, for connected / not connected. */
@Composable
fun EdjoStatusPill(text: String, tone: Edjo.Tone, modifier: Modifier = Modifier) {
    val p = edjo()
    val c = Edjo.toneColor(tone)
    Surface(shape = CircleShape, color = c.copy(alpha = 0.14f), border = BorderStroke(1.dp, c.copy(alpha = 0.55f)), modifier = modifier) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(c, CircleShape))
            Spacer(Modifier.width(Edjo.Space.xs))
            Text(text, color = if (tone == Edjo.Tone.Idle) p.dim else c, fontSize = Edjo.Type.caption, fontWeight = FontWeight.Bold)
        }
    }
}

/** The one filled button: cyan text on a cyan-tinted ground, no shadow. */
@Composable
fun EdjoPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val p = edjo()
    val shape = RoundedCornerShape(Edjo.Radius.chip)
    Surface(
        shape = shape,
        color = if (enabled) p.accent.copy(alpha = 0.16f) else p.surfaceAlt,
        border = BorderStroke(1.dp, if (enabled) p.accent.copy(alpha = 0.65f) else p.line),
        modifier = modifier.clip(shape).clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (enabled) p.accent else p.faint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Edjo.Space.xs))
            }
            Text(
                text,
                color = if (enabled) p.accent else p.faint,
                fontSize = Edjo.Type.bodySm,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/** The quiet button: a line and a label, for the second action on a screen. */
@Composable
fun EdjoGhostButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val p = edjo()
    val shape = RoundedCornerShape(Edjo.Radius.chip)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, p.line),
        modifier = modifier.clip(shape).clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, tint = p.dim, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(Edjo.Space.xs))
            }
            Text(text, color = p.dim, fontSize = Edjo.Type.bodySm, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** A selectable chip: voices, themes, quick choices. */
@Composable
fun EdjoChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = edjo()
    val shape = RoundedCornerShape(Edjo.Radius.chip)
    Surface(
        shape = shape,
        color = if (selected) p.accent.copy(alpha = 0.14f) else p.surfaceAlt,
        border = BorderStroke(1.dp, if (selected) p.accent.copy(alpha = 0.6f) else p.line),
        modifier = modifier.clip(shape).clickable(onClick = onClick)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            color = if (selected) p.accent else p.dim,
            fontSize = Edjo.Type.bodySm,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/**
 * Edjo thinking: three dots that breathe in order, next to a one-line label. Shown while the
 * agent works, so the screen is never a still face with no sign of life.
 */
@Composable
fun EdjoThinkingDots(modifier: Modifier = Modifier, label: String = "بيفكر…") {
    val p = edjo()
    val pulse = rememberInfiniteTransition(label = "thinking")
    val dot1 by pulse.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse), label = "d1")
    val dot2 by pulse.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, delayMillis = 160, easing = LinearEasing), RepeatMode.Reverse), label = "d2")
    val dot3 by pulse.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, delayMillis = 320, easing = LinearEasing), RepeatMode.Reverse), label = "d3")
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = p.dim, fontSize = Edjo.Type.caption)
        Spacer(Modifier.width(Edjo.Space.xs))
        listOf(dot1, dot2, dot3).forEach { alpha ->
            Box(
                Modifier
                    .padding(horizontal = 1.5.dp)
                    .size(5.dp)
                    .background(p.accent.copy(alpha = alpha), CircleShape)
            )
        }
    }
}

/** The bottom bar: five quiet icons, the current one cyan. */
@Composable
fun EdjoBottomBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val p = edjo()
    Box(modifier.fillMaxWidth().padding(horizontal = Edjo.Space.md, vertical = Edjo.Space.sm)) {
        Surface(shape = RoundedCornerShape(Edjo.Radius.sheet), color = p.surface.copy(alpha = 0.96f), border = BorderStroke(1.dp, p.lineSoft)) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 7.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) { content() }
        }
    }
}

/** One item in the bottom bar. */
@Composable
fun EdjoTabItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val p = edjo()
    val fg = if (selected) p.accent else p.faint
    Surface(
        shape = RoundedCornerShape(Edjo.Radius.bubble),
        color = if (selected) p.accent.copy(alpha = 0.10f) else Color.Transparent,
        modifier = Modifier.clip(RoundedCornerShape(Edjo.Radius.bubble)).clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, label, tint = fg, modifier = Modifier.size(if (selected) 18.dp else 20.dp))
            if (selected) {
                Spacer(Modifier.width(6.dp))
                Text(label, color = fg, fontSize = Edjo.Type.micro, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}
