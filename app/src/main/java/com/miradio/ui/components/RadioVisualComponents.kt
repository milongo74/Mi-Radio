package com.miradio.ui.components

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.abs

private val MonogramPalettes = listOf(
    Color(0xFF4E2A0B) to Color(0xFFFFB74D),
    Color(0xFF0E3A44) to Color(0xFF4DD0E1),
    Color(0xFF2E2248) to Color(0xFFB39DDB),
    Color(0xFF1A3A2A) to Color(0xFF81C784),
    Color(0xFF4A1E2A) to Color(0xFFEF9A9A),
    Color(0xFF1B304D) to Color(0xFF90CAF9),
    Color(0xFF3E3012) to Color(0xFFFFD54F)
)

/**
 * Avatar de emisora de radio: muestra el favicon si está disponible y carga correctamente,
 * o un monograma tipográfico determinista con degradado cálido como fallback.
 */
@Composable
fun StationAvatar(
    name: String,
    faviconUrl: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    cornerRadius: Dp = 12.dp,
    isActive: Boolean = false
) {
    val cleanUrl = faviconUrl.trim()
    var loadFailed by remember(cleanUrl) { mutableStateOf(false) }
    val showImage = cleanUrl.isNotBlank() && !loadFailed

    val shape = RoundedCornerShape(cornerRadius)
    val paletteIndex = abs(name.trim().lowercase().hashCode()) % MonogramPalettes.size
    val (bgAccent, fgAccent) = MonogramPalettes[paletteIndex]

    val initials = remember(name) {
        val words = name.trim()
            .split(Regex("[\\s\\-_./]+"))
            .filter { it.isNotBlank() && it.any(Char::isLetterOrDigit) }
        when {
            words.isEmpty() -> "FM"
            words.size == 1 -> words[0].take(2).uppercase()
            else -> "${words[0].first()}${words[1].first()}".uppercase()
        }
    }

    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (showImage) {
                    // Fondo neutro claro suave para que favicons oscuros o PNG transparentes se vean nítidos
                    Modifier.background(Color(0xFFF3F4F6))
                } else {
                    Modifier.background(
                        Brush.linearGradient(
                            colors = listOf(bgAccent, bgAccent.copy(alpha = 0.75f))
                        )
                    )
                }
            )
            .border(width = if (isActive) 1.5.dp else 1.dp, color = borderColor, shape = shape),
        contentAlignment = Alignment.Center
    ) {
        if (showImage) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(cleanUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { loadFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        } else {
            Text(
                text = initials,
                color = fgAccent,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).sp,
                maxLines = 1
            )
        }
    }
}

/**
 * Ecualizador minimalista de 3 barras que se anima suavemente al reproducir,
 * respetando la preferencia de reducción de animaciones del sistema.
 */
@Composable
fun AnimatedEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    barWidth: Dp = 3.dp,
    maxHeight: Dp = 16.dp
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }

    val ratios = if (isPlaying && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "eq")
        val bar1 by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar1"
        )
        val bar2 by transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 360, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar2"
        )
        val bar3 by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar3"
        )
        listOf(bar1, bar2, bar3)
    } else if (isPlaying) {
        listOf(0.55f, 1f, 0.7f)
    } else {
        listOf(0.3f, 0.45f, 0.3f)
    }

    Row(
        modifier = modifier.height(maxHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        ratios.forEach { ratio ->
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(maxHeight * ratio)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}

/**
 * Punto indicador pulsante para el estado "EN DIRECTO".
 */
@Composable
fun LivePulseDot(
    isActive: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 7.dp
) {
    val alpha = if (isActive) {
        val transition = rememberInfiniteTransition(label = "live_dot")
        val anim by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "live_dot_alpha"
        )
        anim
    } else {
        0.5f
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = alpha))
    )
}
