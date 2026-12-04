package com.alan.semaforosmx.data

import android.content.Context

/**
 * Registro local del aviso único de verificación aprobada (SPEC §6.9): guarda
 * el id de la solicitud cuyo pop-up «¡Verificado!» ya se mostró, para que no
 * vuelva a aparecer. Si el Admin aprueba una solicitud NUEVA (otro id), el
 * aviso se vuelve a mostrar una vez.
 */
object VerificationNoticePrefs {

    private const val PREFS_NAME = "semaforos_mx_prefs"
    private const val KEY_NOTICED_REQUEST = "verification_notice_noticed_request"

    /** Id de la solicitud cuyo aviso ya se mostró, o null si nunca se mostró. */
    fun noticedRequestId(context: Context): String? =
        prefs(context).getString(KEY_NOTICED_REQUEST, null)

    /** Marca la solicitud como avisada: el pop-up no se volverá a mostrar. */
    fun markNoticed(context: Context, requestId: String) {
        prefs(context).edit()
            .putString(KEY_NOTICED_REQUEST, requestId)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
