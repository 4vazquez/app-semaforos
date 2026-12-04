package com.alan.semaforosmx.ui.alertas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alan.semaforosmx.R
import com.alan.semaforosmx.ads.AdsManager
import com.alan.semaforosmx.data.repository.InMemoryTimingRepository
import com.alan.semaforosmx.data.repository.RepositoryProvider
import com.alan.semaforosmx.widget.LedState
import com.alan.semaforosmx.widget.ScreenEdgeLed
import com.alan.semaforosmx.widget.WidgetMode
import com.alan.semaforosmx.widget.ledCountdownLabel

/**
 * Pantalla «Alertas»: el centro de control del widget en segundo plano.
 *
 * - Activar/desactivar el widget flotante (requiere permiso de
 *   superposición; el botón lo pide si falta).
 * - Tu modo de widget: completo (Colaborador/Plus: botones + opacidad) o
 *   solo LED (usuario normal: solo la alerta luminosa). Con la explicación
 *   de cómo desbloquear el completo.
 * - Vista previa del LED: así se ve la alerta cuando faltan 3 s para el
 *   verde.
 *
 * El widget aparece solo cuando hay un semáforo cerca y se oculta al
 * alejarte; nunca se muestra mientras la app está abierta.
 */
@Composable
fun AlertasScreen(
    userId: String?,
    widgetActive: Boolean,
    hasBackgroundLocation: Boolean = true,
    hasOverlayPermission: Boolean = true,
    onRequestOverlayPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onTestWidget: () -> Unit = {},
    onToggleWidget: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by remember { mutableStateOf(WidgetMode.LED_ONLY) }

    LaunchedEffect(userId) {
        // Sin login (Supabase) no hay cuota: el widget es solo LED.
        val uid = userId ?: run {
            mode = WidgetMode.LED_ONLY
            return@LaunchedEffect
        }
        val contribution = RepositoryProvider.repository.contributionFor(
            uid, InMemoryTimingRepository.currentMonth()
        )
        mode = AdsManager.widgetMode(contribution)
    }

    // La pantalla hace scroll: con todas las tarjetas el contenido no
    // cabe en una pantalla (mismo bug que Ajustes, corregido en v1.1.19).
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Widget en segundo plano: activar/desactivar.
        Card(
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.alertas_widget_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.alertas_widget_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onToggleWidget,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        stringResource(
                            if (widgetActive) R.string.widget_deactivate
                            else R.string.widget_activate
                        )
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                // Prueba manual: muestra el widget ~10 s aquí mismo para
                // verificar que el overlay funciona (diagnóstico de Alan
                // 2026-11-29: «sigo sin ver el widget»). Si aparece, el
                // problema es permisos de ubicación o proximidad; si no,
                // falta el permiso de superposición.
                Button(
                    onClick = onTestWidget,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(text = stringResource(R.string.widget_test_button))
                }
                // Sin permiso de superposición el widget nunca aparece:
                // avisar y dar acceso directo al ajuste del sistema
                // (bug reportado por Alan 2026-11-29: el widget nunca
                // se vio al conducir).
                if (!hasOverlayPermission) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.alertas_overlay_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onRequestOverlayPermission,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = stringResource(R.string.alertas_overlay_grant))
                    }
                }
                // Sin ubicación en segundo plano el widget no puede
                // detectar semáforos con la app cerrada: indicar cómo
                // activarla en Ajustes del sistema (no se re-pregunta).
                if (!hasBackgroundLocation) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.alertas_background_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(text = stringResource(R.string.alertas_background_open_settings))
                    }
                }
            }
        }

        // Tu modo de widget (según tu nivel).
        Card(
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.alertas_mode_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        if (mode == WidgetMode.FULL) {
                            R.string.alertas_mode_full
                        } else {
                            R.string.alertas_mode_led
                        }
                    ),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(
                        if (mode == WidgetMode.FULL) {
                            R.string.alertas_mode_full_body
                        } else {
                            R.string.alertas_mode_led_body
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Vista previa del LED (alerta a 3 s del verde): el brillo recorre
        // todo el contorno de la pantalla y el número va en el widget.
        // Aquí se muestra en miniatura: brillo en las orillas de la caja
        // oscura y el número al centro.
        Text(
            text = stringResource(R.string.alertas_preview_title),
            style = MaterialTheme.typography.titleMedium
        )
        Card(
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(Color(0xFF101010)),
                contentAlignment = Alignment.Center
            ) {
                ScreenEdgeLed(
                    state = LedState.ALERT,
                    modifier = Modifier.fillMaxSize()
                )
                Text(
                    text = ledCountdownLabel(LedState.ALERT, 3, true),
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
