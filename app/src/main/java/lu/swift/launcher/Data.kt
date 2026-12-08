package lu.swift.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt

/** Une application lançable, avec son icône d'origine. */
class AppEntry(
    val key: String,
    val label: String,
    val icon: ImageBitmap,
    val component: ComponentName,
)

object Apps {
    fun load(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = pm.queryIntentActivities(intent, 0)
        return list
            .filter { it.activityInfo.packageName != ctx.packageName }
            .mapNotNull { ri ->
                // Une appli dont l'icône ou le nom pose problème est ignorée au lieu de tout faire planter.
                try {
                    val cn = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                    AppEntry(
                        key = cn.flattenToString(),
                        label = ri.loadLabel(pm).toString(),
                        icon = ri.loadIcon(pm).toBitmap(136, 136).asImageBitmap(),
                        component = cn,
                    )
                } catch (e: Throwable) {
                    null
                }
            }
            .sortedBy { it.label.lowercase() }
    }

    /** Applique l'ordre enregistré ; les applis nouvelles s'ajoutent à la fin, les retirées disparaissent. */
    fun arrange(all: List<AppEntry>, order: List<String>, hidden: Set<String>): List<AppEntry> {
        val byKey = all.associateBy { it.key }
        val ordered = order.mapNotNull { byKey[it] }.filter { it.key !in hidden }
        val seen = ordered.map { it.key }.toSet()
        val rest = all.filter { it.key !in seen && it.key !in hidden }
        return ordered + rest
    }
}

/** Réglages enregistrés sur l'autoradio. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var theme: String
        get() = sp.getString("theme", "auto") ?: "auto"
        set(v) { sp.edit().putString("theme", v).apply() }

    var glowOn: Boolean
        get() = sp.getBoolean("glowOn", true)
        set(v) { sp.edit().putBoolean("glowOn", v).apply() }

    var glowColor: Int
        get() = sp.getInt("glowColor", 0xFF3DA5FF.toInt())
        set(v) { sp.edit().putInt("glowColor", v).apply() }

    var glowLevel: Int
        get() = sp.getInt("glowLevel", 70)
        set(v) { sp.edit().putInt("glowLevel", v).apply() }

    var brightness: Int
        get() = sp.getInt("brightness", 70)
        set(v) { sp.edit().putInt("brightness", v).apply() }

    var askedWriteSettings: Boolean
        get() = sp.getBoolean("askedWrite", false)
        set(v) { sp.edit().putBoolean("askedWrite", v).apply() }

    /** Remise devant au démarrage de l'autoradio (nécessite l'autorisation « Afficher par-dessus les autres applis »). */
    var autoStart: Boolean
        get() = sp.getBoolean("autoStart", true)
        set(v) { sp.edit().putBoolean("autoStart", v).apply() }

    /** Dernier démarrage de l'autoradio vu par l'appli (millisecondes), 0 si jamais. */
    var lastBoot: Long
        get() = sp.getLong("lastBoot", 0L)
        set(v) { sp.edit().putLong("lastBoot", v).apply() }

    /** La garde remet Swift Launcher devant quand l'accueil d'origine passe devant (bouton Accueil de l'autoradio). */
    var guard: Boolean
        get() = sp.getBoolean("guard", true)
        set(v) { sp.edit().putBoolean("guard", v).apply() }

    /** Jusqu'à quand la garde se tait (millisecondes), 0 si elle n'est pas en pause. */
    var guardPause: Long
        get() = sp.getLong("guardPause", 0L)
        set(v) { sp.edit().putLong("guardPause", v).apply() }

    /** Dernier événement de la garde (« retour 17:35 », « boucle 17:35 »...), pour comprendre ce qu'elle a fait. */
    var guardNote: String
        get() = sp.getString("guardNote", "") ?: ""
        set(v) { sp.edit().putString("guardNote", v).apply() }

    var order: List<String>
        get() = (sp.getString("order", "") ?: "").split("\n").filter { it.isNotEmpty() }
        set(v) { sp.edit().putString("order", v.joinToString("\n")).apply() }

    var hidden: Set<String>
        get() = (sp.getStringSet("hidden", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("hidden", v).apply() }

    /** Raccourcis de la barre de gauche, dans l'ordre : « sys:carlink », « sys:settings » ou le nom d'une appli. */
    var bar: List<String>
        get() = sp.getString("bar", null)?.split("\n")?.filter { it.isNotEmpty() } ?: DefaultBar
        set(v) { sp.edit().putString("bar", v.joinToString("\n")).apply() }

    /** Appli de musique choisie pour la carte de l'accueil (son identifiant), vide si aucune. */
    var musicApp: String
        get() = sp.getString("musicApp", "") ?: ""
        set(v) { sp.edit().putString("musicApp", v).apply() }

    /** Trajets affichés en miles plutôt qu'en kilomètres. */
    var miles: Boolean
        get() = sp.getBoolean("miles", false)
        set(v) { sp.edit().putBoolean("miles", v).apply() }

    /** Le total des trajets compte aussi ce que l'accueil d'origine avait déjà enregistré. */
    var tripBaseOn: Boolean
        get() = sp.getBoolean("tripBaseOn", true)
        set(v) { sp.edit().putBoolean("tripBaseOn", v).apply() }

    companion object {
        val DefaultBar = listOf("sys:carlink", "sys:settings")
    }
}

