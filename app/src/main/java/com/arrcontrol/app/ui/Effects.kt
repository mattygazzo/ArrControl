@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.arrcontrol.app.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.arrcontrol.app.ui.theme.C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- shimmer skeletons
fun Modifier.shimmer(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "x")
    background(
        Brush.linearGradient(
            listOf(C.Surface, Color(0xFF1E2330), C.Surface),
            start = Offset(x * 700f - 350f, 0f), end = Offset(x * 700f + 350f, 260f),
        )
    )
}

// ---------------------------------------------------------------- shared element poster → detail
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Marks a poster as shared element across navigation (no-op outside the discover graph). */
@Composable
fun Modifier.sharedPoster(key: String?): Modifier {
    val s = LocalSharedScope.current
    val a = LocalNavAnimScope.current
    if (s == null || a == null || key == null) return this
    return with(s) { this@sharedPoster.sharedElement(rememberSharedContentState("poster/$key"), a) }
}

// ---------------------------------------------------------------- colors from artwork
data class ArtColors(val accent: Color, val onAccent: Color, val tint: Color)

private val artCache = HashMap<String, ArtColors>()

/** Accent + background tint extracted from a poster (null until ready / on failure). */
@Composable
fun rememberArtColors(url: String?): ArtColors? {
    val ctx = LocalContext.current
    var colors by remember(url) { mutableStateOf(url?.let { artCache[it] }) }
    LaunchedEffect(url) {
        if (url == null || colors != null) return@LaunchedEffect
        val bmp = runCatching {
            val req = ImageRequest.Builder(ctx).data(url).allowHardware(false).size(200).build()
            (ctx.imageLoader.execute(req) as? SuccessResult)?.drawable?.toBitmap()
        }.getOrNull() ?: return@LaunchedEffect
        val p = withContext(Dispatchers.Default) { Palette.from(bmp).maximumColorCount(16).generate() }
        val accentInt = p.vibrantSwatch?.rgb ?: p.lightVibrantSwatch?.rgb ?: p.dominantSwatch?.rgb ?: return@LaunchedEffect
        // keep the accent readable on the dark UI
        val hsl = FloatArray(3); ColorUtils.colorToHSL(accentInt, hsl)
        hsl[1] = hsl[1].coerceAtLeast(0.45f); hsl[2] = hsl[2].coerceIn(0.55f, 0.72f)
        val accent = Color(ColorUtils.HSLToColor(hsl))
        val tintInt = p.darkMutedSwatch?.rgb ?: p.darkVibrantSwatch?.rgb ?: p.mutedSwatch?.rgb ?: accentInt
        val th = FloatArray(3); ColorUtils.colorToHSL(tintInt, th); th[2] = th[2].coerceIn(0.12f, 0.22f)
        val on = if (ColorUtils.calculateLuminance(accent.toArgb()) > 0.45) Color(0xFF0A0B0F) else Color.White
        ArtColors(accent, on, Color(ColorUtils.HSLToColor(th))).also { artCache[url] = it; colors = it }
    }
    return colors
}
