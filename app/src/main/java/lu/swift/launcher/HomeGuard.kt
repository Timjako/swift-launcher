package lu.swift.launcher

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Le bouton Accueil de l'autoradio ouvre directement l'accueil d'origine, sans passer par l'accueil choisi dans Android.
 * Cette garde regarde quelle appli vient de passer devant : si c'est un autre accueil, Swift Launcher reprend la place.
 *
 * Il faut deux autorisations : « Afficher par-dessus les autres applis » (pour revenir devant) et
 * « Accès aux données d'utilisation » (pour savoir qui est devant). Ni l'une ni l'autre n'est bloquée par Play Protect.
 */
object HomeGuard {

    private const val USAGE_OP = "android:get_usage_stats"

    /** Pause sans heure de fin : elle dure jusqu'au prochain appui sur Home ou au retour dans Swift Launcher. */
    const val HOLD = Long.MAX_VALUE

    /**
     * Après l'ouverture de l'ancien accueil, ses propres affichages (il peut se relancer en démarrant) ne comptent pas
     * comme un appui sur Home : la garde n'écoute qu'après ce délai.
     */
    const val HOLD_GRACE_MS = 4_000L

    /** Dernier battement du service (le service et l'écran sont dans le même processus) : 0 s'il ne tourne pas. */
    @Volatile
    var beat = 0L

    /** Vrai tant que l'écran de Swift Launcher est devant : inutile de se remettre devant. */
    @Volatile
    var visible = false

    private var readyAt = 0L
    private var readyValue = false

    /** Comme ready(), mais ne questionne le système qu'une fois par seconde (la garde interroge très souvent). */
    fun readyCached(ctx: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - readyAt > 1_000L) {
            readyValue = ready(ctx)
            readyAt = now
        }
        return readyValue
    }

    private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

    /** Note ce que la garde vient de faire. */
    fun note(ctx: Context, what: String) {
        try {
            Prefs(ctx).guardNote = what + " " + hhmm(System.currentTimeMillis())
        } catch (e: Throwable) {
        }
    }

    /** Ligne d'état sous la tuile quand tout est autorisé. */
    fun status(ctx: Context): String {
        val now = System.currentTimeMillis()
        val p = Prefs(ctx)
        return when {
            now - beat > 4_000L -> "Service arrêté"
            p.guardPause == HOLD -> "Ancien accueil ouvert · Home pour revenir"
            now < p.guardPause -> "En pause jusqu'à " + hhmm(p.guardPause)
            p.guardNote.isEmpty() -> "Activé"
            else -> "Activé · " + p.guardNote
        }
    }

    /** Un réveil toutes les 20 secondes relance le service s'il a été arrêté par l'autoradio. */
    fun scheduleWatch(ctx: Context) {
        try {
            val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pending = PendingIntent.getBroadcast(
                ctx,
                11,
                Intent(ctx, GuardWatchReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 20_000L,
                pending,
            )
        } catch (e: Throwable) {
        }
    }

    fun usageAllowed(ctx: Context): Boolean = try {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(USAGE_OP, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(USAGE_OP, Process.myUid(), ctx.packageName)
        }
        if (mode == AppOpsManager.MODE_DEFAULT) {
            ctx.checkCallingOrSelfPermission("android.permission.PACKAGE_USAGE_STATS") ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    } catch (e: Throwable) {
        false
    }

    /** La garde peut tourner : interrupteur allumé et les deux autorisations données. */
    fun ready(ctx: Context): Boolean =
        Prefs(ctx).guard && usageAllowed(ctx) && AutoStart.allowed(ctx)

    /** Démarre ou arrête la garde selon les réglages. À appeler à l'ouverture, au démarrage et après un changement. */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        try {
            if (ready(app)) {
                ContextCompat.startForegroundService(app, Intent(app, GuardService::class.java))
                scheduleWatch(app)
            } else {
                app.stopService(Intent(app, GuardService::class.java))
            }
        } catch (e: Throwable) {
        }
    }

    /** Pause pour une durée fixe : seulement le mode de secours (une appli qui plante ne doit pas être remise devant). */
    fun pauseFor(ctx: Context, ms: Long) {
        Prefs(ctx).guardPause = System.currentTimeMillis() + ms
    }

    /**
     * On ouvre volontairement l'ancien accueil : la garde se tait, sans minuteur, jusqu'au prochain appui sur Home
     * (l'ancien accueil repasse devant, ou le système annonce la touche Accueil) ou jusqu'au retour dans Swift Launcher.
     * C'est la seule exception à « Swift Launcher reste devant ».
     */
    fun holdForOldHome(ctx: Context) {
        val p = Prefs(ctx)
        p.guardHoldAt = System.currentTimeMillis()
        p.guardPause = HOLD
    }

    /** L'utilisateur est revenu dans Swift Launcher : la garde reprend. */
    fun resume(ctx: Context) {
        Prefs(ctx).guardPause = 0L
    }

    fun usageSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
}

