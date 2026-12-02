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
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class AppleGlassPreset(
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

val APPLE_GLASS_PRESETS = listOf(
    AppleGlassPreset(
        id = "obsidian",
        labelAr = "أبل زجاجي ليلي (Obsidian)",
        bgTop = Color(0xFF090D16),
        bgBottom = Color(0xFF101829),
        orbA = Color(0x550A84FF),
        orbB = Color(0x445E5CE6),
        cardFill = Color(0x22FFFFFF),
        cardBorder = Color(0x44FFFFFF),
        accent = Color(0xFF0A84FF),
        secondaryAccent = Color(0xFF30D158),
        textPrimary = Color(0xFFF5F7FA),
        textSecondary = Color(0xB8E5EAF2),
        isDark = true
    ),
    AppleGlassPreset(
        id = "silver",
        labelAr = "أبل فضي شفاف (Frosted Light)",
        bgTop = Color(0xFFE9EFF8),
        bgBottom = Color(0xFFDCE6F4),
        orbA = Color(0x55007AFF),
        orbB = Color(0x4434C759),
        cardFill = Color(0xB8FFFFFF),
        cardBorder = Color(0xEEFFFFFF),
        accent = Color(0xFF007AFF),
        secondaryAccent = Color(0xFF34C759),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        isDark = false
    ),
    AppleGlassPreset(
        id = "emerald",
        labelAr = "أبل زمردي ليلي (Emerald Glass)",
        bgTop = Color(0xFF061512),
        bgBottom = Color(0xFF0B2520),
        orbA = Color(0x5530D158),
        orbB = Color(0x4400C7BE),
        cardFill = Color(0x20FFFFFF),
        cardBorder = Color(0x40FFFFFF),
        accent = Color(0xFF30D158),
        secondaryAccent = Color(0xFF64D2FF),
        textPrimary = Color(0xFFF2FBF8),
        textSecondary = Color(0xB8CBE8DE),
        isDark = true
    ),
    AppleGlassPreset(
        id = "rose",
        labelAr = "أبل غروب وردي (Sunset Glass)",
        bgTop = Color(0xFF180A17),
        bgBottom = Color(0xFF28112A),
        orbA = Color(0x55FF375F),
        orbB = Color(0x44BF5AF2),
        cardFill = Color(0x22FFFFFF),
        cardBorder = Color(0x42FFFFFF),
        accent = Color(0xFFFF375F),
        secondaryAccent = Color(0xFFBF5AF2),
        textPrimary = Color(0xFFFAF5FA),
        textSecondary = Color(0xB8EADBE8),
        isDark = true
    )
)

fun presetById(id: String): AppleGlassPreset =
    APPLE_GLASS_PRESETS.firstOrNull { it.id == id } ?: APPLE_GLASS_PRESETS.first()

@Composable
fun AppleGlassBackdrop(preset: AppleGlassPreset, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(preset.bgTop, preset.bgBottom)))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(preset.orbA, Color.Transparent),
                        radius = 900f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color.Transparent, preset.orbB.copy(alpha = 0.25f))
                    )
                )
        )
        content()
    }
}

@Composable
fun AppleGlassCard(
    preset: AppleGlassPreset,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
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
