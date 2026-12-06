package lu.swift.launcher

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var media: MediaWatcher
    private lateinit var speed: SpeedWatcher
    private lateinit var updater: Updater

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var homeTick by mutableIntStateOf(0)

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) speed.start()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        media = MediaWatcher(applicationContext)
        speed = SpeedWatcher(applicationContext)
        updater = Updater(applicationContext)

        setContent {
            val systemDark = isSystemInDarkTheme()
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
                        onBrightness = { setBrightness(it) },
                        onMediaAccess = { startSafely(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    )
                }
            }
        }

        if (!hasLocationPermission()) {
            locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    override fun onResume() {
        super.onResume()
        Thread {
            val list = try { Apps.load(this) } catch (e: Exception) { emptyList() }
            runOnUiThread { apps = list }
        }.start()
        media.start()
        if (hasLocationPermission()) speed.start()
    }

    override fun onPause() {
        speed.stop()
        super.onPause()
    }

    override fun onDestroy() {
        media.stop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homeTick++
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun startSafely(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Impossible d'ouvrir cet écran", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launch(cn: ComponentName) {
        startSafely(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        )
    }

    private fun openByLabel(label: String) {
        val app = apps.firstOrNull { it.label.contains(label, ignoreCase = true) }
        if (app != null) launch(app.component)
        else Toast.makeText(this, "Application introuvable", Toast.LENGTH_SHORT).show()
    }

    /** Ouvre l'ancien accueil sans toucher à l'appli d'accueil par défaut. */
    private fun openOldHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        val other = packageManager.queryIntentActivities(home, 0)
            .firstOrNull { it.activityInfo.packageName != packageName }
        if (other != null) {
            launch(ComponentName(other.activityInfo.packageName, other.activityInfo.name))
        } else {
            Toast.makeText(this, "Ancien accueil introuvable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setBrightness(v: Float) {
        val value = v.coerceIn(0.05f, 1f)
        if (Settings.System.canWrite(this)) {
            try {
                Settings.System.putInt(
                    contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                )
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (value * 255).toInt())
            } catch (e: Exception) {
            }
        } else if (!prefs.askedWriteSettings) {
            prefs.askedWriteSettings = true
            startSafely(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
            )
        }
        val lp = window.attributes
        lp.screenBrightness = value
        window.attributes = lp
    }
}
