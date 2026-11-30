package com.alan.semaforosmx.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del chip «Confirmar semáforo» (pedido de Alan 2026-11-30):
 * solo detenido a ≤100 m de un semáforo sin confirmar, nunca en modo
 * prueba, y nunca dos veces para el mismo semáforo.
 */
class ConfirmChipPolicyTest {

    @Test
    fun `se muestra detenido cerca de un semaforo sin confirmar`() {
        assertTrue(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 50.0,
                isStopped = true,
                isTestMode = false,
                alreadyConfirmed = false
            )
        )
    }

    @Test
    fun `se muestra en el limite exacto de 100 m`() {
        assertTrue(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 100.0,
                isStopped = true,
                isTestMode = false,
                alreadyConfirmed = false
            )
        )
    }

    @Test
    fun `no se muestra si el conductor va en movimiento`() {
        assertFalse(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 50.0,
                isStopped = false,
                isTestMode = false,
                alreadyConfirmed = false
            )
        )
    }

    @Test
    fun `no se muestra en modo prueba`() {
        assertFalse(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 50.0,
                isStopped = true,
                isTestMode = true,
                alreadyConfirmed = false
            )
        )
    }

    @Test
    fun `no se muestra si ya lo confirmo este usuario`() {
        assertFalse(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 50.0,
                isStopped = true,
                isTestMode = false,
                alreadyConfirmed = true
            )
        )
    }

    @Test
    fun `no se muestra si esta demasiado lejos para verificar por GPS`() {
        assertFalse(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = 150.0,
                isStopped = true,
                isTestMode = false,
                alreadyConfirmed = false
            )
        )
    }

    @Test
    fun `no se muestra si no hay semaforo sin confirmar cerca`() {
        assertFalse(
            ConfirmChipPolicy.shouldShow(
                unverifiedDistanceMeters = null,
                isStopped = true,
                isTestMode = false,
                alreadyConfirmed = false
            )
        )
    }
}
