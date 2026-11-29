package com.alan.semaforosmx.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.alan.semaforosmx.R

/**
 * Miniaturas de vehículo para «Mi ubicación» en el mapa (decisión de
 * Alan, 2026-11-20): vista cenital, estilo propio (verde Vía Verde),
 * NADA de copiar la flechita de Google/Waze. El usuario escoge su
 * vehículo en Ajustes; el marcador gira con el rumbo GPS.
 *
 * Los íconos se dibujan con Canvas (siluetas cenitales apuntando al
 * norte) para mantener un estilo consistente sin depender de assets.
 *
 * v1.1.17 (2026-11-28, Alan: «El icono de mi ubicación es enorme,
 * se más real»): tamaño reducido a ~48 dp de alto (antes ~110 dp, se
 * veía enorme en el mapa) y dibujo más realista: degradado radial en
 * la carrocería, cristal ahumado con brillo diagonal, ruedas con
 * tapón, contorno oscuro fino en vez del blanco grueso cartoon.
 * Las dimensiones están en dp; el bitmap se escala por la densidad
 * para que el tamaño físico sea consistente en cualquier pantalla.
 */
enum class VehicleType(val labelRes: Int) {
    SEDAN(R.string.vehicle_sedan),
    PICKUP(R.string.vehicle_pickup),
    SUV(R.string.vehicle_suv),
    TRAILER(R.string.vehicle_trailer);

    companion object {
        fun fromName(name: String?): VehicleType =
            entries.firstOrNull { it.name == name } ?: SEDAN
    }
}

/** Preferencia del vehículo elegido (Ajustes → Mi vehículo). */
object VehiclePrefs {
    private const val PREFS = "semaforos_mx_prefs"
    private const val KEY = "vehicle_type"
    private const val COLOR_KEY = "vehicle_color"

    /** Color por defecto de la carrocería (verde Vía Verde). */
    const val DEFAULT_COLOR = 0xFF2E7D32.toInt()

    fun load(context: Context): VehicleType =
        VehicleType.fromName(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, null)
        )

    fun save(context: Context, type: VehicleType) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, type.name).apply()
    }

    /** Color de la carrocería elegido por el usuario (ARGB). */
    fun loadColor(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(COLOR_KEY, DEFAULT_COLOR)

    fun saveColor(context: Context, color: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(COLOR_KEY, color).apply()
    }
}

object VehicleIcons {
    private val BODY = Color.parseColor("#2E7D32")
    private val BODY_DARK = Color.parseColor("#1B5E20")
    private val GLASS = Color.parseColor("#455A64")
    private val DARK_GLASS = Color.parseColor("#263238")
    private val WHEEL = Color.parseColor("#212121")
    private val HUB = Color.parseColor("#BDBDBD")
    private val LIGHT = Color.parseColor("#FFF9C4")
    private val OUTLINE = Color.argb(110, 0, 0, 0)
    private val SHADOW = Color.argb(60, 0, 0, 0)
    private val SHEEN = Color.argb(46, 255, 255, 255)

    /** Crea el ícono del vehículo como Drawable listo para el marcador. */
    fun createIcon(
        context: Context,
        type: VehicleType,
        color: Int = VehiclePrefs.DEFAULT_COLOR
    ): Drawable =
        BitmapDrawable(context.resources, createIconBitmap(context, type, color))

    /** Dibuja la miniatura cenital del vehículo en un Bitmap. */
    fun createIconBitmap(
        context: Context,
        type: VehicleType,
        color: Int = VehiclePrefs.DEFAULT_COLOR
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        val (w, h) = when (type) {
            VehicleType.SEDAN -> 30 to 46
            VehicleType.PICKUP -> 32 to 50
            VehicleType.SUV -> 34 to 48
            VehicleType.TRAILER -> 34 to 72
        }
        val bmp = Bitmap.createBitmap(
            (w * density).toInt().coerceAtLeast(1),
            (h * density).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bmp)
        canvas.scale(density, density)
        when (type) {
            VehicleType.SEDAN -> drawSedan(canvas, color)
            VehicleType.PICKUP -> drawPickup(canvas, color)
            VehicleType.SUV -> drawSuv(canvas, color)
            VehicleType.TRAILER -> drawTrailer(canvas, color)
        }
        return bmp
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = width
        }

    private fun roundRect(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        radius: Float, paint: Paint
    ) {
        canvas.drawRoundRect(RectF(l, t, r, b), radius, radius, paint)
    }

