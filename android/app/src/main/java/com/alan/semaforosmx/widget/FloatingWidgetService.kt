package com.alan.semaforosmx.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alan.semaforosmx.MainActivity
import com.alan.semaforosmx.R
import com.alan.semaforosmx.ads.AdsManager
import com.alan.semaforosmx.data.TestLocationPolicy
import com.alan.semaforosmx.data.TestLocationPrefs
import com.alan.semaforosmx.data.UserIdentity
import com.alan.semaforosmx.data.auth.AuthManager
import com.alan.semaforosmx.data.auth.UserRole
import com.alan.semaforosmx.data.aggregation.TimingAggregator
import com.alan.semaforosmx.data.model.AnswerOption
import com.alan.semaforosmx.data.model.AntiAbuse
import com.alan.semaforosmx.data.model.DayType
import com.alan.semaforosmx.data.model.LightChat
import com.alan.semaforosmx.data.model.LightChatRules
import com.alan.semaforosmx.data.model.LightStatus
import com.alan.semaforosmx.data.model.NewLightStatus
import com.alan.semaforosmx.data.model.ReportSource
import com.alan.semaforosmx.data.model.TimingReport
import com.alan.semaforosmx.data.model.TrafficLight
import com.alan.semaforosmx.data.repository.InMemoryTimingRepository
import com.alan.semaforosmx.data.repository.RepositoryProvider
import com.alan.semaforosmx.sensing.GpsVerification
import com.alan.semaforosmx.sensing.LocationHelper
import com.alan.semaforosmx.sensing.MovementDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Servicio en primer plano del widget flotante.
 *
 * El widget trabaja en SEGUNDO PLANO mientras la app está cerrada: el
 * servicio vigila la ubicación y el overlay solo APARECE cuando hay un
 * semáforo cerca (≤ 150 m) y se OCULTA al alejarse (> 200 m, con
 * histéresis para no parpadear en el límite). Nunca se muestra mientras
 * la app está abierta: dentro de la app está el menú; el widget es para
 * cuando manejas con otra app al frente.
 *
 * Dos capas de overlay (decisión de Alan 2026-12-03):
 * - **LED de pantalla completa**: una ventana a pantalla completa con el
 *   brillo en TODO el contorno de la pantalla (centro transparente, no
 *   tocable, siempre debajo del widget). Es la alerta luminosa.
 * - **Widget**: la píldora/barra compacta con la cuenta regresiva y los
 *   botones, arrastrable a libre demanda. Ya NO lleva borde LED.
 *
 * Dos modos según el nivel del usuario (ver [WidgetMode]):
 * - FULL (Colaborador/Plus): barra vertical en el borde derecho con la
 *   cuenta regresiva, los botones «Sync verde» y «Aquí hay un semáforo» y
 *   el slider de opacidad.
 * - LED_ONLY (usuario normal): solo una píldora con la cuenta regresiva.
 *   Sin botones, sin opacidad.
 * El modo se re-evalúa cada 30 s y después de cada aporte: al llegar a
 * los 20 semáforos distintos del mes, el widget pasa a completo solo.
 *
 * Tamaño moderado (decisión de Alan): barra/píldora compacta de como
 * máximo un tercio del ancho de la pantalla, en un borde, arrastrable.
 * El widget nunca cubre toda la pantalla (el LED sí es a pantalla
 * completa, pero solo dibuja en las orillas y deja pasar los toques).
 *
 * - Cada segundo recalcula la cuenta regresiva con el semáforo VERIFICADO
 *   más cercano. Los semáforos UNVERIFIED (grises) nunca sirven alertas.
 * - Alerta (parpadeo + vibración opcional) cuando faltan ≤ 3 s para el verde.
 * - Los botones registran el momento real del cambio y corrigen la base de
 *   datos, con verificación GPS y anti-abuso (ubicación simulada, saltos
 *   imposibles, salto GPS con el coche detenido).
 * - La detección pasiva (acelerómetro + GPS) registra el arranque del coche
 *   como reporte solo si cae dentro de la ventana de verde estimado ± 15 s.
 *
 * Modo prueba (solo Admin, ver [TestModeSimulator]): con el interruptor
 * de Ajustes (detrás del desbloqueo de 7 toques en la versión), el
 * servicio usa una ubicación SIMULADA (~30 m del semáforo verificado más
 * cercano) y un ciclo de tiempos sintético de 30 s, alimentando la misma
 * ruta de proximidad que el GPS real. El widget lleva la marca «PRUEBA»,
 * los botones no guardan nada y la detección pasiva queda desactivada:
 * ningún dato de prueba toca el repositorio real. En v1, con login de
 * Google y roles, el modo prueba se limitará al rol Admin y el desbloqueo
 * de 7 toques desaparecerá.
 */
class FloatingWidgetService : Service(), SavedStateRegistryOwner {