/** Vitesse en km/h d'après le GPS. */
class SpeedWatcher(private val ctx: Context) {
    var kmh by mutableIntStateOf(0)
        private set

    // Certains autoradios n'ont pas de service de localisation : on s'en passe plutôt que de planter.
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private var running = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val v = if (location.hasSpeed()) (location.speed * 3.6f).roundToInt() else 0
            kmh = if (v < 2) 0 else v
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val manager = lm ?: return
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
            running = true
        } catch (e: Exception) {
            running = false
        }
    }

    fun stop() {
        if (!running) return
        try { lm?.removeUpdates(listener) } catch (e: Exception) {}
        running = false
    }
}

/** État de la musique, gardé tant que le processus vit : l'écran peut être recréé sans perdre le titre. */
object MediaState {
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var playing by mutableStateOf(false)

    /** Dernière annonce d'une appli de musique (horloge système), pour ne pas la contredire tout de suite. */
    @Volatile
    var announced = 0L
}

/**
 * Musique sans « accès aux notifications » (Google Play Protect bloque l'installation des applis qui le demandent).
 *
 * - Les boutons envoient les touches multimédia d'Android à l'appli qui joue, sans aucune autorisation.
 * - « En lecture » vient de l'état audio du système.
 * - Le titre et l'artiste viennent des annonces que certaines applis diffusent (Spotify après avoir activé
 *   « État de l'appareil » dans ses réglages, et la plupart des lecteurs de fichiers musicaux).
 */
class MediaWatcher(private val ctx: Context, private val prefs: Prefs) {

    /** Appli de musique choisie (identifiant d'appli), vide si aucune. */
    var appKey by mutableStateOf(prefs.musicApp)
        private set

    val title: String get() = MediaState.title
    val artist: String get() = MediaState.artist
    val playing: Boolean get() = MediaState.playing

    private val main = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            try {
                val action = i.action ?: return
                val track = i.getStringExtra("track") ?: i.getStringExtra("title")
                val changed = action.endsWith("metachanged") || action.endsWith("metadatachanged")
                if (changed && !track.isNullOrBlank()) {
                    MediaState.title = track
                    MediaState.artist = i.getStringExtra("artist") ?: ""
                }
                if (i.hasExtra("playing")) {
                    MediaState.playing = i.getBooleanExtra("playing", false)
                    MediaState.announced = SystemClock.elapsedRealtime()
                } else if (changed) {
                    MediaState.playing = true
                    MediaState.announced = SystemClock.elapsedRealtime()
                } else if (action.endsWith("playbackcomplete")) {
                    MediaState.playing = false
                    MediaState.announced = SystemClock.elapsedRealtime()
                }
            } catch (e: Throwable) {
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            try {
                if (SystemClock.elapsedRealtime() - MediaState.announced > 2500L) {
                    MediaState.playing = audio?.isMusicActive == true
                }
            } catch (e: Throwable) {
            }
            main.postDelayed(this, 1000L)
        }
    }

    fun start() {
        if (!registered) {
            try {
                val filter = IntentFilter()
                Actions.forEach { filter.addAction(it) }
                ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                registered = true
            } catch (e: Throwable) {
            }
        }
        main.removeCallbacks(poll)
        main.post(poll)
    }

    fun stop() {
        main.removeCallbacks(poll)
        if (registered) {
            try { ctx.unregisterReceiver(receiver) } catch (e: Throwable) {}
            registered = false
        }
    }

    fun choose(key: String) {
        appKey = key
        prefs.musicApp = key
    }

    fun playPause() {
        val wasPlaying = MediaState.playing
        send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        MediaState.playing = !wasPlaying
        MediaState.announced = SystemClock.elapsedRealtime()
        if (!wasPlaying) {
            // Si rien ne joue au bout de deux secondes, on s'adresse directement à l'appli choisie.
            main.postDelayed({
                try {
                    if (audio?.isMusicActive != true) sendToApp(KeyEvent.KEYCODE_MEDIA_PLAY)
                } catch (e: Throwable) {
                }
            }, 2000L)
        }
    }

    fun previous() = send(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    fun next() = send(KeyEvent.KEYCODE_MEDIA_NEXT)

    private fun events(code: Int): List<KeyEvent> {
        val t = SystemClock.uptimeMillis()
        return listOf(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0), KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun send(code: Int) {
        try {
            val am = audio ?: return
            events(code).forEach { am.dispatchMediaKeyEvent(it) }
        } catch (e: Throwable) {
        }
    }

    private fun sendToApp(code: Int) {
        try {
            val pkg = ComponentName.unflattenFromString(appKey)?.packageName ?: return
            events(code).forEach {
                ctx.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg).putExtra(Intent.EXTRA_KEY_EVENT, it))
            }
        } catch (e: Throwable) {
        }
    }

    companion object {
        /** Annonces de titre et d'état diffusées par les lecteurs les plus courants. */
        val Actions = listOf(
            "com.spotify.music.metadatachanged",
            "com.spotify.music.playbackstatechanged",
            "com.android.music.metachanged",
            "com.android.music.playstatechanged",
            "com.android.music.playbackcomplete",
            "com.htc.music.metachanged",
            "com.miui.player.metachanged",
            "com.sec.android.app.music.metachanged",
            "com.amazon.mp3.metachanged",
            "com.andrew.apollo.metachanged",
            "com.real.IMP.metachanged",
        )
    }
}
