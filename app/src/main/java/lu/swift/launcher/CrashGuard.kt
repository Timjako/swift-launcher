package lu.swift.launcher

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
    }
}

/**
 * Garde-fou contre les plantages à répétition.
 *
 * Si l'appli d'accueil plante au démarrage, Android la relance aussitôt et l'autoradio tourne en boucle.
 * Ici on note chaque plantage (et chaque lancement qui n'a jamais abouti, comme un plantage natif).
 * Au deuxième échec en moins de deux minutes, l'appli passe en mode de secours : elle rouvre
 * l'ancien accueil au lieu de replanter.
 */
object CrashGuard {
    private const val WINDOW = 120_000L

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("crashguard", Context.MODE_PRIVATE)

    private fun recent(p: SharedPreferences, now: Long): List<Long> =
        (p.getString("times", "") ?: "")
            .split(",")
            .mapNotNull { it.toLongOrNull() }
            .filter { now - it in 0..WINDOW }

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                record(app, error)
            } catch (_: Throwable) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                System.exit(10)
            }
        }
    }

    private fun record(ctx: Context, error: Throwable) {
        val p = sp(ctx)
        val now = System.currentTimeMillis()
        val times = recent(p, now) + now
        p.edit()
            .putString("times", times.joinToString(","))
            .putLong("starting", 0L)
            .putString("trace", Log.getStackTraceString(error).take(3000))
            .commit()
    }

    /** À appeler au démarrage. Renvoie true s'il faut passer en mode de secours. */
    fun begin(ctx: Context): Boolean {
        return try {
            val p = sp(ctx)
            val now = System.currentTimeMillis()
            val times = recent(p, now).toMutableList()
            val started = p.getLong("starting", 0L)
            // Un lancement qui n'a jamais été marqué « sain » compte comme un échec.
            if (started != 0L && now - started in 0..WINDOW) times.add(started)
            val safe = times.size >= 2
            p.edit()
                .putString("times", times.joinToString(","))
                .putLong("starting", if (safe) 0L else now)
                .commit()
            safe
        } catch (_: Throwable) {
            false
        }
    }

    /** L'écran s'est affiché et tient : le lancement est réussi. */
    fun healthy(ctx: Context) {
        try {
            sp(ctx).edit().putLong("starting", 0L).apply()
        } catch (_: Throwable) {
        }
    }

    fun lastTrace(ctx: Context): String =
        try { sp(ctx).getString("trace", "") ?: "" } catch (_: Throwable) { "" }

    /** « Réessayer » : on repart de zéro. */
    fun reset(ctx: Context) {
        try {
            sp(ctx).edit().clear().commit()
        } catch (_: Throwable) {
        }
    }
}