    companion object {
        private const val TAG = "FloatingWidgetService"
        const val ACTION_START = "com.alan.semaforosmx.widget.START"
        const val ACTION_STOP = "com.alan.semaforosmx.widget.STOP"
        const val ACTION_TEST_SHOW = "com.alan.semaforosmx.widget.TEST_SHOW"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "semaforos_mx_widget"
        private const val PREFS = "semaforos_mx_prefs"
        private const val PREF_OPACITY = "widget_opacity"
        private const val PREF_CONFIRMED_LIGHTS = "confirmed_light_ids"

        /** Tope de semáforos confirmados con el chip que se persisten. */
        private const val MAX_CONFIRMED_LIGHT_IDS = 200
        private const val PREF_VIBRATION = "vibration_enabled"

        /** Cuánto dura visible la leyenda transitoria del widget (ms).
         *  Decisión de Alan (2026-11-20): 1–2 s cuando mucho. */
        private const val STATUS_MESSAGE_MILLIS = 1500L

        /** Cuánto dura visible el widget en la prueba manual (ms). */
        private const val TEST_OVERLAY_MILLIS = 10_000L

        /** Mensajes del widget que son errores (leyenda roja, no verde). */
        private val ERROR_STATUS_RES_IDS = setOf(
            R.string.no_gps_fix,
            R.string.gps_mock,
            R.string.gps_stale,
            R.string.gps_inaccurate,
            R.string.must_be_near_light,
            R.string.report_rejected
        )

        /** Radio de detección de semáforos cercanos (metros). */
        const val DETECTION_RADIUS_METERS = 40.0

        /**
         * Proximidad del widget (metros): el overlay APARECE cuando hay un
         * semáforo verificado a ≤ 150 m y se OCULTA cuando no hay ninguno
         * a ≤ 200 m. La histéresis (150/200) evita que parpadee en el
         * límite al manejar por el borde del radio.
         */
        const val PROXIMITY_SHOW_RADIUS_METERS = 150.0
        const val PROXIMITY_HIDE_RADIUS_METERS = 200.0

        /** Segundos antes del verde en que empieza la alerta. */
        const val ALERT_THRESHOLD_SECONDS = 3

        /**
         * Tamaño del widget (dp): barra vertical completa (Colaborador) de
         * 120 dp de ancho — un tercio de una pantalla típica de 360 dp —
         * y píldora solo-LED (usuario normal) de 160 × 72 dp. Moderado y
         * compacto: nunca cubre toda la pantalla.
         */
        const val FULL_WIDGET_WIDTH_DP = 120
        const val FULL_WIDGET_HEIGHT_DP = 340
        /** Altura extra del panel de mensajería cuando está abierto. */
        const val CHAT_EXTRA_HEIGHT_DP = 300
        const val LED_WIDGET_WIDTH_DP = 160
        const val LED_WIDGET_HEIGHT_DP = 72

        /** Posición inicial: barra a la derecha, píldora arriba al centro. */
        const val FULL_WIDGET_TOP_DP = 120
        const val FULL_WIDGET_EDGE_MARGIN_DP = 8
        const val LED_WIDGET_TOP_DP = 24
        /** Ticks de 1 s entre refrescos del chat abierto (~10 s). */
        const val CHAT_REFRESH_TICKS = 10

        /** Cada cuántos segundos (ticks de 1 s) se re-evalúa el modo. */
        const val MODE_RECHECK_TICKS = 30

        /** Arranca el widget desde cualquier Activity. */
        fun start(context: Context) {
            val intent = Intent(context, FloatingWidgetService::class.java)
                .setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        /** Detiene el widget desde cualquier Activity. */
        fun stop(context: Context) {
            val intent = Intent(context, FloatingWidgetService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }

        /**
         * Muestra el widget ~10 s para verificar que el overlay funciona
         * (diagnóstico de Alan 2026-11-29: «sigo sin ver el widget»).
         * Si el widget aparece, el overlay está bien y el problema es
         * permisos de ubicación o proximidad; si no aparece, falta el
         * permiso de superposición.
         */
        fun testShowOverlay(context: Context) {
            val intent = Intent(context, FloatingWidgetService::class.java)
                .setAction(ACTION_TEST_SHOW)
            context.startForegroundService(intent)
        }

        /**
         * ¿La app está al frente? MainActivity lo actualiza en
         * onResume/onPause. El overlay nunca se muestra mientras la app
         * está abierta: dentro de la app está el menú; el widget trabaja
         * en segundo plano cuando la app está cerrada.
         */
        @Volatile
        var appInForeground: Boolean = false
            private set

        fun setAppInForeground(value: Boolean) {
            appInForeground = value
        }
    }

    // Estado del overlay (Compose).
    private var ledState by mutableStateOf(LedState.UNKNOWN)
    private var secondsLeft by mutableIntStateOf(0)
    private var showCountdown by mutableStateOf(false)
    private var opacity by mutableFloatStateOf(0.9f)
    private var widgetMode by mutableStateOf(WidgetMode.LED_ONLY)

    /** Modo prueba activo: ubicación y tiempos simulados, sin guardar nada. */
    private var isTestMode by mutableStateOf(false)

    /**
     * Ubicación de prueba activa (fake GPS fijada desde el mapa): el
     * servicio usa ese punto como si fuera el GPS, con datos reales de
     * tiempos (a diferencia del modo prueba, que usa un ciclo sintético).
     * Los reportes desde aquí van marcados como simulados.
     */
    private var testLocationActive by mutableStateOf(false)
    private var testLocationPoint: Pair<Double, Double>? = null
    /** Instante (ms) en que se fijó la ubicación de prueba activa. */
    private var testLocationSetAtMillis: Long = 0L

    /**
     * Prueba manual del widget activa (botón «Probar widget» en Alertas):
     * el overlay se fuerza visible ~10 s aunque no haya semáforo cerca o
     * la app esté al frente. Mientras dura, la lógica normal de
     * visibilidad y el refresco de modo no lo tocan.
     */
    private var testOverlayActive = false
    private var testOverlayJob: Job? = null
    private var testSavedMode: WidgetMode? = null

    /** Último estado «cerca/lejos» reflejado en la notificación (evita
     *  re-notificar en cada fix GPS). */
    private var lastNotifiedNearLight: Boolean? = null

    /**
     * Semáforo nuevo «armado» desde el widget (flujo de dos pasos):
     * el conductor presiona «Aquí hay un semáforo» detenido en rojo, el
     * widget muestra «LISTO PARA SYNC» y el semáforo solo se crea cuando
     * presiona «Sync verde» al cambiar a verde. Ver
     * [PendingNewLightTracker].
     */
    private val pendingNewLightTracker = PendingNewLightTracker()
    private var readyToSync by mutableStateOf(false)
    private var readyTimeoutJob: Job? = null
    /**
     * Leyenda transitoria DENTRO del widget (confirmaciones y errores).
     * Reemplaza a los Toast para las acciones del widget: en Android 11+
     * los Toast desde segundo plano están bloqueados y el conductor nunca
     * los veía (reportado por Alan, 2026-11-20).
     */
    private var statusMessageResId by mutableStateOf<Int?>(null)
    private var statusIsError by mutableStateOf(false)
    private var statusMessageJob: Job? = null

    /**
     * Mensajería ligera por semáforo («¿Ahí hay algo?»): chat vigente
     * del semáforo cercano y si el panel está abierto en el widget.
     * Solo se puede preguntar/responder DETENIDO (velocidad 0) en un
     * semáforo verificado a ≤ 150 m — nunca manejando.
     */
    private var lightChat by mutableStateOf<LightChat?>(null)
    private var chatOpen by mutableStateOf(false)
    /** Espejo observable de MovementDetector.isStopped (para el overlay). */
    private var isStoppedState by mutableStateOf(false)
    /** Ticks de 1 s desde el último refresco del chat (se refresca cada ~10 s). */
    private var ticksSinceChatRefresh = 0
    /** Inicio del ciclo de prueba actual (ms); el LED cicla cada 30 s. */
    private var testCycleStartMillis: Long = 0L
    /** Ubicación simulada (~30 m del semáforo de prueba). */
    private var testSimulatedLocation: Location? = null
    /** Último estado LED en modo prueba (vibrar solo al entrar en ALERT). */
    private var previousTestLedState: LedState? = null

    /**
     * El interruptor de modo prueba vive en Ajustes (la actividad): este
     * listener lo aplica en cuanto cambia, sin reiniciar el servicio.
     * Actividad y servicio corren en el mismo proceso, así que el listener
     * de preferencias sí llega (ver AndroidManifest: sin android:process).
     */
    private val testModePrefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == TEST_MODE_PREF_KEY) {
                scope.launch { applyTestMode(prefs.getBoolean(TEST_MODE_PREF_KEY, false)) }
            }
        }

