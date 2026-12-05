package com.alan.semaforosmx.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del apagado de la simulación al cerrar el widget (v1.1.30):
 * solo el cierre explícito con la X apaga el modo prueba y la
 * ubicación de prueba. Lógica pura (sin Android), así que corre en la JVM.
 *
 * Origen: Alan 2026-12-05 — «no debe simular por si solo solamente
 * cuando yo lo indique» y «se apaga al cerrar el widget». Antes, el
 * interruptor y el punto fijado quedaban encendidos y el LED seguía
 * simulando días después, sin estar cerca de ningún semáforo.
 */
class SimulationClosePolicyTest {

    @Test
    fun `cerrar con la X apaga el modo prueba`() {
        assertTrue(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.USER_CLOSE
            ).testMode
        )
    }

    @Test
    fun `cerrar con la X quita la ubicacion de prueba`() {
        assertTrue(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.USER_CLOSE
            ).testLocation
        )
    }

    @Test
    fun `ocultado automatico no apaga el modo prueba`() {
        // Alejarse del semáforo o abrir la app: el widget se oculta,
        // pero la simulación sigue (el usuario no la apagó).
        assertFalse(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.AUTO_HIDE
            ).testMode
        )
    }

    @Test
    fun `ocultado automatico no quita la ubicacion de prueba`() {
        assertFalse(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.AUTO_HIDE
            ).testLocation
        )
    }

    @Test
    fun `detener el servicio no apaga el modo prueba`() {
        // Toggle de Alertas, sistema, onDestroy: no se toca la
        // simulación, para no romper el pick-mode (elegir un semáforo
        // → cerrar la app → aparece el widget en ese punto).
        assertFalse(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.SERVICE_STOP
            ).testMode
        )
    }

    @Test
    fun `detener el servicio no quita la ubicacion de prueba`() {
        assertFalse(
            SimulationClosePolicy.clearedOn(
                SimulationClosePolicy.CloseReason.SERVICE_STOP
            ).testLocation
        )
    }
}
