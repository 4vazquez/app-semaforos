package com.alan.semaforosmx.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Rearranca el servicio del widget al encender el teléfono si el usuario
 * lo tenía activado (sin esto, tras un reinicio el widget no vuelve hasta
 * abrir la app). Falla suave: en Android 12+ el sistema puede restringir
 * arrancar un servicio en primer plano desde el arranque, y en ese caso
 * el servicio arranca la próxima vez que se abra la app.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences(
            "semaforos_mx_prefs", Context.MODE_PRIVATE
        )
        if (!prefs.getBoolean("widget_active", true)) return
        try {
            FloatingWidgetService.start(context)
        } catch (e: Exception) {
            Log.w("BootReceiver", "No se pudo arrancar el widget al encender", e)
        }
    }
}