    /**
     * La ubicación de prueba se fija desde el mapa (otra pantalla, mismo
     * proceso): este listener la aplica en cuanto cambia, sin reiniciar
     * el servicio.
     */
    private val testLocationPrefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            scope.launch { refreshTestLocationState() }
        }

    // SupervisorJob (no Job): si una corrutina hija falla (p. ej. una
    // actualización de proximidad), no cancela al resto — el ticker y la
    // prueba manual siguen vivos. Con Job plano, un fallo congelaba el
    // overlay en pantalla para siempre (bug Alan 2026-11-29: LED pegado).
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var tickerJob: Job? = null

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    /** Ventana del LED de pantalla completa (brillo en todo el contorno). */
    private var ledOverlayView: ComposeView? = null
    private var ledOverlayParams: WindowManager.LayoutParams? = null
    private var locationManager: LocationManager? = null
    private var lastLocation: Location? = null
    private var previousLocation: Location? = null
    private var nearestLight: TrafficLight? = null
    /** Semáforo verificado más cercano dentro del radio de proximidad. */
    private var nearbyLight: TrafficLight? = null
    /**
     * Semáforo sin confirmar (UNVERIFIED) más cercano dentro del radio de
     * proximidad: candidato para el chip «Confirmar semáforo».
     */
    private var unverifiedLight by mutableStateOf<TrafficLight?>(null)
    /** Chip «Confirmar semáforo» visible (lo recalcula el ticker cada segundo). */
    private var showConfirmChip by mutableStateOf(false)
    /** Semáforos que ESTE usuario ya confirmó con el chip (no volver a ofrecer). */
    private var confirmedLightIds: MutableSet<String> = mutableSetOf()
    private var lastAlertedLightId: String? = null
    /** Último reporte pasivo: (semáforo, momento). Evita duplicados. */
    private var lastPassiveReport: Pair<String, Long>? = null
    /** Ticks de 1 s desde la última re-evaluación del modo de widget. */
    private var ticksSinceModeCheck = 0

    /** Detección pasiva de arranque + estado detenido (anti-abuso). */
    private val movementDetector by lazy {
        MovementDetector(this) { startedAtMillis -> onVehicleStarted(startedAtMillis) }
    }

    /**
     * ID de usuario para los reportes, resuelto EN CADA USO (no en lazy):
     * con Supabase es el ID de la cuenta de Google si hay sesión, o null
     * si no (los reportes anónimos van con user_id nulo, como exige RLS);
     * en modo local es el ID anónimo del dispositivo.
     */
    private fun currentUserId(): String? =
        if (RepositoryProvider.useSupabase) AuthManager.cachedUserId()
        else UserIdentity.get(this)

    /**
     * ¿El usuario actual es ADMIN (solo Alan)? Privilegios totales:
     * puede probar con ubicación simulada (fake GPS) — se saltan la
     * verificación GPS y la detección de saltos sospechosos.
     */
    private fun isAdmin(): Boolean =
        RepositoryProvider.useSupabase &&
            AuthManager.cachedUserRole() == UserRole.ADMIN

    /** ¿El sync desde el widget exige login y no hay sesión? (SPEC §4.7.) */
    private fun loginRequired(): Boolean =
        RepositoryProvider.useSupabase && !AuthManager.isSignedInCached()

    /** Avisa que hay que iniciar sesión y abre la app (Ajustes tiene el botón). */
    private fun promptLogin() {
        showServiceToast(R.string.login_required_toast)
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }

    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    // SavedStateRegistryOwner exige también ser LifecycleOwner: el servicio
    // maneja su propio ciclo de vida (el overlay de Compose lo necesita).
    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            previousLocation = lastLocation
            lastLocation = location
            // En modo prueba el GPS real no mueve el widget: la ubicación
            // simulada alimenta la misma ruta de proximidad. Con ubicación
            // de prueba activa pasa lo mismo: el punto fijado manda y el
            // GPS real solo se guarda como referencia.
            if (!isTestMode && !testLocationActive) {
                scope.launch(Dispatchers.IO) { updateNearestLight(location) }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performAttach()
        // ORDEN CRÍTICO (crash v0.3.1, reportado en POCO X6 Pro 18 nov 2026):
        // performAttach registra el observador Recreator, y al despachar
        // ON_CREATE Recreator llama consumeRestoredStateForKey, que exige
        // que performRestore ya haya corrido. Con el orden anterior
        // (ON_CREATE antes de performRestore) el servicio se cerraba al
        // instante en cada arranque y el widget nunca aparecía. El orden
        // correcto es: attach → restore → ON_CREATE.
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        opacity = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(PREF_OPACITY, 0.9f)
        // Semáforos ya confirmados con el chip: no volver a ofrecerlos.
        confirmedLightIds = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(PREF_CONFIRMED_LIGHTS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(testModePrefsListener)
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(testLocationPrefsListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWidget()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TEST_SHOW -> {
                startWidget()
                showTestOverlay()
            }
            else -> startWidget()
        }
        return START_STICKY
    }

    private fun startWidget() {
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        // El overlay NO se muestra al arrancar: aparece solo cuando hay un
        // semáforo cerca (lo decide updateNearestLight con cada fix GPS).
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        startLocationUpdates()
        movementDetector.start()
        scope.launch { refreshWidgetMode() }
        // Si el modo prueba quedó encendido en Ajustes, activarlo al
        // arrancar — pero solo si su sesión sigue vigente (v1.1.30: 10
        // minutos desde que se encendió). Una sesión vencida u olvidada
        // se apaga aquí mismo en vez de reactivarse: antes, el servicio
        // la revivía en cada arranque y el LED simulaba solo, días
        // después, sin estar cerca de ningún semáforo (Alan 2026-12-05).
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(TEST_MODE_PREF_KEY, false)) {
            val startedAt = prefs.getLong(TEST_MODE_STARTED_AT_PREF_KEY, 0L)
            if (TestSessionPolicy.sessionExpired(
                    startedAt,
                    System.currentTimeMillis(),
                    TestSessionPolicy.TEST_MODE_SESSION_MINUTES
                )
            ) {
                prefs.edit().putBoolean(TEST_MODE_PREF_KEY, false)
                    .remove(TEST_MODE_STARTED_AT_PREF_KEY).apply()
            } else {
                testCycleStartMillis = startedAt
                scope.launch { applyTestMode(true, startedAt) }
            }
        }
        // Si hay una ubicación de prueba fijada, aplicarla al arrancar.
        scope.launch { refreshTestLocationState() }
        startTicker()
    }

    /**
     * El usuario cerró el widget con la X (Alan, 2026-12-05: «se apaga
     * al cerrar el widget»): la simulación se apaga con él. Se apaga el
     * interruptor de modo prueba en preferencias (el toggle de Ajustes
     * lo lee y queda en OFF; se borra también la marca de inicio de
     * sesión) y se quita la ubicación de prueba fijada, para que ninguna
     * de las dos vuelva a simular sola hasta que Alan la vuelva a
     * encender a mano (interruptor de Ajustes o «Elegir ubicación de
     * prueba»). Solo este cierre explícito apaga la simulación: el
     * ocultado automático (alejarse, abrir la app) y la detención del
     * servicio (toggle de Alertas, onDestroy) NO la tocan — ver
     * [SimulationClosePolicy]. El aviso solo sale si había simulación
     * activa; cerrar el widget normal no dice nada.
     */
    private fun closeWidgetByUser() {
        val cleared = SimulationClosePolicy.clearedOn(
            SimulationClosePolicy.CloseReason.USER_CLOSE
        )
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var hadSimulation = false
        if (cleared.testMode && prefs.getBoolean(TEST_MODE_PREF_KEY, false)) {
            prefs.edit().putBoolean(TEST_MODE_PREF_KEY, false)
                .remove(TEST_MODE_STARTED_AT_PREF_KEY).apply()
            hadSimulation = true
        }
        if (cleared.testLocation && TestLocationPrefs.isActive(this)) {
            TestLocationPrefs.clear(this)
            hadSimulation = true
        }
        if (hadSimulation) {
            showServiceToast(R.string.test_mode_closed_off)
        }
        stopWidget()
        stopSelf()
    }

    private fun stopWidget() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        tickerJob?.cancel()
        movementDetector.stop()
        locationManager?.removeUpdates(locationListener)
        detachOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Estado transitorio de prueba: al re-arrancar, startWidget lo
        // vuelve a calcular desde la preferencia.
        testSimulatedLocation = null
        previousTestLedState = null
        isTestMode = false
        // Limpieza de la prueba manual del widget.
        testOverlayJob?.cancel()
        testOverlayJob = null
        testOverlayActive = false
        testSavedMode?.let { widgetMode = it }
        testSavedMode = null
        statusMessageResId = null
        lastNotifiedNearLight = null
    }

    /**
     * Muestra u oculta el overlay según la proximidad (debe correr en el
     * hilo principal: WindowManager + Compose). El overlay se muestra solo
     * si hay un semáforo cerca Y la app está cerrada; en cuanto te alejas
     * o abres la app, se oculta.
     */
    private fun applyOverlayVisibility(shouldShow: Boolean) {
        if (shouldShow && !appInForeground) {
            attachOverlay()
        } else {
            detachOverlay()
        }
    }

    /**
     * Prueba manual del widget (botón «Probar widget» en Alertas): fuerza
     * el overlay visible ~10 s en modo completo, sin importar la
     * proximidad ni si la app está al frente. Diagnóstico de Alan
     * (2026-11-29): si el widget aparece aquí, el overlay funciona y el
     * problema es permisos de ubicación o proximidad; si no aparece, falta
     * el permiso de superposición (se avisa con Toast).
     */
    private fun showTestOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            showServiceToast(R.string.widget_test_no_permission)
            return
        }
        testOverlayJob?.cancel()
        testOverlayActive = true
        testSavedMode = widgetMode
        // Mostrar el widget completo (con botones) para que la prueba
        // sea la experiencia real, no solo la píldora LED.
        widgetMode = WidgetMode.FULL
        statusMessageResId = R.string.widget_test_legend
        statusIsError = false
        attachOverlay()
        testOverlayJob = scope.launch {
            delay(TEST_OVERLAY_MILLIS)
            endTestOverlay()
        }
    }

    /** Termina la prueba manual: restaura el modo y quita el overlay.
     *  Si hay un semáforo cerca de verdad, el próximo fix GPS lo vuelve
     *  a mostrar por la vía normal. */
    private fun endTestOverlay() {
        testOverlayActive = false
        testSavedMode?.let { widgetMode = it }
        testSavedMode = null
        statusMessageResId = null
        detachOverlay()
    }

    private fun attachOverlay() {
        if (overlayView != null) return
        // Sin permiso de superposición el widget nunca puede aparecer; no
        // intentar mostrarlo (addView lanzaría SecurityException y tumbaría
        // el servicio en bucle). La app lo pide desde Alertas/Ajustes.
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Sin permiso de overlay: widget no disponible")
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        // LED de pantalla completa PRIMERO (queda debajo del widget): brillo
        // en todo el contorno de la pantalla, centro transparente y NO
        // tocable — los toques pasan a la app de abajo y al widget.
        val ledView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@FloatingWidgetService)
            setViewTreeSavedStateRegistryOwner(this@FloatingWidgetService)
            setContent {
                ScreenEdgeLed(
                    state = ledState,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        val ledParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        try {
            windowManager?.addView(ledView, ledParams)
        } catch (e: Exception) {
            // Fallar suave: sin LED no hay alerta, pero el servicio sigue
            // vigilando por si el permiso llega después.
            Log.w(TAG, "No se pudo mostrar el LED de pantalla", e)
            return
        }
        ledOverlayView = ledView
        ledOverlayParams = ledParams
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@FloatingWidgetService)
            setViewTreeSavedStateRegistryOwner(this@FloatingWidgetService)
            setContent {
                WidgetOverlay(
                    ledState = ledState,
                    secondsLeft = secondsLeft.takeIf { showCountdown },
                    showCountdown = showCountdown,
                    opacity = opacity,
                    mode = widgetMode,
                    isTestMode = isTestMode,
                    // La insignia PRUEBA se ve también con ubicación de
                    // prueba activa (los botones sí funcionan ahí).
                    showTestBadge = isTestMode || testLocationActive,
                    readyToSync = readyToSync,
                    statusMessageResId = statusMessageResId,
                    statusIsError = statusIsError,
                    showAskButton = nearbyLight != null && isStoppedState && !isTestMode,
                    showConfirmChip = showConfirmChip,
                    onConfirmLight = { onConfirmLightPressed() },
                    chatOpen = chatOpen,
                    lightChat = lightChat,
                    chatUserId = currentUserId(),
                    onAsk = { onAskPressed() },
                    onAnswer = { option -> onAnswerPressed(option) },
                    onCloseChat = { onCloseChat() },
                    onOpacityChange = { value ->
                        opacity = value
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().putFloat(PREF_OPACITY, value).apply()
                    },
                    onSyncVerde = { onSyncVerdePressed() },
                    onAquiHaySemaforo = { onAquiHaySemaforoPressed() },
                    onDrag = { dragAmount -> moveWidget(dragAmount.x, dragAmount.y) },
                    onClose = { closeWidgetByUser() }
                )
            }
        }
        // Ventana compacta y arrastrable en un borde de la pantalla
        // (barra de 120 dp o píldora de 160 dp según el modo): claramente
        // visible, pero nunca cubre toda la pantalla. Los toques fuera de
        // la ventana pasan a la app de abajo.
        val density = resources.displayMetrics.density
        val (widthDp, heightDp) = widgetWindowSizeDp(widgetMode)
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        val screenWidthPx = resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val (xDp, yDp) = widgetWindowPositionDp(widgetMode, screenWidthPx, density)
            x = (xDp * density).toInt()
            y = (yDp * density).toInt()
        }
        try {
            windowManager?.addView(view, params)
        } catch (e: Exception) {
            // Fallar suave: sin overlay no hay widget, pero el servicio
            // sigue vigilando por si el permiso llega después.
            Log.w(TAG, "No se pudo mostrar el widget", e)
            // Sin widget no hay nada que alertar: quitar también el LED.
            try {
                windowManager?.removeView(ledView)
            } catch (_: Exception) {
                // El LED ya no estaba: nada que limpiar.
            }
            ledOverlayView = null
            ledOverlayParams = null
            return
        }
        overlayView = view
        overlayParams = params
    }

    /** Quita el overlay de la pantalla (el servicio sigue vigilando). */
    private fun detachOverlay() {
        // Si había un reporte armado («listo para sync»), se cancela en
        // silencio: el conductor se alejó o abrió la app sin sincronizar.
        if (pendingNewLightTracker.isArmed) {
            cancelPendingNewLight(showToast = false)
        }
        overlayView?.let { windowManager?.removeView(it) }
        overlayView = null
        overlayParams = null
        ledOverlayView?.let { windowManager?.removeView(it) }
        ledOverlayView = null
        ledOverlayParams = null
    }

    /** Tamaño de la ventana (ancho × alto, en dp) según el modo. */
    private fun widgetWindowSizeDp(mode: WidgetMode): Pair<Int, Int> = when (mode) {
        WidgetMode.FULL -> FULL_WIDGET_WIDTH_DP to
            (FULL_WIDGET_HEIGHT_DP + if (chatOpen) CHAT_EXTRA_HEIGHT_DP else 0)
        WidgetMode.LED_ONLY -> LED_WIDGET_WIDTH_DP to LED_WIDGET_HEIGHT_DP
    }

    /**
     * Posición inicial de la ventana (x, y en dp): la barra completa va en
     * el borde derecho; la píldora solo-LED va arriba al centro.
     */
    private fun widgetWindowPositionDp(
        mode: WidgetMode,
        screenWidthPx: Int,
        density: Float
    ): Pair<Float, Float> = when (mode) {
        WidgetMode.FULL -> {
            val screenWidthDp = screenWidthPx / density
            (screenWidthDp - FULL_WIDGET_WIDTH_DP - FULL_WIDGET_EDGE_MARGIN_DP).toFloat() to
                FULL_WIDGET_TOP_DP.toFloat()
        }
        WidgetMode.LED_ONLY -> {
            val screenWidthDp = screenWidthPx / density
            ((screenWidthDp - LED_WIDGET_WIDTH_DP) / 2f) to LED_WIDGET_TOP_DP.toFloat()
        }
    }

    /**
     * Re-evalúa el modo de widget según el nivel actual del usuario
     * (Colaborador/Plus → completo; Gratis → solo LED). Si el modo cambió
     * y el overlay está visible, la ventana se redimensiona y se
     * reposiciona (la posición arrastrada se restablece: el cambio de modo
     * es raro y el tamaño cambia de todas formas).
     */
    private suspend fun refreshWidgetMode() {
        // Durante la prueba manual el modo se forzó a FULL: no recalcular.
        if (testOverlayActive) return
        // Sin login (con Supabase) no hay cuota que acreditar: solo LED.
        if (loginRequired()) {
            if (widgetMode != WidgetMode.LED_ONLY) {
                widgetMode = WidgetMode.LED_ONLY
                updateOverlaySize(WidgetMode.LED_ONLY)
            }
            return
        }
        // El ADMIN siempre ve el widget completo (es el dueño probando la
        // app: sin botones no puede verificar SYNC VERDE / AQUÍ HAY
        // SEMÁFORO — reporte de Alan 2026-11-29: «sigo sin widget de Sync
        // ni de aquí hay semáforo»). En modo prueba también se fuerza
        // completo para que la prueba muestre el widget real.
        if (isAdmin() || isTestMode) {
            if (widgetMode != WidgetMode.FULL) {
                widgetMode = WidgetMode.FULL
                updateOverlaySize(WidgetMode.FULL)
            }
            return
        }
        val uid = currentUserId() ?: return
        val contribution = withContext(Dispatchers.IO) {
            RepositoryProvider.repository.contributionFor(
                uid, InMemoryTimingRepository.currentMonth()
            )
        }
        val newMode = AdsManager.widgetMode(contribution)
        if (newMode == widgetMode) return
        widgetMode = newMode
        updateOverlaySize(newMode)
    }

    /** Ajusta el tamaño y la posición de la ventana del overlay al modo. */
    private fun updateOverlaySize(mode: WidgetMode) {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        val density = resources.displayMetrics.density
        val (widthDp, heightDp) = widgetWindowSizeDp(mode)
        params.width = (widthDp * density).toInt()
        params.height = (heightDp * density).toInt()
        val screenWidthPx = resources.displayMetrics.widthPixels
        val (xDp, yDp) = widgetWindowPositionDp(mode, screenWidthPx, density)
        params.x = (xDp * density).toInt()
        params.y = (yDp * density).toInt()
        windowManager?.updateViewLayout(view, params)
    }

    /** Mueve la ventana del widget siguiendo el arrastre del asa. */
    private fun moveWidget(dx: Float, dy: Float) {
        val params = overlayParams ?: return
        val view = overlayView ?: return
        params.x = (params.x + dx).toInt()
        params.y = (params.y + dy).toInt()
        windowManager?.updateViewLayout(view, params)
    }

    private fun startLocationUpdates() {
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        try {
            @Suppress("MissingPermission") // El permiso se pide en MainActivity antes de arrancar.
            locationManager?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                2_000L, // cada 2 s
                5f, // o cada 5 m
                locationListener
            )
        } catch (_: SecurityException) {
            // Sin permiso de ubicación el widget no puede detectar semáforos.
            ledState = LedState.UNKNOWN
        }
    }

    /**
     * Activa o desactiva el modo prueba (ver [TestModeSimulator]). Al
     * activar, se elige el semáforo verificado más cercano a la última
     * ubicación real (o a Lincoln / Ruiz Cortines si no hay ninguno a
     * menos de 2 km) y se simula estar parado a ~30 m de él, alimentando
     * la MISMA ruta de proximidad que el GPS real ([updateNearestLight]).
     * Al desactivar, el servicio vuelve al GPS real de inmediato.
     *
     * La ubicación simulada NUNCA se guarda en [lastLocation] ni se pasa
     * a la verificación GPS: los reportes quedan bloqueados por las
     * guardas de [onSyncVerdePressed], [onAquiHaySemaforoPressed] y
     * [onVehicleStarted], así que ningún dato de prueba toca el
     * repositorio real.
     */
    /**
     * Aplica la ubicación de prueba fijada desde el mapa: si está activa
     * y el usuario puede usarla (ADMIN o Plus+fakeGPS), el servicio usa
     * ese punto como si fuera el GPS (con datos reales de tiempos). Si
     * se quitó, vuelve al GPS real de inmediato.
     */
    private suspend fun refreshTestLocationState() {
        val canUse = TestLocationPolicy.canUseTestLocation(
            isAdmin(),
            com.alan.semaforosmx.data.PlusPrefs.isFakeGpsEnabled(this, isAdmin())
        )
        var point = TestLocationPrefs.activeUsablePoint(this, canUse)
        var setAtMillis = TestLocationPrefs.setAtMillis(this)
        // v1.1.30: la ubicación de prueba se apaga sola a los 30 minutos.
        // Sin marca de inicio (fijada antes de v1.1.30) se trata como
        // vencida: se quita en vez de seguir simulando días después.
        if (point != null && TestSessionPolicy.sessionExpired(
                setAtMillis,
                System.currentTimeMillis(),
                TestSessionPolicy.TEST_LOCATION_SESSION_MINUTES
            )
        ) {
            TestLocationPrefs.clear(this)
            point = null
            setAtMillis = 0L
        }
        val wasActive = testLocationActive
        testLocationPoint = point
        testLocationSetAtMillis = setAtMillis
        testLocationActive = point != null
        if (testLocationActive) {
            // Alimentar el punto de prueba de inmediato (el ticker lo
            // repite cada segundo, como el modo prueba).
            val (lat, lon) = point!!
            val simulated = TestLocationPrefs.buildLocation(lat, lon)
            withContext(Dispatchers.IO) { updateNearestLight(simulated) }
        } else if (wasActive) {
            // Volver al GPS real de inmediato.
            val real = lastLocation
            if (real != null) {
                withContext(Dispatchers.IO) { updateNearestLight(real) }
            } else {
                withContext(Dispatchers.Main) { applyOverlayVisibility(false) }
            }
        }
    }

    /**
     * Ubicación efectiva para reportes y proximidad: la de prueba si está
     * activa; si no, el último fix GPS real.
     */
    private fun effectiveLocation(): Location? {
        val point = testLocationPoint
        if (testLocationActive && point != null) {
            return TestLocationPrefs.buildLocation(point.first, point.second)
        }
        return lastLocation
    }

    private suspend fun applyTestMode(
        enabled: Boolean,
        startedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (enabled == isTestMode) return
        if (enabled) enableTestMode(startedAtMillis) else disableTestMode()
    }

    private suspend fun enableTestMode(
        startedAtMillis: Long = System.currentTimeMillis()
    ) {
        val simulated = withContext(Dispatchers.IO) {
            val repo = RepositoryProvider.repository
            val real = lastLocation
            val target = real?.let {
                TestModeSimulator.selectTargetLight(
                    repo.lightsNear(
                        it.latitude, it.longitude,
                        TestModeSimulator.SEARCH_RADIUS_METERS
                    ),
                    it.latitude, it.longitude,
                    TestModeSimulator.SEARCH_RADIUS_METERS
                )
            } ?: TestModeSimulator.selectTargetLight(
                repo.lightsNear(
                    TestModeSimulator.DEFAULT_LATITUDE,
                    TestModeSimulator.DEFAULT_LONGITUDE,
                    TestModeSimulator.SEARCH_RADIUS_METERS
                ),
                TestModeSimulator.DEFAULT_LATITUDE,
                TestModeSimulator.DEFAULT_LONGITUDE,
                TestModeSimulator.SEARCH_RADIUS_METERS
            )
            target?.let {
                buildSimulatedLocation(TestModeSimulator.simulatedPosition(it))
            }
        }
        if (simulated == null) {
            // Sin semáforos verificados cerca ni en el punto por defecto:
            // no hay nada que simular. El interruptor queda encendido en
            // Ajustes; al arrancar de nuevo el servicio lo reintenta.
            showServiceToast(R.string.test_mode_no_light)
            return
        }
        testCycleStartMillis = startedAtMillis
        // Guardar el inicio de la sesión (v1.1.30): el ticker la apaga
        // sola a los 10 minutos y el arranque no la revive vencida.
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(TEST_MODE_STARTED_AT_PREF_KEY, startedAtMillis).apply()
        previousTestLedState = null
        testSimulatedLocation = simulated
        isTestMode = true
        withContext(Dispatchers.IO) { updateNearestLight(simulated) }
    }

    private suspend fun disableTestMode() {
        isTestMode = false
        testSimulatedLocation = null
        testCycleStartMillis = 0L
        // Borrar la marca de inicio: la próxima vez que se encienda, la
        // sesión de 10 minutos empieza de cero.
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(TEST_MODE_STARTED_AT_PREF_KEY).apply()
        previousTestLedState = null
        ledState = LedState.UNKNOWN
        showCountdown = false
        // Volver al GPS real de inmediato: re-evaluar con el último fix.
        val real = lastLocation
        if (real != null) {
            withContext(Dispatchers.IO) { updateNearestLight(real) }
        } else {
            withContext(Dispatchers.Main) { applyOverlayVisibility(false) }
        }
    }

    /**
     * Construye la ubicación simulada a partir de una posición calculada
     * ([TestModeSimulator.simulatedPosition]). NO es una ubicación
     * simulada del sistema: es un objeto `Location` normal creado en la
     * app, así que `isFromMockProvider` es falso y no dispara la
     * detección anti-abuso. Solo alimenta [updateNearestLight].
     */
    private fun buildSimulatedLocation(position: Pair<Double, Double>): Location =
        Location("test").apply {
            latitude = position.first
            longitude = position.second
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }

    private suspend fun updateNearestLight(location: Location) {
        // Solo semáforos VERIFICADOS sirven alertas: los UNVERIFIED (grises)
        // no tienen datos de confianza todavía.
        val allNear = RepositoryProvider.repository.lightsNear(
            location.latitude, location.longitude, PROXIMITY_HIDE_RADIUS_METERS
        )
        val verifiedNear = allNear.filter { it.status == LightStatus.VERIFIED }
        nearbyLight = verifiedNear.minByOrNull {
            it.distanceToMeters(location.latitude, location.longitude)
        }
        // El semáforo para la cuenta regresiva y los botones es el más
        // cercano dentro del radio de detección (40 m).
        nearestLight = verifiedNear
            .filter {
                it.distanceToMeters(location.latitude, location.longitude) <=
                    DETECTION_RADIUS_METERS
            }
            .minByOrNull {
                it.distanceToMeters(location.latitude, location.longitude)
            }
        // Semáforo sin confirmar (UNVERIFIED) más cercano: candidato para
        // el chip «Confirmar semáforo» (pedido de Alan 2026-11-30).
        unverifiedLight = allNear
            .filter { it.status == LightStatus.UNVERIFIED }
            .minByOrNull {
                it.distanceToMeters(location.latitude, location.longitude)
            }
        if (nearestLight == null) {
            ledState = LedState.UNKNOWN
            showCountdown = false
        }

        // Si el panel de mensajería está abierto y el semáforo cercano
        // cambió (el conductor se movió a otro cruce), cerrarlo: el chat
        // pertenece a UN semáforo.
        if (chatOpen) {
            val chatLightId = lightChat?.question?.lightId
            if (chatLightId != null && nearbyLight?.id != chatLightId) {
                onCloseChat()
            }
        }

        // La notificación refleja si hay semáforo cerca: así el conductor
        // confirma de un vistazo que el servicio vive y detecta (Alan
        // 2026-11-29: «sigo sin ver el widget» — diagnóstico visible).
        val nearNow = nearbyLight != null
        if (nearNow != lastNotifiedNearLight) {
            lastNotifiedNearLight = nearNow
            withContext(Dispatchers.Main) {
                val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification())
            }
        }

        // Visibilidad del overlay (con histéresis): aparece a ≤ 150 m, se
        // oculta cuando no hay nada a ≤ 200 m, y entre 150 y 200 m se queda
        // como está. Corre en el hilo principal (WindowManager + Compose).
        // Durante la prueba manual el overlay se fuerza visible: no tocarlo.
        if (!testOverlayActive) {
            val distance = nearbyLight?.distanceToMeters(
                location.latitude, location.longitude
            )
            val unverifiedDistance = unverifiedLight?.distanceToMeters(
                location.latitude, location.longitude
            )
            val isVisible = overlayView != null
            // El widget también aparece junto a un semáforo SIN confirmar
            // cuando el conductor está DETENIDO: ahí vive el chip
            // «Confirmar semáforo» (pedido de Alan 2026-11-30).
            val nearUnverifiedStopped = unverifiedDistance != null &&
                unverifiedDistance <= PROXIMITY_SHOW_RADIUS_METERS &&
                isStoppedState && !isTestMode
            val shouldShow = when {
                distance == null && unverifiedDistance == null -> false
                distance != null && distance <= PROXIMITY_SHOW_RADIUS_METERS -> true
                nearUnverifiedStopped -> true
                distance == null && unverifiedDistance != null -> false
                distance != null && distance > PROXIMITY_HIDE_RADIUS_METERS -> false
                else -> isVisible // Zona de histéresis: no cambiar.
            }
            if (shouldShow != isVisible) {
                withContext(Dispatchers.Main) { applyOverlayVisibility(shouldShow) }
            } else if (shouldShow && appInForeground) {
                // La app se abrió mientras el widget estaba visible: ocultarlo.
                withContext(Dispatchers.Main) { applyOverlayVisibility(false) }
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                // Cinturón y tirantes: ningún fallo en un tick puede matar
                // el bucle (con Job plano un error congelaba el overlay en
                // pantalla para siempre — bug Alan 2026-11-29).
                try {
                    refreshCountdown()
                    // v1.1.30: las sesiones de prueba se apagan solas
                    // (modo prueba 10 min, ubicación de prueba 30 min).
                    // Apagar el interruptor en preferencias: el listener
                    // aplica el apagado y la app vuelve al GPS real.
                    if (isTestMode && TestSessionPolicy.sessionExpired(
                            testCycleStartMillis,
                            System.currentTimeMillis(),
                            TestSessionPolicy.TEST_MODE_SESSION_MINUTES
                        )
                    ) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().putBoolean(TEST_MODE_PREF_KEY, false).apply()
                        showServiceToast(R.string.test_mode_auto_off)
                    }
                    if (testLocationActive && TestSessionPolicy.sessionExpired(
                            testLocationSetAtMillis,
                            System.currentTimeMillis(),
                            TestSessionPolicy.TEST_LOCATION_SESSION_MINUTES
                        )
                    ) {
                        // refreshTestLocationState detecta el vencimiento,
                        // quita el punto y vuelve al GPS real.
                        scope.launch { refreshTestLocationState() }
                    }
                    // En modo prueba, re-alimentar la ubicación simulada cada
                    // segundo: si el usuario abrió la app (el overlay se
                    // oculta) y la cierra, el widget vuelve a aparecer sin
                    // esperar un fix GPS real (que en modo prueba se ignora).
                    if (isTestMode) {
                        val simulated = testSimulatedLocation
                        if (simulated != null) {
                            scope.launch(Dispatchers.IO) { updateNearestLight(simulated) }
                        }
                    }
                    // Con ubicación de prueba activa, re-alimentar el punto
                    // fijado cada segundo (misma idea, pero con datos reales
                    // de tiempos: la cuenta regresiva es la de verdad).
                    if (testLocationActive) {
                        val point = testLocationPoint
                        if (point != null) {
                            val simulated = TestLocationPrefs.buildLocation(
                                point.first, point.second
                            )
                            scope.launch(Dispatchers.IO) { updateNearestLight(simulated) }
                        }
                    }
                    // Re-evaluar el modo cada 30 s: si el usuario llegó a los 20
                    // semáforos distintos del mes, el widget pasa a completo sin
                    // reiniciar nada.
                    if (++ticksSinceModeCheck >= MODE_RECHECK_TICKS) {
                        ticksSinceModeCheck = 0
                        refreshWidgetMode()
                    }
                    // Espejo observable de «detenido» para el botón de
                    // mensajería (solo se puede preguntar/responder parado).
                    isStoppedState = movementDetector.isStopped
                    // Chip «Confirmar semáforo»: detenido a ≤100 m de un
                    // semáforo sin confirmar que este usuario no haya
                    // confirmado ya (pedido de Alan 2026-11-30).
                    val chipLight = unverifiedLight
                    val chipLocation = effectiveLocation()
                    val chipDistance = if (chipLight != null && chipLocation != null) {
                        chipLight.distanceToMeters(
                            chipLocation.latitude, chipLocation.longitude
                        )
                    } else null
                    showConfirmChip = ConfirmChipPolicy.shouldShow(
                        unverifiedDistanceMeters = chipDistance,
                        isStopped = isStoppedState,
                        isTestMode = isTestMode,
                        alreadyConfirmed = chipLight != null &&
                            chipLight.id in confirmedLightIds
                    )
                    // Con el panel de mensajería abierto, refrescar las
                    // respuestas de otros conductores cada ~10 s.
                    if (chatOpen && ++ticksSinceChatRefresh >= CHAT_REFRESH_TICKS) {
                        ticksSinceChatRefresh = 0
                        refreshChatIfOpen()
                    }
                    // Si la app se abrió, el overlay se oculta (el menú está
                    // dentro de la app; el widget trabaja cuando está cerrada).
                    // Excepción: la prueba manual lo fuerza visible ~10 s.
                    if (appInForeground && overlayView != null && !testOverlayActive) {
                        detachOverlay()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Error en el tick del widget; se continúa", e)
                }
                delay(1_000L)
            }
        }
    }

    private suspend fun refreshCountdown() {
        // Modo prueba PRIMERO (bug Alan 2026-11-29: el LED se congelaba
        // en «¡Verde!»): el ciclo sintético no depende de que haya un
        // semáforo cercano en el repositorio. Antes, si la consulta de
        // semáforos fallaba (nearestLight == null), la función salía sin
        // actualizar el LED y se quedaba pegado en el último estado.
        // No se consulta el repositorio real: los datos de prueba nunca
        // se mezclan con la agregación.
        if (isTestMode) {
            val now = System.currentTimeMillis()
            val elapsedSeconds = (now - testCycleStartMillis) / 1000L
            val fake = TestTimingCycle.stateAt(elapsedSeconds)
            if (fake.ledState == LedState.ALERT &&
                previousTestLedState != LedState.ALERT
            ) {
                vibrateAlert()
            }
            previousTestLedState = fake.ledState
            ledState = fake.ledState
            secondsLeft = fake.secondsLeft
            showCountdown = fake.showCountdown
            return
        }
        val light = nearestLight ?: return
        // Doble protección: aunque el semáforo más cercano se calculó con
        // VERIFICADOS, su estado pudo cambiar entre actualizaciones.
        if (light.status != LightStatus.VERIFIED) {
            ledState = LedState.UNKNOWN
            showCountdown = false
            return
        }
        val now = System.currentTimeMillis()
        val hourSlot = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val dayType = InMemoryTimingRepository.currentDayType()
        val timing = RepositoryProvider.repository.timingFor(light.id, hourSlot, dayType)
        if (timing == null) {
            ledState = LedState.UNKNOWN
            showCountdown = false
            return
        }
        val seconds = TimingAggregator.secondsUntilGreen(timing, now)
        showCountdown = timing.isPredictive && seconds != null
        if (seconds == null) {
            ledState = if (timing.isApproximate) LedState.WAITING else LedState.UNKNOWN
            return
        }
        secondsLeft = seconds
        ledState = when {
            seconds == 0 -> LedState.GREEN
            seconds <= ALERT_THRESHOLD_SECONDS -> {
                if (lastAlertedLightId != light.id + now / 60_000) {
                    lastAlertedLightId = light.id + now / 60_000
                    vibrateAlert()
                }
                LedState.ALERT
            }
            else -> LedState.WAITING
        }
    }

    /** Toast desde el servicio (corre en el hilo principal del scope). */
    private fun showServiceToast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
        // Los Toast desde segundo plano están bloqueados en Android 11+:
        // la confirmación visible va DENTRO del widget (leyenda).
        showWidgetStatus(resId)
    }

    /** Muestra una leyenda transitoria dentro del widget (se limpia sola). */
    private fun showWidgetStatus(resId: Int) {
        statusMessageResId = resId
        statusIsError = resId in ERROR_STATUS_RES_IDS
        // Confirmación que se siente además de verse: vibración corta en
        // éxito (pedido de Alan 2026-11-29: «nada pasa cuando lo
        // presionas, te quedas en la incertidumbre»).
        if (resId !in ERROR_STATUS_RES_IDS) {
            vibrateClick()
        }
        statusMessageJob?.cancel()
        statusMessageJob = scope.launch {
            delay(STATUS_MESSAGE_MILLIS)
            statusMessageResId = null
        }
    }

    /**
     * Anti-abuso: ¿el GPS acaba de brincar mientras el coche está detenido?
     * Si el sensor de movimiento dice que el coche está quieto pero el GPS
     * saltó más de 100 m en menos de 30 s, el fix no es fiable (ubicación
     * simulada o GPS brincando) y el reporte se rechaza.
     */
    private fun isSuspiciousJump(): Boolean {
        val prev = previousLocation ?: return false
        val curr = lastLocation ?: return false
        if (!movementDetector.isStopped) return false
        val dtMillis = (curr.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1_000_000L
        if (dtMillis < 0 || dtMillis > AntiAbuse.STATIONARY_JUMP_WINDOW_MILLIS) return false
        val distance = GpsVerification.distanceMeters(
            prev.latitude, prev.longitude, curr.latitude, curr.longitude
        )
        return distance > AntiAbuse.STATIONARY_JUMP_METERS
    }

    /** El conductor presionó "Sync verde": el semáforo cambió justo ahora. */
    private fun onSyncVerdePressed() {
        // El usuario debe sentir el clic (pedido de Alan 2026-11-29).
        vibrateClick()
        // En modo prueba los botones no guardan nada (además de estar
        // desactivados en el overlay): doble protección, la de verdad es
        // esta — la UI sola no basta.
        if (isTestMode) {
            showServiceToast(R.string.test_mode_no_save)
            return
        }
        // Hay un semáforo nuevo armado («listo para sync»): este toque en
        // SYNC VERDE es el momento del cambio a verde — crea el semáforo
        // en la ubicación guardada y registra el sync.
        pendingNewLightTracker.current?.let { pending ->
            onPendingSyncVerdePressed(pending)
            return
        }
        // Sync desde el widget exige login con Supabase (SPEC §4.7).
        if (loginRequired()) {
            promptLogin()
            return
        }
        scope.launch {
            val light = nearestLight
            val location = effectiveLocation()
            if (light == null) {
                showServiceToast(R.string.no_light_nearby)
                return@launch
            }
            if (location == null) {
                showServiceToast(R.string.no_gps_fix)
                return@launch
            }
            val uid = currentUserId()
            if (uid == null) {
                promptLogin()
                return@launch
            }
            val allowMock = com.alan.semaforosmx.data.PlusPrefs.isFakeGpsEnabled(
                this@FloatingWidgetService, isAdmin()
            )
            val check = GpsVerification.check(
                location, light.latitude, light.longitude,
                bypassAntiAbuse = isAdmin(),
                allowMock = allowMock
            )
            if (check != GpsVerification.Check.OK) {
                showServiceToast(GpsVerification.messageRes(check))
                return@launch
            }
            // Reporte con ubicación simulada (Plus fake GPS o ubicación de
            // prueba): se guarda marcado para uso personal, sin contar
            // para la cuota.
            val simulated = (allowMock || testLocationActive) && location.isFromMockProvider
            if (!isAdmin() && !simulated && isSuspiciousJump()) {
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            val accepted = withContext(Dispatchers.IO) {
                val repo = RepositoryProvider.repository
                val ok = repo.submitReport(
                    TimingReport(
                        lightId = light.id,
                        reportedAtMillis = System.currentTimeMillis(),
                        hourSlot = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                        dayType = InMemoryTimingRepository.currentDayType(),
                        source = ReportSource.MANUAL_SYNC,
                        gpsAccuracyMeters = location.accuracy,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        userId = uid,
                        simulated = simulated
                    )
                )
                if (ok && !simulated) {
                    repo.recordContribution(
                        uid, InMemoryTimingRepository.currentMonth(), light.id
                    )
                }
                ok
            }
            if (!accepted) {
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            // El aporte puede haber completado la cuota Colaborador: el
            // widget pasa a completo sin esperar el re-chequeo de 30 s.
            refreshWidgetMode()
            // Feedback inmediato: el borde se pone verde (solo si el reporte
            // contó; en caso de rechazo el LED no miente).
            ledState = LedState.GREEN
            showCountdown = false
            // Confirmación visible del sync (igual que en el Mapa).
            showServiceToast(R.string.sync_recorded)
        }
    }

    /**
     * El conductor presionó «Confirmar semáforo»: está detenido junto a un
     * semáforo UNVERIFIED (gris) y lo confirma con un toque. Un reporte de
     * tiempo aceptado cuenta como confirmación (SPEC §4.4 punto 4: con 3
     * conductores distintos el semáforo pasa a VERIFIED). Mismo flujo de
     * validación que SYNC VERDE (GPS, anti-abuso, cuota Colaborador).
     */
    private fun onConfirmLightPressed() {
        // El usuario debe sentir el clic (pedido de Alan 2026-11-29).
        vibrateClick()
        // En modo prueba los botones no guardan nada (doble protección).
        if (isTestMode) {
            showServiceToast(R.string.test_mode_no_save)
            return
        }
        // Confirmar exige login con Supabase (SPEC §4.7), como el sync.
        if (loginRequired()) {
            promptLogin()
            return
        }
        scope.launch {
            val light = unverifiedLight ?: return@launch
            val location = effectiveLocation()
            if (location == null) {
                showServiceToast(R.string.no_gps_fix)
                return@launch
            }
            val uid = currentUserId()
            if (uid == null) {
                promptLogin()
                return@launch
            }
            val allowMock = com.alan.semaforosmx.data.PlusPrefs.isFakeGpsEnabled(
                this@FloatingWidgetService, isAdmin()
            )
            val check = GpsVerification.check(
                location, light.latitude, light.longitude,
                bypassAntiAbuse = isAdmin(),
                allowMock = allowMock
            )
            if (check != GpsVerification.Check.OK) {
                showServiceToast(GpsVerification.messageRes(check))
                return@launch
            }
            // Reporte con ubicación simulada (Plus fake GPS o ubicación de
            // prueba): se guarda marcado para uso personal, sin contar
            // para la cuota.
            val simulated = (allowMock || testLocationActive) && location.isFromMockProvider
            if (!isAdmin() && !simulated && isSuspiciousJump()) {
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            val accepted = withContext(Dispatchers.IO) {
                val repo = RepositoryProvider.repository
                val ok = repo.submitReport(
                    TimingReport(
                        lightId = light.id,
                        reportedAtMillis = System.currentTimeMillis(),
                        hourSlot = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                        dayType = InMemoryTimingRepository.currentDayType(),
                        source = ReportSource.MANUAL_SYNC,
                        gpsAccuracyMeters = location.accuracy,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        userId = uid,
                        simulated = simulated
                    )
                )
                if (ok && !simulated) {
                    repo.recordContribution(
                        uid, InMemoryTimingRepository.currentMonth(), light.id
                    )
                }
                ok
            }
            if (!accepted) {
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            // El chip no vuelve a aparecer para este semáforo.
            confirmedLightIds.add(light.id)
            persistConfirmedLightIds()
            // Feedback visible + vibración de éxito (leyenda del widget).
            showServiceToast(R.string.light_confirmed)
            // El aporte puede haber completado la cuota Colaborador: el
            // widget pasa a completo sin esperar el re-chequeo de 30 s.
            refreshWidgetMode()
        }
    }

    /** Persiste los semáforos confirmados con el chip (con tope de tamaño). */
    private fun persistConfirmedLightIds() {
        if (confirmedLightIds.size > MAX_CONFIRMED_LIGHT_IDS) {
            val excess = confirmedLightIds.size - MAX_CONFIRMED_LIGHT_IDS
            confirmedLightIds = confirmedLightIds.drop(excess).toMutableSet()
        }
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(PREF_CONFIRMED_LIGHTS, confirmedLightIds.toSet()).apply()
    }

    /**
     * El conductor presionó «Aquí hay un semáforo»: está detenido en rojo
     * en un semáforo que la app no conoce. Flujo de dos pasos: NO se crea
     * el semáforo todavía — el widget queda en modo «listo para sync»
     * (leyenda visible) y el semáforo se crea recién cuando el conductor
     * presiona «Sync verde» al cambiar a verde (ver [onSyncVerdePressed]).
     * Si ya estaba armado, este botón cancela el reporte pendiente.
     */
    private fun onAquiHaySemaforoPressed() {
        // El usuario debe sentir el clic (pedido de Alan 2026-11-29).
        vibrateClick()
        // En modo prueba los botones no guardan nada (ver onSyncVerdePressed).
        if (isTestMode) {
            showServiceToast(R.string.test_mode_no_save)
            return
        }
        // Segundo toque mientras está armado = cancelar el reporte.
        if (pendingNewLightTracker.isArmed) {
            cancelPendingNewLight(showToast = true)
            return
        }
        // Agregar semáforos exige login con Supabase (SPEC §4.7).
        if (loginRequired()) {
            promptLogin()
            return
        }
        scope.launch {
            // Con ubicación de prueba activa se usa el punto fijado; si
            // no, un fix GPS fresco real (el semáforo nuevo se crea EN
            // la ubicación actual).
            val location = if (testLocationActive) {
                effectiveLocation()
            } else {
                LocationHelper.getFreshLocation(this@FloatingWidgetService)
            }
            if (location == null) {
                showServiceToast(R.string.no_gps_fix)
                return@launch
            }
            val uid = currentUserId()
            if (uid == null) {
                promptLogin()
                return@launch
            }
            val allowMock = com.alan.semaforosmx.data.PlusPrefs.isFakeGpsEnabled(
                this@FloatingWidgetService, isAdmin()
            )
            val check = GpsVerification.check(
                location, null, null,
                bypassAntiAbuse = isAdmin(),
                allowMock = allowMock
            )
            if (check != GpsVerification.Check.OK) {
                showServiceToast(GpsVerification.messageRes(check))
                return@launch
            }
            // Armado con ubicación simulada (Plus fake GPS o ubicación de
            // prueba): el reporte va marcado y no cuenta para la cuota
            // (SPEC §9).
            val simulated = (allowMock || testLocationActive) && location.isFromMockProvider
            if (!isAdmin() && !simulated && isSuspiciousJump()) {
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            // Armar el reporte: se guarda la ubicación GPS actual y el
            // widget muestra la leyenda «LISTO PARA SYNC». El semáforo se
            // crea al presionar SYNC VERDE cuando cambie a verde.
            val armed = pendingNewLightTracker.arm(
                location.latitude, location.longitude, location.accuracy,
                System.currentTimeMillis(),
                simulated = simulated
            )
            if (!armed) return@launch
            readyToSync = true
            scheduleReadyTimeout(pendingNewLightTracker.current)
        }
    }

    /**
     * El conductor presionó «¿Ahí hay algo?»: pregunta (o recupera la
     * pregunta vigente) en el semáforo cercano y abre el panel de
     * mensajería. Solo DETENIDO en un semáforo verificado a ≤ 150 m —
     * nunca manejando (la app no fomenta textear al volante).
     */
    private fun onAskPressed() {
        vibrateClick()
        if (isTestMode) {
            showServiceToast(R.string.test_mode_no_save)
            return
        }
        if (loginRequired()) {
            promptLogin()
            return
        }
        scope.launch {
            val light = nearbyLight
            if (light == null) {
                showServiceToast(R.string.no_light_nearby)
                return@launch
            }
            if (!movementDetector.isStopped) {
                showServiceToast(R.string.chat_only_stopped)
                return@launch
            }
            val uid = currentUserId()
            if (uid == null) {
                promptLogin()
                return@launch
            }
            val nickname = currentNickname()
            val chat = withContext(Dispatchers.IO) {
                val repo = RepositoryProvider.lightMessages
                val question = runCatching { repo.ask(light.id, uid, nickname) }.getOrNull()
                    ?: return@withContext null
                repo.activeChat(light.id) ?: LightChat(question)
            } ?: return@launch
            lightChat = chat
            chatOpen = true
            ticksSinceChatRefresh = 0
            withContext(Dispatchers.Main) { updateOverlaySize(widgetMode) }
        }
    }

    /** El conductor eligió una respuesta predefinida en el panel. */
    private fun onAnswerPressed(option: AnswerOption) {
        vibrateClick()
        if (isTestMode) {
            showServiceToast(R.string.test_mode_no_save)
            return
        }
        if (loginRequired()) {
            promptLogin()
            return
        }
        scope.launch {
            val chat = lightChat ?: return@launch
            val uid = currentUserId()
            if (uid == null) {
                promptLogin()
                return@launch
            }
            val updated = withContext(Dispatchers.IO) {
                val repo = RepositoryProvider.lightMessages
                repo.answer(chat.question.id, uid, option)
                repo.activeChat(chat.question.lightId)
            }
            lightChat = updated ?: lightChat
        }
    }

    /** Cierra el panel de mensajería y restaura el tamaño del widget. */
    private fun onCloseChat() {
        chatOpen = false
        lightChat = null
        updateOverlaySize(widgetMode)
    }

    /**
     * Apodo visible para la mensajería: el nombre de la cuenta de
     * Google si hay sesión; si no, «Conductor». Nunca se muestra
     * nombre real ni correo en la mensajería (solo apodo).
     */
    private fun currentNickname(): String {
        val name = AuthManager.cachedDisplayName()
        return if (name.isNullOrBlank()) LightChatRules.DEFAULT_NICKNAME else name
    }

    /**
     * Refresca el chat abierto (respuestas de otros conductores) y lo
     * cierra si la pregunta expiró o el semáforo cambió. Lo llama el
     * ticker cada ~10 s mientras el panel está abierto.
     */
    private suspend fun refreshChatIfOpen() {
        if (!chatOpen) return
        val chat = lightChat ?: return
        val light = nearbyLight
        if (light == null || light.id != chat.question.lightId) {
            onCloseChat()
            return
        }
        val updated = withContext(Dispatchers.IO) {
            RepositoryProvider.lightMessages.activeChat(light.id)
        }
        if (updated == null) {
            // La pregunta expiró: cerrar el panel.
            onCloseChat()
        } else {
            lightChat = updated
        }
    }

    /**
     * Cancela el reporte armado (sin crear el semáforo). Si [showToast],
     * avisa al conductor; al ocultar el widget se cancela en silencio.
     */
    private fun cancelPendingNewLight(showToast: Boolean) {
        pendingNewLightTracker.cancel()
        readyToSync = false
        readyTimeoutJob?.cancel()
        readyTimeoutJob = null
        if (showToast) showServiceToast(R.string.new_light_cancelled)
    }

    /**
     * Si el conductor no presiona SYNC VERDE en [READY_TIMEOUT], el
     * reporte armado se cancela solo (no se crea ningún semáforo).
     */
    private fun scheduleReadyTimeout(armed: PendingNewLight?) {
        readyTimeoutJob?.cancel()
        readyTimeoutJob = scope.launch {
            delay(PendingNewLightTracker.DEFAULT_TIMEOUT_MILLIS)
            if (armed != null && pendingNewLightTracker.current == armed) {
                cancelPendingNewLight(showToast = true)
                showServiceToast(R.string.ready_sync_timeout)
            }
        }
    }

    /**
     * El conductor presionó SYNC VERDE con un semáforo nuevo armado:
     * crea el semáforo en la ubicación guardada y registra el sync de
     * verde en este instante (el momento del cambio a verde).
     */
    private fun onPendingSyncVerdePressed(pending: PendingNewLight) {
        completePendingNewLight(
            pending, System.currentTimeMillis(), ReportSource.MANUAL_SYNC
        )
    }

    /**
     * Completa el semáforo nuevo armado: crea el semáforo en la ubicación
     * guardada y registra el sync de verde en [greenAtMillis] con la
     * fuente [source]. Lo comparten el toque manual de SYNC VERDE
     * (verde = ahora, MANUAL_SYNC) y la detección pasiva por movimiento
     * GPS (verde = instante del arranque, PASSIVE).
     */
    private fun completePendingNewLight(
        pending: PendingNewLight,
        greenAtMillis: Long,
        source: ReportSource
    ) {
        scope.launch {
            val uid = currentUserId()
            if (uid == null) {
                cancelPendingNewLight(showToast = false)
                promptLogin()
                return@launch
            }
            if (!isAdmin() && !pending.simulated && isSuspiciousJump()) {
                cancelPendingNewLight(showToast = false)
                showServiceToast(R.string.report_rejected)
                return@launch
            }
            val outcome = withContext(Dispatchers.IO) {
                val repo = RepositoryProvider.repository
                val result = repo.reportNewLightAt(
                    pending.latitude, pending.longitude, uid, pending.accuracyMeters,
                    reportedAtMillis = greenAtMillis,
                    source = source,
                    simulated = pending.simulated,
                    // El ADMIN no tiene tope diario (Alan, 2026-11-29).
                    bypassDailyCap = isAdmin()
                )
                if ((result.status == NewLightStatus.CREATED ||
                        result.status == NewLightStatus.CONFIRMED_EXISTING) &&
                    result.light != null &&
                    !pending.simulated
                ) {
                    repo.recordContribution(
                        uid, InMemoryTimingRepository.currentMonth(), result.light.id
                    )
                }
                result
            }
            cancelPendingNewLight(showToast = false)
            when (outcome.status) {
                NewLightStatus.CREATED -> {
                    // El aporte puede haber completado la cuota Colaborador.
                    refreshWidgetMode()
                    ledState = LedState.GREEN
                    showCountdown = false
                    showServiceToast(R.string.light_added)
                }
                NewLightStatus.CONFIRMED_EXISTING -> {
                    refreshWidgetMode()
                    ledState = LedState.GREEN
                    showCountdown = false
                    showServiceToast(R.string.light_confirmed)
                }
                NewLightStatus.ALREADY_REPORTED ->
                    showServiceToast(R.string.already_reported)
                NewLightStatus.DAILY_CAP_REACHED ->
                    showServiceToast(R.string.daily_cap_reached)
            }
        }
    }

    /**
     * Detección pasiva: el coche arrancó. Solo cuenta como reporte de verde
     * si el arranque cae dentro de la ventana de verde estimado ± 15 s
     * (si no, fue vuelta en rojo, verde desde antes, etc.). Un reporte
     * pasivo por semáforo cada 60 s como máximo. Los reportes pasivos NO
     * cuentan para la cuota Colaborador: el programa premia la contribución
     * activa (ver SPEC.md §9).
     */
    private fun onVehicleStarted(startedAtMillis: Long) {
        // En modo prueba la detección pasiva no reporta: el coche está
        // parado en el sillón, no en un semáforo. Con ubicación de
        // prueba activa tampoco: el arranque real no corresponde al
        // punto simulado.
        if (isTestMode || testLocationActive) return
        // Detección pasiva para semáforo nuevo armado: el conductor armó
        // el reporte detenido en rojo y el arranque GPS marca el verde.
        // El timestamp del sync es el instante del arranque (fuente
        // PASSIVE); la contribución cuenta porque el usuario identificó
        // el semáforo activamente al armarlo. Tiene prioridad sobre el
        // reporte pasivo de semáforos verificados: el arranque fue en
        // este semáforo sin mapear, no en el verificado cercano.
        val pending = pendingNewLightTracker.current
        if (pending != null &&
            pendingNewLightTracker.shouldAutoCreateOnMovement(startedAtMillis)
        ) {
            completePendingNewLight(pending, startedAtMillis, ReportSource.PASSIVE)
            return
        }
        scope.launch(Dispatchers.IO) {
            val light = nearestLight ?: return@launch
            if (light.status != LightStatus.VERIFIED) return@launch
            val last = lastPassiveReport
            if (last != null && last.first == light.id &&
                startedAtMillis - last.second < 60_000L
            ) return@launch
            val now = System.currentTimeMillis()
            val timing = RepositoryProvider.repository.timingFor(
                light.id,
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                InMemoryTimingRepository.currentDayType()
            ) ?: return@launch
            val seconds = TimingAggregator.secondsUntilGreen(timing, now) ?: return@launch
            val estimatedGreenAt = now + seconds * 1000L
            if (!MovementDetector.isWithinGreenWindow(startedAtMillis, estimatedGreenAt)) {
                return@launch
            }
            val accepted = RepositoryProvider.repository.submitReport(
                TimingReport(
                    lightId = light.id,
                    reportedAtMillis = startedAtMillis,
                    hourSlot = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                    dayType = InMemoryTimingRepository.currentDayType(),
                    source = ReportSource.PASSIVE,
                    gpsAccuracyMeters = lastLocation?.accuracy ?: 50f,
                    latitude = lastLocation?.latitude,
                    longitude = lastLocation?.longitude,
                    // Anónimo sin login (null): RLS lo acepta y alimenta
                    // la agregación sin acreditar cuota.
                    userId = currentUserId()
                )
            )
            if (accepted) lastPassiveReport = light.id to startedAtMillis
        }
    }

    private fun vibrateAlert() {
        val enabled = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(PREF_VIBRATION, true)
        if (!enabled) return
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(150)
        }
    }

    /**
     * Vibración corta de «clic»: el usuario debe SENTIR que presionó el
     * botón (pedido de Alan 2026-11-29: los botones se sentían
     * transparentes y sin respuesta). Respeta la preferencia de vibración.
     */
    private fun vibrateClick() {
        val enabled = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(PREF_VIBRATION, true)
        if (!enabled) return
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(40, 180))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(40)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.widget_running),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.widget_running))
            .setContentText(
                getString(
                    if (nearbyLight != null) R.string.widget_near_light
                    else R.string.widget_searching
                )
            )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pending)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(testModePrefsListener)
        stopWidget()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        tickerJob?.cancel()
        scope.cancel()
    }
}
