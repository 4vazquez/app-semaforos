package com.alan.semaforosmx.data

/**
 * Permiso para usar la ubicación de prueba (fake GPS desde el mapa).
 *
 * Misma puerta que el fake GPS de Plus (SPEC §9): el ADMIN siempre puede
 * (es el dueño probando la app) y un usuario Plus puede cuando trae el
 * toggle de ubicación simulada activado. Los reportes hechos desde la
 * ubicación de prueba se guardan marcados como simulados y NO cuentan
 * para la cuota Colaborador ni para el ranking.
 *
 * Lógica pura (sin Android) para poder probarla con JUnit.
 */
object TestLocationPolicy {

    /**
     * ¿Puede este usuario fijar/usar una ubicación de prueba?
     *
     * @param isAdmin true si el usuario es ADMIN (solo Alan).
     * @param plusFakeGpsEnabled true si el toggle de ubicación simulada
     * está activado (Plus, o ADMIN con el toggle prendido — ver
     * [PlusPrefs.isFakeGpsEnabled]).
     */
    fun canUseTestLocation(isAdmin: Boolean, plusFakeGpsEnabled: Boolean): Boolean =
        isAdmin || plusFakeGpsEnabled
}
