package com.alan.semaforosmx.data

import com.alan.semaforosmx.data.model.VerificationStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pruebas de la tarjeta de verificación en Ajustes (SPEC §6.9): la
 * tarjeta refleja el estado real de la solicitud más reciente.
 */
class VerificationCardPolicyTest {

    @Test
    fun `aprobada mapea a VERIFIED`() {
        assertEquals(
            VerificationCardState.VERIFIED,
            VerificationCardPolicy.cardState(VerificationStatus.APPROVED)
        )
    }

    @Test
    fun `pendiente mapea a PENDING`() {
        assertEquals(
            VerificationCardState.PENDING,
            VerificationCardPolicy.cardState(VerificationStatus.PENDING)
        )
    }

    @Test
    fun `rechazada mapea a INVITATION`() {
        assertEquals(
            VerificationCardState.INVITATION,
            VerificationCardPolicy.cardState(VerificationStatus.REJECTED)
        )
    }

    @Test
    fun `sin solicitud mapea a INVITATION`() {
        assertEquals(
            VerificationCardState.INVITATION,
            VerificationCardPolicy.cardState(null)
        )
    }
}