/**
 * Service au premier plan qui impose Swift Launcher devant les autres accueils.
 *
 * La règle n'est pas « réagir quand l'autre accueil arrive » (un retour manqué laisserait l'autre accueil en place
 * pour toujours) mais « tant que l'écran est allumé, que Swift Launcher n'est pas devant et que l'appli au premier plan
 * est un autre accueil, on réessaie » : toutes les 0,7 s, sans limite et sans minuteur.
 * Seules exceptions : l'ancien accueil ouvert exprès (pause jusqu'au retour dans Swift Launcher), l'écran des applis
 * récentes de l'accueil d'origine, et le mode de secours.
 */
class GuardService : Service() {

    private val thread = HandlerThread("swift-guard").apply { start() }
    private val handler = Handler(thread.looper)
    private var lastQuery = 0L
    private var fg: String? = null
    private var fgTime = 0L
    private var fgClass = ""
    private var homes: Set<String> = emptySet()
    private var homeActs: Set<String> = emptySet()
    private var homesAt = 0L
    private var nextTry = 0L
    private var lastNoteText = ""
    private var lastNoteAt = 0L
    private var anchor: View? = null
    private var stopped = false

    /** Le système annonce chaque appui sur la touche Accueil (raison « homekey ») quand il la traite lui-même. */
    private val homeKey = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_CLOSE_SYSTEM_DIALOGS) return
            if (intent.getStringExtra("reason") != "homekey") return
            handler.post { if (!stopped) holdReleased("touche Accueil") }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (stopped) return
            try {
                poll()
            } catch (e: Throwable) {
            }
            if (!stopped) handler.postDelayed(this, 150L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        addAnchor()
        try {
            @Suppress("DEPRECATION")
            ContextCompat.registerReceiver(
                this,
                homeKey,
                IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        } catch (e: Throwable) {
        }
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        addAnchor()
        return START_STICKY
    }

    override fun onDestroy() {
        stopped = true
        HomeGuard.beat = 0L
        try {
            unregisterReceiver(homeKey)
        } catch (e: Throwable) {
        }
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        try {
            anchor?.let { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) }
        } catch (e: Throwable) {
        }
        anchor = null
        super.onDestroy()
    }

    /**
     * Une fenêtre d'un pixel, invisible et intouchable, posée par-dessus tout : tant qu'elle existe, Android considère
     * que l'appli a une fenêtre visible, ce qui l'autorise à ouvrir un écran en arrière-plan et la protège mieux
     * contre l'arrêt par le système.
     */
    private fun addAnchor() {
        if (anchor != null || !AutoStart.allowed(this)) return
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val view = View(this)
            val lp = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            lp.gravity = Gravity.TOP or Gravity.START
            wm.addView(view, lp)
            anchor = view
        } catch (e: Throwable) {
        }
    }

    private fun goForeground() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("guard", "Accueil", NotificationManager.IMPORTANCE_MIN),
            )
            val n = Notification.Builder(this, "guard")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Swift Launcher")
                .setContentText("Reste devant l'accueil d'origine")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(7, n)
            }
        } catch (e: Throwable) {
        }
    }

    /** Les autres accueils installés, sauf les réglages d'Android (qui déclarent un accueil de secours). */
    private fun otherHomes(now: Long): Set<String> {
        if (now - homesAt < 15_000L && homes.isNotEmpty()) return homes
        homesAt = now
        homes = try {
            val pm = packageManager
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            @Suppress("DEPRECATION")
            val found = pm.queryIntentActivities(home, 0).map { it.activityInfo }
            val all = found.map { it.packageName }.toMutableSet()
            all.remove(packageName)
            all.remove("android")
            all.remove("com.android.settings")
            all.remove("com.android.systemui")
            @Suppress("DEPRECATION")
            pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName?.let { all.remove(it) }
            homeActs = found.filter { it.packageName in all }.map { it.packageName + "/" + it.name }.toSet()
            all
        } catch (e: Throwable) {
            emptySet()
        }
        return homes
    }

    /**
     * Un appui sur Home alors que l'ancien accueil a été ouvert exprès : la pause s'arrête et Swift Launcher revient.
     * Sans effet si la pause n'est pas celle de l'ancien accueil, ou si l'ancien accueil vient juste d'être ouvert.
     */
    private fun holdReleased(why: String) {
        val app = applicationContext
        val prefs = Prefs(app)
        val now = System.currentTimeMillis()
        if (prefs.guardPause != HomeGuard.HOLD) return
        if (now - prefs.guardHoldAt < HomeGuard.HOLD_GRACE_MS) return
        if (!HomeGuard.readyCached(app) || !screenOn()) return
        prefs.guardPause = 0L
        AutoStart.bringToFront(app)
        note(why, now)
    }

    /** Écrit une note, mais pas plus d'une fois toutes les 30 s pour le même texte (la garde tourne très vite). */
    private fun note(text: String, now: Long) {
        if (text == lastNoteText && now - lastNoteAt < 30_000L) return
        lastNoteText = text
        lastNoteAt = now
        HomeGuard.note(applicationContext, text)
    }

    private fun screenOn(): Boolean = try {
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    } catch (e: Throwable) {
        true
    }

    @Suppress("DEPRECATION")
    private fun poll() {
        val app = applicationContext
        val prefs = Prefs(app)
        val now = System.currentTimeMillis()
        HomeGuard.beat = now
        // Le service ne s'arrête jamais de lui-même : une autorisation qui disparaît un instant ne doit pas
        // le tuer, sinon rien ne le relancerait tant que Swift Launcher n'est pas devant. Seul l'écran l'arrête.
        if (!HomeGuard.readyCached(app)) return
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return

        // Si l'horloge de l'autoradio recule (mise à l'heure par le GPS), on repart de zéro.
        if (lastQuery > now) {
            lastQuery = 0L
            fgTime = 0L
        }
        val from = if (lastQuery == 0L) now - 10 * 60_000L else lastQuery - 1_500L
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        otherHomes(now)
        val holding = prefs.guardPause == HomeGuard.HOLD
        val holdFrom = prefs.guardHoldAt + HomeGuard.HOLD_GRACE_MS
        var homeBack = false
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.timeStamp >= fgTime) {
                fg = e.packageName
                fgTime = e.timeStamp
                fgClass = e.className ?: ""
                // L'ancien accueil repasse devant après avoir été quitté : c'est un appui sur Home.
                if (holding && e.timeStamp > holdFrom && (e.packageName + "/" + fgClass) in homeActs) homeBack = true
            }
        }
        lastQuery = now
        if (homeBack) holdReleased("retour de l'ancien accueil")

        val pkg = fg ?: return
        // Swift Launcher est devant (selon le système et selon lui-même) : rien à faire.
        if (pkg == packageName || HomeGuard.visible) return
        if (pkg !in otherHomes(now)) return
        // Un écran de type « applis récentes » rangé dans l'appli d'accueil d'origine n'est pas l'accueil : on le laisse.
        if (fgClass.contains("recent", ignoreCase = true)) return
        if (!screenOn()) return

        if (now < prefs.guardPause) {
            note("pause", now)
            return
        }
        if (now < nextTry) return
        // On réessaie toutes les 0,7 s, sans jamais renoncer.
        nextTry = now + 700L
        if (AutoStart.bringToFront(app)) {
            note("retour " + pkg.substringAfterLast('.'), now)
        } else {
            note("refus", now)
        }
    }
}

/** Réveil de vingt secondes : relance le service de garde s'il a disparu. */
class GuardWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            HomeGuard.sync(context)
            Trips.ensureService(context)
        } catch (e: Throwable) {
        }
    }
}
