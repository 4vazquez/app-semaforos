package com.alan.semaforosmx.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de la puerta de la ubicación de prueba (fake GPS desde el mapa):
 * solo ADMIN o Plus con el toggle de ubicación simulada activado.
 */
class TestLocationPolicyTest {

    @Test
    fun `el ADMIN siempre puede usar la ubicación de prueba`() {
        assertTrue(TestLocationPolicy.canUseTestLocation(isAdmin = true, plusFakeGpsEnabled = false))
        assertTrue(TestLocationPolicy.canUseTestLocation(isAdmin = true, plusFakeGpsEnabled = true))
    }

    @Test
    fun `Plus con fake GPS activado puede usar la ubicación de prueba`() {
        assertTrue(TestLocationPolicy.canUseTestLocation(isAdmin = false, plusFakeGpsEnabled = true))
    }

    @Test
    fun `usuario normal sin fake GPS no puede usar la ubicación de prueba`() {
        assertFalse(TestLocationPolicy.canUseTestLocation(isAdmin = false, plusFakeGpsEnabled = false))
    }
}
