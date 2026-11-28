@file:OptIn(ExperimentalTextApi::class)

package com.arrcontrol.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.arrcontrol.app.R

object C {
    val Bg = Color(0xFF07080B)
    val Nav = Color(0xFF0D0F14)
    val Surface = Color(0xFF12151C)
    val Surface2 = Color(0xFF1A1E27)
    val Border = Color(0xFF222631)
    val Border2 = Color(0xFF2A2F3B)
    val Divider = Color(0xFF1D212A)
    val Field = Color(0xFF0B0D12)
    val Track = Color(0xFF232733)
    val Text = Color(0xFFF2F3F5)
    val Text2 = Color(0xFFC5CAD3)
    val Muted = Color(0xFF9AA1AE)
    val Dim = Color(0xFF7E8696)
    val Accent = Color(0xFF8AB4FF)
    val OnAccent = Color(0xFF0A0B0F)
    val Ok = Color(0xFF3DDC97)
    val OkBg = Color(0xFF10241B)
    val Warn = Color(0xFFFFB547)
    val WarnBg = Color(0xFF2B2410)
    val Err = Color(0xFFFF7A7A)
    val ErrBg = Color(0xFF2A1416)
    val Info = Color(0xFF6FA8FF)
    val InfoBg = Color(0xFF13233A)
    val Purple = Color(0xFFC59BFF)
    val PurpleBg = Color(0xFF241A33)
    val Gold = Color(0xFFFFC230)
}

private fun vf(res: Int, w: Int) = Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Grotesk = FontFamily(vf(R.font.spacegrotesk, 500), vf(R.font.spacegrotesk, 600), vf(R.font.spacegrotesk, 700))
val InterFamily = FontFamily(vf(R.font.inter, 400), vf(R.font.inter, 500), vf(R.font.inter, 600), vf(R.font.inter, 700))

object T {
    val h1 = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp, color = C.Text)
    val h2 = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = C.Text)
    val h3 = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = C.Text)
    val num = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = C.Text)
    val body = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, lineHeight = 20.sp, color = C.Text)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val small = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = C.Muted)
    val tiny = TextStyle(fontFamily = InterFamily, fontSize = 11.sp, lineHeight = 14.sp, color = C.Muted)
    val label = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = C.Muted)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFFDDE1E8))
}

@Composable
fun ArrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Accent, onPrimary = C.OnAccent, background = C.Bg, onBackground = C.Text,
            surface = C.Surface, onSurface = C.Text, surfaceVariant = C.Surface2, onSurfaceVariant = C.Muted,
            surfaceContainer = C.Surface, surfaceContainerHigh = C.Surface2, surfaceContainerLow = C.Surface,
            outline = C.Border2, outlineVariant = C.Border, error = C.Err,
        ),
        typography = Typography(
            bodyLarge = T.body.copy(fontSize = 15.sp), bodyMedium = T.body, bodySmall = T.small,
            labelLarge = T.bodyStrong, titleLarge = T.h2, titleMedium = T.h3,
        ),
        content = content,
    )
}