    private fun lighten(color: Int, factor: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * factor).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * factor).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * factor).toInt()
        return Color.rgb(r, g, b)
    }

    private fun darken(color: Int, factor: Float): Int {
        val f = 1f - factor
        return Color.rgb(
            (Color.red(color) * f).toInt(),
            (Color.green(color) * f).toInt(),
            (Color.blue(color) * f).toInt()
        )
    }

    /**
     * Carrocería con degradado radial (centro más claro, bordes más
     * oscuros) para dar volumen, sombra suave y contorno oscuro fino.
     */
    private fun body(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        radius: Float, color: Int = BODY
    ) {
        roundRect(canvas, l + 0.5f, t + 1.2f, r + 0.5f, b + 1.2f, radius, fill(SHADOW))
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val shader = LinearGradient(
            l, t, r, b,
            intArrayOf(lighten(color, 0.22f), color, darken(color, 0.18f)),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            style = Paint.Style.FILL
        }
        roundRect(canvas, l, t, r, b, radius, p)
        roundRect(canvas, l, t, r, b, radius, stroke(OUTLINE, 0.8f))
    }

    /** Cristal ahumado con brillo diagonal (reflejo). */
    private fun glass(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float
    ) {
        roundRect(canvas, l, t, r, b, radius, fill(GLASS))
        val clip = Path().apply {
            addRoundRect(RectF(l, t, r, b), radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        val sheen = Path().apply {
            moveTo(l + (r - l) * 0.05f, b)
            lineTo(l + (r - l) * 0.45f, t)
            lineTo(l + (r - l) * 0.68f, t)
            lineTo(l + (r - l) * 0.28f, b)
            close()
        }
        canvas.drawPath(sheen, fill(SHEEN))
        canvas.restore()
    }

    /** Ruedas (rectángulos oscuros con tapón) centradas en los puntos dados. */
    private fun wheels(
        canvas: Canvas, vararg centers: Pair<Float, Float>,
        w: Float = 3f, h: Float = 7f
    ) {
        val p = fill(WHEEL)
        val hub = fill(HUB)
        for ((cx, cy) in centers) {
            roundRect(canvas, cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, 1.5f, p)
            canvas.drawCircle(cx, cy, minOf(w, h) / 3.4f, hub)
        }
    }

    private fun headlights(canvas: Canvas, vararg centers: Pair<Float, Float>) {
        val p = fill(LIGHT)
        for ((cx, cy) in centers) {
            canvas.drawCircle(cx, cy, 1.1f, p)
        }
    }

    private fun drawSedan(canvas: Canvas, color: Int) {
        wheels(canvas, 1.6f to 9f, 28.4f to 9f, 1.6f to 35f, 28.4f to 35f)
        body(canvas, 2f, 2f, 28f, 44f, 7f, color)
        // Cabina (techo/cristales)
        glass(canvas, 7f, 17f, 23f, 30f, 5f)
        // Parabrisas y medallón (más oscuros)
        roundRect(canvas, 8f, 18f, 22f, 22.5f, 3f, fill(DARK_GLASS))
        roundRect(canvas, 8f, 25.5f, 22f, 30f, 3f, fill(DARK_GLASS))
        headlights(canvas, 8f to 6f, 22f to 6f)
    }

    private fun drawPickup(canvas: Canvas, color: Int) {
        wheels(canvas, 1.6f to 10f, 30.4f to 10f, 1.6f to 38f, 30.4f to 38f, h = 8f)
        body(canvas, 2f, 2f, 30f, 48f, 6f, color)
        // Cabina
        glass(canvas, 7f, 9f, 25f, 26f, 5f)
        roundRect(canvas, 8f, 10f, 24f, 15f, 3f, fill(DARK_GLASS))
        // Caja (batea) trasera
        roundRect(canvas, 7f, 30f, 25f, 45f, 3f, fill(darken(color, 0.22f)))
        roundRect(canvas, 9.5f, 32.5f, 22.5f, 42.5f, 2f, stroke(DARK_GLASS, 0.8f))
        headlights(canvas, 8.5f to 6f, 23.5f to 6f)
    }

    private fun drawSuv(canvas: Canvas, color: Int) {
        wheels(canvas, 1.6f to 9f, 32.4f to 9f, 1.6f to 37f, 32.4f to 37f, h = 8f)
        body(canvas, 2f, 2f, 32f, 46f, 8f, color)
        // Techo/cristales grande (la SUV es más cuadrada)
        glass(canvas, 7f, 10f, 27f, 38f, 6f)
        roundRect(canvas, 8f, 11f, 26f, 16f, 3f, fill(DARK_GLASS))
        roundRect(canvas, 8f, 33f, 26f, 38f, 3f, fill(DARK_GLASS))
        // Rieles del techo
        val rail = stroke(DARK_GLASS, 1f)
        canvas.drawLine(11f, 18f, 11f, 31f, rail)
        canvas.drawLine(23f, 18f, 23f, 31f, rail)
        headlights(canvas, 9f to 6f, 25f to 6f)
    }

    private fun drawTrailer(canvas: Canvas, color: Int) {
        wheels(
            canvas,
            3f to 8f, 31f to 8f,
            2.5f to 56f, 31.5f to 56f, 2.5f to 65f, 31.5f to 65f,
            h = 6.5f
        )
        // Caja de carga (larga, un poco más oscura)
        body(canvas, 3f, 26f, 31f, 68f, 3f, darken(color, 0.22f))
        // Líneas de panel en la caja
        roundRect(canvas, 5f, 42f, 29f, 43.5f, 0.8f, fill(Color.argb(60, 0, 0, 0)))
        roundRect(canvas, 5f, 56f, 29f, 57.5f, 0.8f, fill(Color.argb(60, 0, 0, 0)))
        // Cabina
        body(canvas, 5f, 2f, 29f, 24f, 6f, color)
        glass(canvas, 7f, 4f, 27f, 12f, 4f)
        headlights(canvas, 9f to 6f, 25f to 6f)
    }
}
