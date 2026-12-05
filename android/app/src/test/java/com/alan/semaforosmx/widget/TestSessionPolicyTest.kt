package com.alan.semaforosmx.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de la sesión de prueba (v1.1.30): el modo prueba y la
 * ubicación de prueba se apagan solos. Lógica pura (sin Android), así
 * que corre en la JVM.
 *
 * Origen: Alan 2026-12-05 — «el led de prueba sigue saliendo randomly,
 * sin estar cerca de semáforo» y «no debe simular por si solo solamente
 * cuando yo lo indique». Antes, el interruptor quedaba encendido en
 * preferencias y el servicio lo reactivaba en cada arranque.
 */
class TestSessionPolicyTest {

    private val minuteMillis = 60_000L

    @Test
    fun `modo prueba no vence al encenderse`() {
        assertFalse(
            TestSessionPolicy.sessionExpired(
                1_000L, 1_000L, TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `modo prueba no vence a los 9 minutos`() {
        assertFalse(
            TestSessionPolicy.sessionExpired(
                0L + 1_000L, 1_000L + 9 * minuteMillis,
                TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `modo prueba vence justo a los 10 minutos`() {
        assertTrue(
            TestSessionPolicy.sessionExpired(
                1_000L, 1_000L + 10 * minuteMillis,
                TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `modo prueba vence despues de 10 minutos`() {
        assertTrue(
            TestSessionPolicy.sessionExpired(
                1_000L, 1_000L + 61 * minuteMillis,
                TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `ubicacion de prueba no vence a los 29 minutos`() {
        assertFalse(
            TestSessionPolicy.sessionExpired(
                1_000L, 1_000L + 29 * minuteMillis,
                TestSessionPolicy.TEST_LOCATION_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `ubicacion de prueba vence a los 30 minutos`() {
        assertTrue(
            TestSessionPolicy.sessionExpired(
                1_000L, 1_000L + 30 * minuteMillis,
                TestSessionPolicy.TEST_LOCATION_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `sin marca de inicio la sesion se considera vencida`() {
        // Sesión encendida antes de v1.1.30 (sin timestamp guardado):
        // al arrancar, el servicio la apaga en vez de revivirla.
        assertTrue(
            TestSessionPolicy.sessionExpired(
                0L, 1_000_000L, TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
        assertTrue(
            TestSessionPolicy.sessionExpired(
                -5L, 1_000_000L, TestSessionPolicy.TEST_LOCATION_SESSION_MINUTES
            )
        )
    }

    @Test
    fun `inicio en el futuro no se considera vencido`() {
        assertFalse(
            TestSessionPolicy.sessionExpired(
                2_000_000L, 1_000_000L,
                TestSessionPolicy.TEST_MODE_SESSION_MINUTES
            )
        )
    }
}
