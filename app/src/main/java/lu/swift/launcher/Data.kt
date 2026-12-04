package lu.swift.launcher

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationManagerCompat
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
            .map { ri ->
                val cn = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                AppEntry(
                    key = cn.flattenToString(),
                    label = ri.loadLabel(pm).toString(),
                    icon = ri.loadIcon(pm).toBitmap(136, 136).asImageBitmap(),
                    component = cn,
                )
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

    var order: List<String>
        get() = (sp.getString("order", "") ?: "").split("\n").filter { it.isNotEmpty() }
        set(v) { sp.edit().putString("order", v.joinToString("\n")).apply() }

    var hidden: Set<String>
        get() = (sp.getStringSet("hidden", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("hidden", v).apply() }
}

/** Vitesse en km/h d'après le GPS. */
class SpeedWatcher(private val ctx: Context) {
    var kmh by mutableIntStateOf(0)
        private set

    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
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
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener)
            running = true
        } catch (e: Exception) {
            running = false
        }
    }

    fun stop() {
        if (!running) return
        try { lm.removeUpdates(listener) } catch (e: Exception) {}
        running = false
    }
}

/** Lit la musique en cours (titre, artiste, pochette) et envoie les commandes. */
class MediaWatcher(private val ctx: Context) {
    var access by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var art by mutableStateOf<ImageBitmap?>(null)
        private set
    var playing by mutableStateOf(false)
        private set

    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listenerCn = ComponentName(ctx, MediaListenerService::class.java)
    private var controller: MediaController? = null
    private var started = false

    private val controllerCb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { readMeta(metadata) }
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            playing = state?.state == PlaybackState.STATE_PLAYING
        }
        override fun onSessionDestroyed() { refresh() }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> select(list) }

    private fun refresh() {
        try { select(msm.getActiveSessions(listenerCn)) } catch (e: Exception) { access = false }
    }

    private fun select(list: List<MediaController>?) {
        val best = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        if (best != null && controller != null && best.sessionToken == controller?.sessionToken) {
            readMeta(best.metadata)
            playing = best.playbackState?.state == PlaybackState.STATE_PLAYING
            return
        }
        controller?.unregisterCallback(controllerCb)
        controller = best
        if (best != null) {
            best.registerCallback(controllerCb)
            readMeta(best.metadata)
            playing = best.playbackState?.state == PlaybackState.STATE_PLAYING
        } else {
            title = ""
            artist = ""
            art = null
            playing = false
        }
    }

    private fun readMeta(m: MediaMetadata?) {
        title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val bmp = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        art = bmp?.asImageBitmap()
    }

    fun start() {
        access = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        if (!access) return
        try {
            if (!started) {
                msm.addOnActiveSessionsChangedListener(sessionsListener, listenerCn)
                started = true
            }
            select(msm.getActiveSessions(listenerCn))
        } catch (e: SecurityException) {
            access = false
        }
    }

    fun stop() {
        if (started) {
            try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) {}
            started = false
        }
        controller?.unregisterCallback(controllerCb)
        controller = null
    }

    fun playPause() {
        val c = controller ?: return
        if (playing) c.transportControls.pause() else c.transportControls.play()
    }

    fun previous() { controller?.transportControls?.skipToPrevious() }

    fun next() { controller?.transportControls?.skipToNext() }
}
