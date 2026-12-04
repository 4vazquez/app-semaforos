package com.alan.semaforosmx.data

import com.alan.semaforosmx.data.model.VerificationStatus

/**
 * Estado visual de la tarjeta «Verificación de conductor» en Ajustes
 * (SPEC §6.9): la tarjeta refleja el estado real de la solicitud más
 * reciente del usuario, en vez de invitar siempre a verificar.
 */
enum class VerificationCardState {
    /** Sin solicitud o última rechazada: mostrar la invitación a verificar. */
    INVITATION,

    /** Solicitud pendiente de revisión. */
    PENDING,

    /** Solicitud aprobada: conductor verificado. */
    VERIFIED
}

/**
 * Lógica pura (sin Android) para decidir qué muestra la tarjeta de
 * verificación en Ajustes según el estado de la solicitud más reciente.
 * Probada con JUnit ([VerificationCardPolicyTest]).
 */
object VerificationCardPolicy {

    /**
     * @param latestStatus estado de la solicitud más reciente
     * (null si el usuario no tiene ninguna o no se pudo consultar).
     */
    fun cardState(latestStatus: VerificationStatus?): VerificationCardState =
        when (latestStatus) {
            VerificationStatus.APPROVED -> VerificationCardState.VERIFIED
            VerificationStatus.PENDING -> VerificationCardState.PENDING
            null, VerificationStatus.REJECTED -> VerificationCardState.INVITATION
        }
}
