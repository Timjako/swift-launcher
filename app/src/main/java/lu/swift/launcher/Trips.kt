package lu.swift.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/** Ce que l'accueil d'origine avait déjà compté avant Swift Launcher (relevé sur son écran « Itinéraire total »). */
object TripBase {
    const val METERS = 476_400.0
    const val MS = (14 * 60 + 48) * 60_000L
    const val COUNT = 37
    const val UP = 10_247
    const val DOWN = 10_026
}

/** Fichiers des trajets : un index (les résumés) et un fichier de points par trajet. Tout reste sur l'autoradio. */
class TripStore(ctx: Context) : TripSink {
    private val dir = File(ctx.filesDir, "trips").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val io = Executors.newSingleThreadExecutor()
    private val items = LinkedHashMap<Long, TripInfo>()
    private val main = Handler(Looper.getMainLooper())

    /** Appelé (sur l'écran principal) quand l'index a changé. */
    var onChanged: () -> Unit = {}

    init {
        try {
            if (indexFile.exists()) {
                val arr = JSONArray(indexFile.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val t = TripInfo(
                        id = o.getLong("id"),
                        end = o.getLong("end"),
                        meters = o.getDouble("m"),
                        moveMs = o.getLong("mv"),
                        maxKmh = o.getDouble("max").toFloat(),
                        up = o.getInt("up"),
                        down = o.getInt("down"),
                        open = o.optBoolean("open", false),
                    )
                    items[t.id] = t
                }
            }
        } catch (e: Throwable) {
            // Un index illisible ne doit pas empêcher d'enregistrer les trajets suivants.
        }
    }

    @Synchronized
    fun all(): List<TripInfo> = items.values.sortedByDescending { it.id }

    override fun save(info: TripInfo, pts: List<Pt>) {
        synchronized(this) { items[info.id] = info }
        io.execute {
            writePoints(info.id, pts)
            writeIndex()
            notifyChanged()
        }
    }

    override fun drop(id: Long) {
        synchronized(this) { items.remove(id) }
        io.execute {
            try { File(dir, "$id.json").delete() } catch (e: Throwable) {}
            writeIndex()
            notifyChanged()
        }
    }

    fun remove(id: Long) = drop(id)

    /** Efface les trajets terminés ; celui qui est en cours est gardé. */
    fun clearClosed() {
        val ids = synchronized(this) { items.values.filter { !it.open }.map { it.id } }
        synchronized(this) { ids.forEach { items.remove(it) } }
        io.execute {
            ids.forEach { try { File(dir, "$it.json").delete() } catch (e: Throwable) {} }
            writeIndex()
            notifyChanged()
        }
    }

    fun points(id: Long): List<Pt> = try {
        val f = File(dir, "$id.json")
        if (!f.exists()) {
            emptyList()
        } else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map {
                val a = arr.getJSONArray(it)
                Pt(a.getDouble(0), a.getDouble(1), a.getInt(2), a.getInt(3), a.getInt(4))
            }
        }
    } catch (e: Throwable) {
        emptyList()
    }

    private fun writePoints(id: Long, pts: List<Pt>) {
        try {
            val arr = JSONArray()
            for (p in pts) {
                arr.put(JSONArray().put(p.lat).put(p.lon).put(p.sec).put(p.kmh).put(p.alt))
            }
            writeAtomic(File(dir, "$id.json"), arr.toString())
        } catch (e: Throwable) {
        }
    }

    private fun writeIndex() {
        try {
            val snapshot = synchronized(this) { items.values.toList() }
            val arr = JSONArray()
            for (t in snapshot) {
                arr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("end", t.end)
                        .put("m", t.meters)
                        .put("mv", t.moveMs)
                        .put("max", t.maxKmh.toDouble())
                        .put("up", t.up)
                        .put("down", t.down)
                        .put("open", t.open),
                )
            }
            writeAtomic(indexFile, arr.toString())
        } catch (e: Throwable) {
        }
    }

    /** On écrit à côté puis on remplace : une coupure de courant ne laisse jamais un fichier à moitié écrit. */
    private fun writeAtomic(target: File, text: String) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun notifyChanged() {
        main.post { onChanged() }
    }
}

