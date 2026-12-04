package com.alan.semaforosmx.data

import com.alan.semaforosmx.data.model.VerificationStatus

/**
 * Aviso único de verificación aprobada (SPEC §6.9): el pop-up «¡Verificado!»
 * se muestra UNA sola vez por solicitud aprobada. Se enseña solo cuando la
 * solicitud más reciente está APROVED y su id todavía no fue marcado como
 * avisado ([VerificationNoticePrefs]).
 *
 * Lógica pura (sin Android) para poder probarla con JUnit.
 */
object VerificationNoticePolicy {

    /**
     * ¿Debe mostrarse el aviso de aprobado?
     *
     * @param latestStatus estado de la solicitud más reciente (null si no hay).
     * @param latestRequestId id de la solicitud más reciente (null si no hay).
     * @param noticedRequestId id de la solicitud cuyo aviso ya se mostró
     * (null si nunca se mostró ninguno).
     */
    fun shouldShowNotice(
        latestStatus: VerificationStatus?,
        latestRequestId: String?,
        noticedRequestId: String?
    ): Boolean =
        latestStatus == VerificationStatus.APPROVED &&
            latestRequestId != null &&
            latestRequestId != noticedRequestId
}
