package lu.swift.launcher

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Le bouton Accueil de l'autoradio ouvre directement l'accueil d'origine, sans passer par l'accueil choisi dans Android.
 * Cette garde regarde quelle appli vient de passer devant : si c'est un autre accueil, Swift Launcher reprend la place.
 *
 * Il faut deux autorisations : « Afficher par-dessus les autres applis » (pour revenir devant) et
 * « Accès aux données d'utilisation » (pour savoir qui est devant). Ni l'une ni l'autre n'est bloquée par Play Protect.
 */
object HomeGuard {

    private const val USAGE_OP = "android:get_usage_stats"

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
            } else {
                app.stopService(Intent(app, GuardService::class.java))
            }
        } catch (e: Throwable) {
        }
    }

    /** On rouvre volontairement l'ancien accueil : la garde se tait un moment pour ne pas le refermer. */
    fun pauseFor(ctx: Context, ms: Long) {
        Prefs(ctx).guardPause = System.currentTimeMillis() + ms
    }

    /** L'utilisateur est revenu dans Swift Launcher : la garde reprend. */
    fun resume(ctx: Context) {
        Prefs(ctx).guardPause = 0L
    }

    fun usageSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
}

/** Service au premier plan qui surveille, toutes les demi-secondes, quelle appli vient de passer devant. */
class GuardService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastQuery = 0L
    private var fg: String? = null
    private var fgTime = 0L
    private var handled = 0L
    private var homes: Set<String> = emptySet()
    private var homesAt = 0L
    private val yanks = ArrayDeque<Long>()
    private var stopped = false

    private val tick = object : Runnable {
        override fun run() {
            if (stopped) return
            try {
                poll()
            } catch (e: Throwable) {
            }
            if (!stopped) handler.postDelayed(this, 500L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        stopped = true
        handler.removeCallbacks(tick)
        super.onDestroy()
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
            val all = pm.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toMutableSet()
            all.remove(packageName)
            all.remove("android")
            all.remove("com.android.settings")
            all.remove("com.android.systemui")
            @Suppress("DEPRECATION")
            pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName?.let { all.remove(it) }
            all
        } catch (e: Throwable) {
            emptySet()
        }
        return homes
    }

    @Suppress("DEPRECATION")
    private fun poll() {
        val app = applicationContext
        val prefs = Prefs(app)
        if (!HomeGuard.ready(app)) {
            stopped = true
            stopSelf()
            return
        }
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val now = System.currentTimeMillis()
        val from = if (lastQuery == 0L) now - 15_000L else lastQuery - 1_500L
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.timeStamp >= fgTime) {
                fg = e.packageName
                fgTime = e.timeStamp
            }
        }
        lastQuery = now

        val pkg = fg ?: return
        if (pkg == packageName || fgTime <= handled) return
        if (pkg !in otherHomes(now)) return
        handled = fgTime

        if (now < prefs.guardPause) return

        // Si l'autre accueil se relance sans cesse, on cesse de lutter dix minutes.
        yanks.addLast(now)
        while (yanks.isNotEmpty() && now - yanks.first() > 60_000L) yanks.removeFirst()
        if (yanks.size > 6) {
            prefs.guardPause = now + 10 * 60_000L
            yanks.clear()
            return
        }
        AutoStart.bringToFront(app)
    }
}
