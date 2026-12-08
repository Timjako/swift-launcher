package lu.swift.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings

/**
 * Sur certains autoradios, le système lance son propre accueil à chaque démarrage, même quand un autre
 * est choisi par défaut. Ici Swift Launcher se remet devant tout seul : tout de suite, puis 10 s et 30 s plus tard.
 *
 * Depuis Android 10, une appli ne peut pas ouvrir un écran en arrière-plan, sauf si l'utilisateur lui a donné
 * l'autorisation « Afficher par-dessus les autres applis ». C'est cette autorisation qui active la fonction.
 */
object AutoStart {

    fun allowed(ctx: Context): Boolean =
        try { Settings.canDrawOverlays(ctx) } catch (e: Throwable) { false }

    fun bringToFront(ctx: Context): Boolean {
        if (!allowed(ctx)) return false
        return try {
            ctx.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .setClassName(ctx.packageName, MainActivity::class.java.name)
                    .putExtra("guard", true)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION,
                    ),
            )
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun onBoot(ctx: Context) {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        prefs.lastBoot = System.currentTimeMillis()
        HomeGuard.resume(app)
        HomeGuard.sync(app)
        Trips.ensureService(app)
        if (!prefs.autoStart) return
        bringToFront(app)
        schedule(app, 10_000L, 1)
        schedule(app, 30_000L, 2)
    }

    private fun schedule(ctx: Context, delayMs: Long, code: Int) {
        try {
            val alarms = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pending = PendingIntent.getBroadcast(
                ctx,
                code,
                Intent(ctx, ComeBackReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pending,
            )
        } catch (e: Throwable) {
        }
    }
}

/** Démarrage de l'autoradio (y compris le démarrage rapide de certains modèles) ou mise à jour de l'appli. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                HomeGuard.sync(context)
                Trips.ensureService(context)
                if (Prefs(context).autoStart) AutoStart.bringToFront(context)
            } else {
                AutoStart.onBoot(context)
            }
        } catch (e: Throwable) {
        }
    }
}

/** Réveil programmé après le démarrage : remet Swift Launcher devant si un autre accueil est repassé dessus. */
class ComeBackReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (Prefs(context).autoStart) AutoStart.bringToFront(context)
        } catch (e: Throwable) {
        }
    }
}
