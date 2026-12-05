package com.alan.semaforosmx.data

import android.content.Context
import android.location.Location
import android.os.SystemClock

/**
 * Ubicación de prueba (fake GPS) fijada desde el mapa: el usuario la elige
 * con toque prolongado en el mapa o con el botón de GPS de la pantalla
 * principal, para probar el widget/LED y los syncs sin instalar otra app
 * y sin manejar hasta el semáforo.
 *
 * Reglas (Alan, 2026-12-03):
 * - Solo ADMIN o Plus con el toggle de ubicación simulada activado
 *   (ver [TestLocationPolicy]); la puerta se revisa al fijar y al usar.
 * - Los reportes hechos desde aquí van marcados como simulados
 *   ([Location.isFromMockProvider] = true) y NO cuentan para la cuota
 *   Colaborador ni para el ranking (SPEC §9).
 * - La app muestra siempre que está activa (marcador naranja en el mapa +
 *   banner con botón «Quitar») para que nunca pase desapercibida.
 */
object TestLocationPrefs {

    private const val PREFS_NAME = "semaforos_mx_prefs"
    private const val KEY_ACTIVE = "test_location_active"
    private const val KEY_LAT = "test_location_lat"
    private const val KEY_LON = "test_location_lon"
    /** Instante (ms) en que se fijó la ubicación de prueba (v1.1.30: la
     *  sesión se apaga sola a los 30 minutos; sin marca, sesión vencida). */
    private const val KEY_SET_AT = "test_location_set_at"

    /** ¿Hay una ubicación de prueba fijada? */
    fun isActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ACTIVE, false)

    /** Punto fijado (latitud, longitud), o null si no hay ninguno activo. */
    fun location(context: Context): Pair<Double, Double>? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return null
        if (!p.contains(KEY_LAT) || !p.contains(KEY_LON)) return null
        return p.getFloat(KEY_LAT, 0f).toDouble() to p.getFloat(KEY_LON, 0f).toDouble()
    }

    /** Fija la ubicación de prueba en el punto dado. */
    fun set(context: Context, latitude: Double, longitude: Double) {
        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, true)
            .putFloat(KEY_LAT, latitude.toFloat())
            .putFloat(KEY_LON, longitude.toFloat())
            .putLong(KEY_SET_AT, System.currentTimeMillis())
            .apply()
    }

    /** Quita la ubicación de prueba: la app vuelve al GPS real. */
    fun clear(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, false)
            .remove(KEY_LAT)
            .remove(KEY_LON)
            .remove(KEY_SET_AT)
            .apply()
    }

    /** Instante (ms) en que se fijó la ubicación de prueba, o 0 si no hay. */
    fun setAtMillis(context: Context): Long =
        prefs(context).getLong(KEY_SET_AT, 0L)

    /**
     * Punto de prueba activo y utilizable, o null. [canUse] es el permiso
     * del usuario ([TestLocationPolicy.canUseTestLocation]): si ya no
     * puede usarla (p. ej. perdió Plus), la ubicación se ignora y la app
     * vuelve al GPS real.
     */
    fun activeUsablePoint(context: Context, canUse: Boolean): Pair<Double, Double>? =
        if (canUse) location(context) else null

    /**
     * Construye un [Location] simulado en el punto dado: fresco, preciso
     * y marcado como proveniente de un proveedor simulado, para que el
     * flujo de reportes lo trate como ubicación simulada (marcado, sin
     * cuota ni ranking).
     */
    fun buildLocation(latitude: Double, longitude: Double): Location =
        Location("test").apply {
            this.latitude = latitude
            this.longitude = longitude
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            setMock(true)
        }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