/** Les trajets pour l'écran : liste terminée, trajet en cours, et le lien avec le service GPS. */
object Trips {

    /** Trajets terminés, du plus récent au plus ancien. */
    var list by mutableStateOf<List<TripInfo>>(emptyList())
        private set

    /** Trajet en cours, ou null. */
    var live by mutableStateOf<TripInfo?>(null)
        private set

    private var store: TripStore? = null
    private var engine: TripEngine? = null
    private val main = Handler(Looper.getMainLooper())

    @Synchronized
    fun init(ctx: Context) {
        if (engine != null) return
        val app = ctx.applicationContext
        val s = TripStore(app)
        store = s
        s.onChanged = { refresh() }
        val e = TripEngine(
            sink = s,
            onChange = { info -> main.post { live = info } },
        )
        engine = e
        // Les trajets restés ouverts (l'autoradio s'est éteint ou l'appli a été arrêtée) : le plus récent reprend s'il est
        // assez frais, les autres sont terminés.
        val open = s.all().filter { it.open }.sortedBy { it.id }
        val now = System.currentTimeMillis()
        open.forEachIndexed { i, t ->
            val pts = s.points(t.id)
            if (i == open.lastIndex) {
                e.resume(t, pts, now)
            } else if (t.meters < 100.0) {
                s.drop(t.id)
            } else {
                s.save(t.copy(open = false), pts)
            }
        }
        refresh()
    }

    private fun refresh() {
        val s = store ?: return
        list = s.all().filter { !it.open }
    }

    /** Une position du GPS. */
    fun onLocation(l: Location) {
        val e = engine ?: return
        val ageMs = max(0L, (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L)
        e.onFix(
            Fix(
                lat = l.latitude,
                lon = l.longitude,
                timeMs = System.currentTimeMillis() - ageMs,
                speedMps = if (l.hasSpeed()) l.speed else -1f,
                accuracy = if (l.hasAccuracy()) l.accuracy else 0f,
                alt = if (l.hasAltitude()) l.altitude else Double.NaN,
            ),
        )
    }

    fun tick() {
        engine?.tick(System.currentTimeMillis())
    }

    fun points(id: Long): List<Pt> = store?.points(id) ?: emptyList()

    fun livePoints(): List<Pt> = engine?.livePoints() ?: emptyList()

    fun delete(id: Long) {
        store?.remove(id)
    }

    fun clear() {
        store?.clearClosed()
    }

    /** Démarre le service d'enregistrement s'il manque, si la position est autorisée. */
    fun ensureService(ctx: Context) {
        val app = ctx.applicationContext
        try {
            init(app)
            val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) ContextCompat.startForegroundService(app, Intent(app, TripService::class.java))
        } catch (e: Throwable) {
        }
    }
}

/**
 * Service au premier plan qui écoute le GPS pour enregistrer les trajets, même quand Swift Launcher n'est pas devant
 * (navigation, CarPlay...). Il ne sert qu'à ça et ne fait aucun réseau.
 */
class TripService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var lm: LocationManager? = null
    private var listening = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            try {
                Trips.onLocation(location)
            } catch (e: Throwable) {
            }
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val idle = object : Runnable {
        override fun run() {
            try {
                Trips.tick()
            } catch (e: Throwable) {
            }
            main.postDelayed(this, 30_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        try { Trips.init(this) } catch (e: Throwable) {}
        startListening()
        main.postDelayed(idle, 30_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        startListening()
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (listening) {
            try { lm?.removeUpdates(listener) } catch (e: Throwable) {}
            listening = false
        }
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startListening() {
        if (listening) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            lm = manager
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            listening = true
        } catch (e: Throwable) {
            listening = false
        }
    }

    private fun goForeground() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("trips", "Trajets", NotificationManager.IMPORTANCE_MIN),
            )
            val n = Notification.Builder(this, "trips")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Swift Launcher")
                .setContentText("Enregistre les trajets")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(8, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(8, n)
            }
        } catch (e: Throwable) {
            // Position pas autorisée ou démarrage refusé : le service s'arrête, l'écran le relancera.
            stopSelf()
        }
    }
}
