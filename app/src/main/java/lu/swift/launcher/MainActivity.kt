package lu.swift.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var media: MediaWatcher
    private lateinit var speed: SpeedWatcher
    private lateinit var updater: Updater

    /** Vrai quand l'appli a planté plusieurs fois de suite : on ne dessine rien et on rouvre l'ancien accueil. */
    private var safeMode = false

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var homeTick by mutableIntStateOf(0)

    // Démarrage automatique : autorisation donnée ou non, interrupteur, dernier démarrage vu.
    private var overlayOk by mutableStateOf(false)
    private var autoOn by mutableStateOf(true)
    private var lastBoot by mutableLongStateOf(0L)

    // Garde du bouton Accueil : accès aux données d'utilisation donné ou non, interrupteur.
    private var usageOk by mutableStateOf(false)
    private var guardOn by mutableStateOf(true)
    private var guardInfo by mutableStateOf("")

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && !safeMode) {
                speed.start()
                Trips.ensureService(this)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        safeMode = CrashGuard.begin(this)
        if (safeMode) {
            enterSafeMode()
            return
        }

        prefs = Prefs(this)
        media = MediaWatcher(applicationContext, prefs)
        Car3DHost.car = Car3D(applicationContext)
        runCarDemo(intent)
        speed = SpeedWatcher(applicationContext)
        updater = Updater(applicationContext)
        autoOn = prefs.autoStart
        guardOn = prefs.guard

        setContent {
            val systemDark = isSystemInDarkTheme()
            // Si l'écran tient quatre secondes, le lancement est réussi.
            LaunchedEffect(Unit) {
                delay(4000)
                CrashGuard.healthy(applicationContext)
            }
            // État de la garde du bouton Accueil, rafraîchi toutes les deux secondes ; on la relance si elle a disparu.
            LaunchedEffect(Unit) {
                while (true) {
                    guardInfo = HomeGuard.status(applicationContext)
                    if (guardInfo == "Service arrêté" && HomeGuard.ready(applicationContext)) {
                        HomeGuard.sync(applicationContext)
                    }
                    delay(2000)
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                // On dessine sur une grille de 1024 unités de large, quelle que soit la densité de l'écran.
                val scale = constraints.maxWidth / 1024f
                CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
                    LauncherScreen(
                        prefs = prefs,
                        apps = apps,
                        media = media,
                        speed = speed.kmh,
                        systemDark = systemDark,
                        homeTick = homeTick,
                        updater = updater,
                        onLaunch = { launch(it.component) },
                        onCarLink = { openByLabel("car link") },
                        onSettings = { startSafely(Intent(Settings.ACTION_SETTINGS)) },
                        onOldHome = { openOldHome() },
                        autoSub = autoSub(),
                        autoLevel = autoLevel(),
                        onAutoStart = { toggleAutoStart() },
                        guardSub = guardSub(),
                        guardLevel = guardLevel(),
                        onGuard = { toggleGuard() },
                        onBrightness = { setBrightness(it) },
                    )
                }
            }
        }

        if (!hasLocationPermission()) {
            try {
                locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            } catch (e: Exception) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (safeMode) return
        Thread {
            val list = try { Apps.load(this) } catch (e: Throwable) { emptyList() }
            runOnUiThread { apps = list }
        }.start()
        media.start()
        if (hasLocationPermission()) speed.start()
        // Enregistrement des trajets : le service reste actif même quand une autre appli est devant.
        Trips.ensureService(this)
        overlayOk = AutoStart.allowed(this)
        usageOk = HomeGuard.usageAllowed(this)
        lastBoot = prefs.lastBoot
        // On est revenu dans Swift Launcher : la garde reprend, et elle démarre si les autorisations sont là.
        HomeGuard.visible = true
        HomeGuard.resume(this)
        HomeGuard.sync(this)
    }

    override fun onPause() {
        HomeGuard.visible = false
        if (!safeMode) speed.stop()
        super.onPause()
    }

    override fun onDestroy() {
        if (!safeMode) {
            media.stop()
            Car3DHost.car?.destroy()
            Car3DHost.car = null
            // Une fermeture normale n'est pas un plantage.
            CrashGuard.healthy(applicationContext)
        }
        super.onDestroy()
    }

    /**
     * Commandes du test automatique : `am start -n lu.swift.launcher/.MainActivity --es car3d page,doorL,seatL`.
     * « page » ouvre la voiture en page entière ; les autres touchent la voiture comme le ferait un doigt
     * (voir Car3D.demo). Sans cet extra, rien ne change.
     */
    private fun runCarDemo(intent: Intent?) {
        val cmds = intent?.getStringExtra("car3d") ?: return
        cmds.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { c ->
            if (c == "page") Car3DHost.openRequest++ else Car3DHost.car?.demo(c)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!safeMode) runCarDemo(intent)
        if (!safeMode && intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Un retour de la garde alors qu'on est déjà devant ne doit pas ramener à la première page.
            if (!(HomeGuard.visible && intent.getBooleanExtra("guard", false))) homeTick++
            HomeGuard.sync(this)
        }
    }

    // ------------------------------------------------------------ Démarrage automatique

    /** Ligne d'état sous l'icône : à activer, coupé, ou activé avec l'heure du dernier démarrage vu. */
    private fun autoSub(): String = when {
        !overlayOk -> "À activer"
        !autoOn -> "Coupé"
        lastBoot == 0L -> "Activé"
        else -> "Activé · " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastBoot))
    }

    /** Pastille de couleur : 2 vert (actif), 1 orange (autorisation manquante), 0 gris (coupé). */
    private fun autoLevel(): Int = when {
        !overlayOk -> 1
        !autoOn -> 0
        else -> 2
    }

    private fun toggleAutoStart() {
        if (!AutoStart.allowed(this)) {
            val overlay = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            if (!tryStart(overlay)) {
                // Réglages personnalisés : on ouvre la fiche de l'appli, l'autorisation s'y trouve.
                startSafely(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                )
                Toast.makeText(this, "Active « Afficher par-dessus les autres applis »", Toast.LENGTH_LONG).show()
            }
        } else {
            autoOn = !autoOn
            prefs.autoStart = autoOn
        }
    }

    // ------------------------------------------------------------ Bouton Accueil (garde)

    private fun guardSub(): String = when {
        !overlayOk -> "Active d'abord Démarrage auto"
        !usageOk -> "À activer"
        !guardOn -> "Coupé"
        else -> guardInfo.ifEmpty { "Activé" }
    }

    private fun guardLevel(): Int = when {
        !overlayOk || !usageOk -> 1
        !guardOn -> 0
        guardInfo == "Service arrêté" || guardInfo.startsWith("En pause") || guardInfo.startsWith("Ancien accueil") -> 1
        else -> 2
    }

    private fun toggleGuard() {
        when {
            !AutoStart.allowed(this) -> toggleAutoStart()
            !HomeGuard.usageAllowed(this) -> {
                if (!tryStart(HomeGuard.usageSettingsIntent(this)) && !tryStart(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))) {
                    startSafely(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                    )
                    Toast.makeText(this, "Active « Accès aux données d'utilisation » pour Swift Launcher", Toast.LENGTH_LONG).show()
                }
            }
            else -> {
                guardOn = !guardOn
                prefs.guard = guardOn
                HomeGuard.resume(this)
                HomeGuard.sync(this)
            }
        }
    }

    // ------------------------------------------------------------ Mode de secours

    private fun enterSafeMode() {
        // En mode de secours la garde se tait : elle ne doit pas remettre devant une appli qui plante.
        HomeGuard.pauseFor(this, 30 * 60_000L)
        val old = oldHome()
        if (old != null && tryStart(homeIntent(old))) {
            finish()
            return
        }
        showSafeScreen()
    }

    /** Écran très simple, sans Compose, pour le cas où il n'y a aucun autre accueil à ouvrir. */
    private fun showSafeScreen() {
        val d = resources.displayMetrics.density
        val pad = (24 * d).toInt()

        fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = s
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, (12 * d).toInt())
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(0xFF0B1220.toInt())
            addView(text("Mode de secours", 26f, 0xFFFFFFFF.toInt(), bold = true))
            addView(
                text(
                    "Swift Launcher s'est arrêté plusieurs fois de suite. Aucun autre accueil n'a été trouvé. " +
                        "Tu peux réessayer, ou ouvrir les paramètres pour choisir un autre accueil.",
                    16f,
                    0xFFD6DBE6.toInt(),
                ),
            )
            val trace = CrashGuard.lastTrace(this@MainActivity)
            if (trace.isNotEmpty()) addView(text(trace.take(700), 11f, 0xFF8B93A5.toInt()))
            addView(
                LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.START
                    addView(
                        Button(this@MainActivity).apply {
                            this.text = "Réessayer"
                            setOnClickListener {
                                CrashGuard.reset(this@MainActivity)
                                recreate()
                            }
                        },
                    )
                    addView(
                        Button(this@MainActivity).apply {
                            this.text = "Paramètres"
                            setOnClickListener { startSafely(Intent(Settings.ACTION_HOME_SETTINGS)) }
                        },
                    )
                },
            )
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }

    // ------------------------------------------------------------ Outils

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun tryStart(intent: Intent): Boolean =
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }

    private fun startSafely(intent: Intent) {
        if (!tryStart(intent)) {
            Toast.makeText(this, "Impossible d'ouvrir cet écran", Toast.LENGTH_SHORT).show()
        }
    }

    private fun componentIntent(cn: ComponentName) =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    /** Pour rouvrir un accueil : avec la catégorie HOME, il se comporte comme s'il avait été appelé par la touche Accueil. */
    private fun homeIntent(cn: ComponentName) =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    private fun launch(cn: ComponentName) = startSafely(componentIntent(cn))

    private fun openByLabel(label: String) {
        val app = apps.firstOrNull { it.label.contains(label, ignoreCase = true) }
        if (app != null) launch(app.component)
        else Toast.makeText(this, "Application introuvable", Toast.LENGTH_SHORT).show()
    }

    /** Le premier accueil installé qui n'est pas celui-ci (iCarLauncher sur l'autoradio). */
    private fun oldHome(): ComponentName? {
        return try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            @Suppress("DEPRECATION")
            val other = packageManager.queryIntentActivities(home, 0)
                .firstOrNull { it.activityInfo.packageName != packageName }
            other?.let { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        } catch (e: Exception) {
            null
        }
    }

    /** Ouvre l'ancien accueil sans toucher à l'appli d'accueil par défaut. */
    private fun openOldHome() {
        val old = oldHome()
        if (old != null) {
            HomeGuard.holdForOldHome(this)
            startSafely(homeIntent(old))
        } else {
            Toast.makeText(this, "Ancien accueil introuvable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setBrightness(v: Float) {
        val value = v.coerceIn(0.05f, 1f)
        try {
            if (Settings.System.canWrite(this)) {
                Settings.System.putInt(
                    contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                )
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (value * 255).toInt())
            } else if (!prefs.askedWriteSettings) {
                prefs.askedWriteSettings = true
                startSafely(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
                )
            }
        } catch (e: Exception) {
        }
        val lp = window.attributes
        lp.screenBrightness = value
        window.attributes = lp
    }
}
