package lu.swift.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Met l'appli à jour depuis la dernière release GitHub :
 * vérifie le numéro de build, télécharge l'APK, puis ouvre l'installeur d'Android.
 */
class Updater(private val ctx: Context) {

    /** Texte affiché dans le bouton pendant l'opération (vide = bouton au repos). */
    var status by mutableStateOf("")
        private set

    private var busy = false
    private val main = Handler(Looper.getMainLooper())

    private fun currentBuild(): Long =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun check() {
        if (busy) return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            // Android demande d'autoriser une fois l'installation depuis cette appli.
            say("Autorise l'installation, puis réessaie", 6000)
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: Exception) {
            }
            return
        }
        busy = true
        status = "Vérification…"
        Thread {
            try {
                val latest = latestBuild()
                val current = currentBuild()
                when {
                    latest == null -> say("GitHub injoignable", 5000)
                    latest <= current -> say("Déjà à jour (build $current)", 5000)
                    else -> {
                        val file = download { status = "Téléchargement $it %" }
                        status = "Installation…"
                        main.post { install(file) }
                        main.postDelayed({ status = "" }, 3000)
                    }
                }
            } catch (e: Exception) {
                say("Échec : ${(e.message ?: "erreur").take(40)}", 6000)
            } finally {
                busy = false
            }
        }.start()
    }

    private fun say(text: String, millis: Long) {
        status = text
        main.postDelayed({ if (status == text) status = "" }, millis)
    }

    /** Numéro de build de la dernière release, lu dans son titre « Swift Launcher (build N) ». */
    private fun latestBuild(): Long? {
        val conn = URL(API_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "SwiftLauncher")
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val name = json.optString("name")
            return Regex("build (\\d+)").find(name)?.groupValues?.get(1)?.toLongOrNull()
        } finally {
            conn.disconnect()
        }
    }

    private fun download(onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "swift-launcher.apk")
        var url = URL(APK_URL)
        var conn: HttpURLConnection? = null
        var ok = false
        for (i in 0 until 6) {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "SwiftLauncher")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("redirection sans adresse")
                url = URL(url, loc)
                c.disconnect()
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            conn = c
            ok = true
            break
        }
        val c = conn
        if (!ok || c == null) throw IOException("trop de redirections")
        val total = c.contentLengthLong
        try {
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var sum = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        sum += n
                        if (total > 0) {
                            val p = (sum * 100 / total).toInt()
                            if (p != last) {
                                last = p
                                onProgress(p)
                            }
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (out.length() < 100_000) throw IOException("fichier incomplet")
        return out
    }

    private fun install(file: File) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            say("Installation impossible", 6000)
        }
    }

    private companion object {
        const val API_URL = "https://api.github.com/repos/Timjako/swift-launcher/releases/latest"
        const val APK_URL = "https://github.com/Timjako/swift-launcher/releases/latest/download/swift-launcher.apk"
    }
}
