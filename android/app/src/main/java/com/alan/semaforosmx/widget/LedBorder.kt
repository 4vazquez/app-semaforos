package com.alan.semaforosmx.widget

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Estado del borde LED.
 */
enum class LedState {
    /** Esperando: el semáforo está en rojo, cuenta regresiva activa. */
    WAITING,

    /** Alerta: faltan 3 segundos o menos para el verde. Parpadea. */
    ALERT,

    /** Verde: el semáforo acaba de cambiar. Verde fijo. */
    GREEN,

    /** Sin datos de tiempo para este semáforo. */
    UNKNOWN
}

/**
 * Brillo LED en TODO el contorno de la pantalla (decisión de Alan
 * 2026-12-03): el LED ya no es un recuadro alrededor del widget — es una
 * banda de luz que recorre las cuatro orillas de la pantalla, intensa en
 * el borde y difuminada hacia adentro, con el centro completamente libre
 * (transparente) para no tapar lo que el conductor está mirando.
 *
 * El widget (píldora/barra con la cuenta regresiva y los botones) es una
 * ventana aparte, arrastrable a donde no estorbe; el LED es fijo a la
 * pantalla y no recibe toques (ventana no tocable en el servicio).
 *
 * Diseño de seguridad vial: solo color. Nada que invite a leer o mirar
 * la pantalla más de lo necesario; el número va en el widget.
 *
 * @param state estado actual del semáforo.
 * @param modifier modificador (normalmente fillMaxSize a pantalla completa).
 */
@Composable
fun ScreenEdgeLed(
    state: LedState,
    modifier: Modifier = Modifier
) {
    // Parpadeo en ALERT: el borde pulsa entre visible y tenue.
    val blinkAlpha by animateFloatAsState(
        targetValue = if (state == LedState.ALERT) 0.25f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 350),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blink"
    )

    val borderColor = when (state) {
        LedState.WAITING -> Color(0xFFFFC107) // Ámbar: espera.
        LedState.ALERT -> Color(0xFF4CAF50) // Verde: prepárate.
        LedState.GREEN -> Color(0xFF00E676) // Verde brillante: ¡ya!
        LedState.UNKNOWN -> Color(0xFF9E9E9E) // Gris: sin datos.
    }

    Canvas(modifier = modifier.fillMaxSize().alpha(blinkAlpha)) {
        val glowPx = minOf(EDGE_GLOW_WIDTH_DP.dp.toPx(), minOf(size.width, size.height) / 2f)
        val cornerPx = EDGE_CORNER_RADIUS_DP.dp.toPx()
        val steps = LED_GLOW_STEPS
        val stepPx = glowPx / steps
        for (k in 0 until steps) {
            val inset = stepPx * (k + 0.5f)
            drawRoundRect(
                color = borderColor.copy(alpha = glowStepAlpha(k, steps)),
                topLeft = Offset(inset, inset),
                size = Size(size.width - 2 * inset, size.height - 2 * inset),
                cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                style = Stroke(width = stepPx + 1f)
            )
        }
        // Línea nítida en la orilla: el borde del LED bien definido.
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(1f, 1f),
            size = Size(size.width - 2f, size.height - 2f),
            cornerRadius = CornerRadius((cornerPx - 1f).coerceAtLeast(0f)),
            style = Stroke(width = 2f)
        )
    }
}

/** Ancho de la banda de luz del LED en las orillas (dp). */
private const val EDGE_GLOW_WIDTH_DP = 28f

/** Radio de esquina del brillo: sigue la curva de las esquinas de la pantalla (dp). */
private const val EDGE_CORNER_RADIUS_DP = 24f

/**
 * Texto de la cuenta regresiva según el estado del LED. Lo muestra el
 * widget (píldora/barra), no el brillo de pantalla.
 */
fun ledCountdownLabel(state: LedState, secondsLeft: Int?, showCountdown: Boolean): String = when {
    state == LedState.GREEN -> "¡Verde!"
    state == LedState.UNKNOWN -> "Sin datos"
    showCountdown && secondsLeft != null -> "$secondsLeft s"
    state == LedState.ALERT -> "Ya casi…"
    else -> "Rojo"
}

/** Trazos concéntricos que forman el degradado del LED. */
private const val LED_GLOW_STEPS = 14

/**
 * Alfa del paso `index` (0 = orilla) de un degradado de `steps` pasos:
 * 1.0 en la orilla y casi 0 en el paso más interior.
 */
internal fun glowStepAlpha(index: Int, steps: Int): Float =
    (1f - index / steps.toFloat()).coerceIn(0f, 1f)
