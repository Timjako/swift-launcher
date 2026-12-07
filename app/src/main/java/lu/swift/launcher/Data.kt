package lu.swift.launcher

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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

/**
 * Musique : désactivée pour l'instant.
 *
 * Lire le titre et la pochette demande l'accès aux notifications. Google Play Protect bloque
 * l'installation des applis qui déclarent cette autorisation quand elles viennent de Chrome.
 * La version qui gérait la musique est dans l'historique git (commit fefa3a2).
 */
class MediaWatcher {
    val access: Boolean = false
    val title: String = ""
    val artist: String = ""
    val art: ImageBitmap? = null
    val playing: Boolean = false

    fun start() {}
    fun stop() {}
    fun playPause() {}
    fun previous() {}
    fun next() {}
}
