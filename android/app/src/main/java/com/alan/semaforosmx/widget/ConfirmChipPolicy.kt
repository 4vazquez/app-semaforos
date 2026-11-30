package com.alan.semaforosmx.widget

import com.alan.semaforosmx.sensing.GpsVerification

/**
 * Política del chip «Confirmar semáforo» (pedido de Alan 2026-11-30):
 * cuando el conductor está DETENIDO a ≤ 100 m de un semáforo UNVERIFIED
 * (gris, sin confirmar), el widget muestra un chip no invasivo para
 * confirmarlo con un toque. Un toque = un reporte de tiempo sobre ese
 * semáforo, que cuenta como confirmación (SPEC §4.4 punto 4: 3
 * conductores distintos lo pasan a VERIFIED).
 *
 * Lógica pura (sin Android) para poder probarla en unit tests.
 */
object ConfirmChipPolicy {

    /**
     * ¿Debe verse el chip de confirmación?
     *
     * @param unverifiedDistanceMeters distancia al semáforo sin confirmar
     *   más cercano, o null si no hay ninguno cerca.
     * @param isStopped el conductor está detenido (confirmar solo parado:
     *   seguro, como la mensajería).
     * @param isTestMode modo prueba activo (nunca ofrecer acciones reales).
     * @param alreadyConfirmed este usuario ya confirmó ese semáforo con el
     *   chip (no volver a ofrecerlo).
     */
    fun shouldShow(
        unverifiedDistanceMeters: Double?,
        isStopped: Boolean,
        isTestMode: Boolean,
        alreadyConfirmed: Boolean
    ): Boolean =
        unverifiedDistanceMeters != null &&
            unverifiedDistanceMeters <= GpsVerification.MAX_REPORT_DISTANCE_METERS &&
            isStopped && !isTestMode && !alreadyConfirmed
}
