package com.edjo.reminder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class ProGlassPreset(
    val id: String,
    val labelAr: String,
    val bgTop: Color,
    val bgBottom: Color,
    val orbA: Color,
    val orbB: Color,
    val cardFill: Color,
    val cardBorder: Color,
    val accent: Color,
    val secondaryAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isDark: Boolean
)

val PRO_GLASS_PRESETS = listOf(
    // Mido, Dec 16: the app is black, not blue. The neon is a touch (an edge, a dot, a
    // progress line), never a background. This is the default.
    ProGlassPreset(
        id = "black",
        labelAr = "أسود نيون",
        bgTop = Color(0xFF000000),
        bgBottom = Color(0xFF07070A),
        orbA = Color(0x0A20FAFD),
        orbB = Color(0x00000000),
        cardFill = Color(0xFF0E0E12),
        cardBorder = Color(0xFF23232B),
        accent = Color(0xFF20FAFD),
        secondaryAccent = Color(0xFF7C4DFF),
        textPrimary = Color(0xFFF4F6F8),
        textSecondary = Color(0xFF9A9AA6),
        isDark = true
    ),
    ProGlassPreset(
        id = "midnight",
        labelAr = "أزرق تروكولر الليلي",
        bgTop = Color(0xFF071124),
        bgBottom = Color(0xFF0C1A34),
        orbA = Color(0x550087FF),
        orbB = Color(0x4400C6FF),
        cardFill = Color(0x241B2D4F),
        cardBorder = Color(0x4D7CC0FF),
        accent = Color(0xFF0087FF),
        secondaryAccent = Color(0xFF1ED760),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFCBD5E1),
        isDark = true
    ),
    ProGlassPreset(
        id = "silver",
        labelAr = "رمادي زجاجي فاتح",
        bgTop = Color(0xFFF1F5FB),
        bgBottom = Color(0xFFE2E9F5),
        orbA = Color(0x440087FF),
        orbB = Color(0x331ED760),
        cardFill = Color(0xD8FFFFFF),
        cardBorder = Color(0xFFFFFFFF),
        accent = Color(0xFF0072E5),
        secondaryAccent = Color(0xFF16A34A),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        isDark = false
    ),
    ProGlassPreset(
        id = "emerald",
        labelAr = "زمردي داكن",
        bgTop = Color(0xFF051815),
        bgBottom = Color(0xFF0A2A24),
        orbA = Color(0x5510B981),
        orbB = Color(0x4406B6D4),
        cardFill = Color(0x28103931),
        cardBorder = Color(0x4D6EE7B7),
        accent = Color(0xFF10B981),
        secondaryAccent = Color(0xFF38BDF8),
        textPrimary = Color(0xFFF0FDF4),
        textSecondary = Color(0xFFA7F3D0),
        isDark = true
    ),
    ProGlassPreset(
        id = "amber",
        labelAr = "كهرماني ليلي دافئ",
        bgTop = Color(0xFF141118),
        bgBottom = Color(0xFF231B29),
        orbA = Color(0x55F59E0B),
        orbB = Color(0x44EC4899),
        cardFill = Color(0x282E2336),
        cardBorder = Color(0x4DFCD34D),
        accent = Color(0xFFF59E0B),
        secondaryAccent = Color(0xFF34D399),
        textPrimary = Color(0xFFFFFBEB),
        textSecondary = Color(0xFFE5D4C0),
        isDark = true
    )
)

fun presetById(id: String): ProGlassPreset =
    PRO_GLASS_PRESETS.firstOrNull { it.id == id } ?: PRO_GLASS_PRESETS.first()

@Composable
fun ProGlassThemeWrapper(preset: ProGlassPreset, content: @Composable () -> Unit) {
    val scheme = if (preset.isDark) {
        darkColorScheme(
            primary = preset.accent,
            onPrimary = Color.White,
            secondary = preset.secondaryAccent,
            onSecondary = Color.White,
            background = preset.bgTop,
            onBackground = preset.textPrimary,
            surface = preset.bgBottom,
            onSurface = preset.textPrimary,
            surfaceVariant = Color(0xFF1E293B),
            onSurfaceVariant = preset.textSecondary,
            outline = preset.cardBorder
        )
    } else {
        lightColorScheme(
            primary = preset.accent,
            onPrimary = Color.White,
            secondary = preset.secondaryAccent,
            onSecondary = Color.White,
            background = preset.bgTop,
            onBackground = preset.textPrimary,
            surface = Color.White,
            onSurface = preset.textPrimary,
            surfaceVariant = Color(0xFFE2E8F0),
            onSurfaceVariant = preset.textSecondary,
            outline = Color(0xFFCBD5E1)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun ProGlassBackdrop(preset: ProGlassPreset, content: @Composable BoxScope.() -> Unit) {
    ProGlassThemeWrapper(preset) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(preset.bgTop, preset.bgBottom)))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.radialGradient(colors = listOf(preset.orbA, Color.Transparent), radius = 950f))
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(colors = listOf(Color.Transparent, preset.orbB.copy(alpha = 0.24f))))
            )
            content()
        }
    }
}

@Composable
fun ProGlassCard(
    preset: ProGlassPreset,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = preset.cardFill,
        border = BorderStroke(1.dp, preset.cardBorder),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}
