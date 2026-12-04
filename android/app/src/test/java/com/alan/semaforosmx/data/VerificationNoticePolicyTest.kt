package com.alan.semaforosmx.data

import com.alan.semaforosmx.data.model.VerificationStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del aviso único de verificación aprobada (SPEC §6.9): el pop-up
 * «¡Verificado!» se muestra una sola vez por solicitud aprobada.
 */
class VerificationNoticePolicyTest {

    @Test
    fun `aprobada y nunca avisada muestra el aviso`() {
        assertTrue(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.APPROVED,
                latestRequestId = "req-1",
                noticedRequestId = null
            )
        )
    }

    @Test
    fun `aprobada ya avisada no muestra el aviso`() {
        assertFalse(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.APPROVED,
                latestRequestId = "req-1",
                noticedRequestId = "req-1"
            )
        )
    }

    @Test
    fun `aprobada con id distinto al avisado muestra el aviso de nuevo`() {
        assertTrue(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.APPROVED,
                latestRequestId = "req-2",
                noticedRequestId = "req-1"
            )
        )
    }

    @Test
    fun `pendiente o rechazada nunca muestra el aviso`() {
        assertFalse(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.PENDING,
                latestRequestId = "req-1",
                noticedRequestId = null
            )
        )
        assertFalse(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.REJECTED,
                latestRequestId = "req-1",
                noticedRequestId = null
            )
        )
    }

    @Test
    fun `sin solicitud o sin id no muestra el aviso`() {
        assertFalse(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = null,
                latestRequestId = null,
                noticedRequestId = null
            )
        )
        assertFalse(
            VerificationNoticePolicy.shouldShowNotice(
                latestStatus = VerificationStatus.APPROVED,
                latestRequestId = null,
                noticedRequestId = null
            )
        )
    }
}
