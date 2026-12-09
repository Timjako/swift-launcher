package lu.swift.launcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.KTX1Loader
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** La voiture en 3D vit ici pour toute la durée de l'appli : les pages vont et viennent, la voiture reste chargée. */
object Car3DHost {
    var car: Car3D? = null
}

/**
 * Voiture en 3D (modèle swift_sport.glb) dessinée avec Filament dans une TextureView transparente.
 *
 * - Rien n'est dessiné tant que la voiture ne bouge pas : pas de charge pour la puce de l'autoradio.
 * - Si la 3D ne démarre pas (pas d'OpenGL ES 3, plantage au démarrage de la 3D deux fois de suite),
 *   [failed] passe à vrai et l'écran garde le dessin d'origine.
 * - La caméra tourne autour de la voiture (cap + hauteur), avec un peu d'élan quand on lâche le doigt.
 *
 * Tous les appels se font sur le fil principal.
 */
class Car3D(private val ctx: Context) {
    /** La 3D est indisponible : l'écran garde le dessin. */
    var failed by mutableStateOf(false)
        private set

    /** Une image de la voiture en 3D est à l'écran. */
    var shown by mutableStateOf(false)
        private set

    private val sp: SharedPreferences = ctx.getSharedPreferences("car3d", Context.MODE_PRIVATE)

    private var engine: Engine? = null
    private lateinit var renderer: Renderer
    private lateinit var scene: Scene
    private lateinit var view: View
    private lateinit var camera: com.google.android.filament.Camera
    private lateinit var provider: UbershaderProvider
    private lateinit var loader: AssetLoader
    private lateinit var resources: ResourceLoader
    private var asset: FilamentAsset? = null
    private var sun = 0
    private var iblCube: Texture? = null
    private var iblLight: com.google.android.filament.IndirectLight? = null

    private var swapChain: SwapChain? = null
    private var helper: UiHelper? = null
    private var texture: TextureView? = null

    // Caméra : cap (0 = vue de face, + vers la gauche de la voiture), hauteur, élan.
    private var yaw = START_YAW
    private var pitch = START_PITCH
    private var velocity = 0f            // degrés par milliseconde
    private var dragging = false
    private var lastMoveAt = 0L
    private var lastFrameNanos = 0L
    private var warm = 0                 // images encore à dessiner sans que rien ne bouge
    private var scheduled = false
    private var framesDrawn = 0
    private val ready = IntArray(128)

    private val frameCallback = Choreographer.FrameCallback { t -> frame(t) }

    private fun version(): Long = try {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).let {
            if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
        }
    } catch (_: Throwable) {
        0L
    }

    private val main = Handler(Looper.getMainLooper())
    private var stage = 0                // 0 : rien, 1 à 3 : démarrage en cours, 4 : prêt
    private var wanted: TextureView? = null
    @Volatile private var glbBytes: ByteArray? = null
    private var t0 = 0L

    /**
     * Démarre la 3D en plusieurs petites étapes, après le premier affichage de l'écran : le moteur et le
     * chargement de la voiture ne doivent jamais retarder l'accueil. Chaque étape laisse l'écran respirer.
     */
    private fun startInit() {
        // Deux démarrages de la 3D de suite sans une seule image (plantage natif) : on s'arrête pour cette version.
        val v = version()
        val tries = if (sp.getLong("v", -1L) == v) sp.getInt("tries", 0) else 0
        if (tries >= 2) {
            failed = true
            return
        }
        sp.edit().putLong("v", v).putInt("tries", tries + 1).commit()
        stage = 1
        main.postDelayed({ step { stepEngine() } }, START_DELAY_MS)
    }

    private fun step(block: () -> Unit) {
        if (failed) return
        try {
            block()
        } catch (t: Throwable) {
            Log.e("Car3D", "3D indisponible", t)
            failed = true
        }
    }

    private fun lap(what: String) {
        val now = SystemClock.uptimeMillis()
        Log.i("Car3D", "$what : ${now - t0} ms")
        t0 = now
    }

    private fun stepEngine() {
        t0 = SystemClock.uptimeMillis()
        // Le fichier de la voiture se lit pendant que le moteur démarre.
        Thread {
            try {
                glbBytes = ctx.assets.open("swift_sport.glb").use { it.readBytes() }
            } catch (t: Throwable) {
                Log.e("Car3D", "lecture du modèle", t)
            }
        }.start()
        Utils.init()
        val e = Engine.create()
        engine = e
        renderer = e.createRenderer()
        val clearing = Renderer.ClearOptions()
        clearing.clear = true
        clearing.clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        renderer.setClearOptions(clearing)
        scene = e.createScene()
        camera = e.createCamera(e.entityManager.create())
        camera.setExposure(16f, 1f / 125f, 100f)
        view = e.createView()
        view.setScene(scene)
        view.setCamera(camera)
        view.setBlendMode(View.BlendMode.TRANSLUCENT)

        // Soleil de studio, sans ombres portées (le sol est dessiné par l'écran, pas par la 3D).
        sun = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1.0f, 0.97f, 0.92f)
            .intensity(SUN_LUX)
            .direction(-0.35f, -0.85f, -0.4f)
            .castShadows(false)
            .build(e, sun)
        scene.addEntity(sun)
        stage = 2
        lap("moteur 3D")
        main.postDelayed({ step { stepLight() } }, STEP_GAP_MS)
    }

    private fun stepLight() {
        val e = engine ?: return
        // Reflets : éclairage de studio préparé à l'avance.
        val ktx = ctx.assets.open("studio_ibl.ktx").use { it.readBytes() }
        val bundle = KTX1Loader.createIndirectLight(e, ByteBuffer.wrap(ktx))
        bundle.indirectLight?.let {
            it.setIntensity(IBL_LUX)
            scene.setIndirectLight(it)
        }
        iblLight = bundle.indirectLight
        iblCube = bundle.cubemap
        stage = 3
        lap("éclairage")
        main.postDelayed({ step { stepModel() } }, STEP_GAP_MS)
    }

    private fun stepModel() {
        val e = engine ?: return
        val glb = glbBytes
        if (glb == null) {
            // Le fichier n'est pas encore lu : on repasse dans un instant.
            main.postDelayed({ step { stepModel() } }, STEP_GAP_MS)
            return
        }
        provider = UbershaderProvider(e)
        loader = AssetLoader(e, provider, EntityManager.get())
        resources = ResourceLoader(e, true)
        val a = loader.createAsset(ByteBuffer.wrap(glb)) ?: error("modèle illisible")
        resources.asyncBeginLoad(a)
        a.releaseSourceData()
        asset = a
        glbBytes = null
        stage = 4
        lap("modèle")
        wanted?.let { bind(it) }
    }

    // ------------------------------------------------------------------ écran

    fun attach(tv: TextureView) {
        wanted = tv
        when {
            failed -> {}
            stage == 0 -> startInit()
            stage >= 4 -> bind(tv)
        }
    }

    /** Branche la voiture sur l'écran : crée la surface de dessin. Seulement quand le moteur est prêt. */
    private fun bind(tv: TextureView) {
        val e = engine ?: return
        detachCurrent()
        val ui = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
        ui.setOpaque(false)
        ui.setRenderCallback(object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { e.destroySwapChain(it) }
                swapChain = e.createSwapChain(surface, ui.swapChainFlags)
                wake(WARM_FRAMES)
            }

            override fun onDetachedFromSurface() {
                swapChain?.let {
                    e.destroySwapChain(it)
                    e.flushAndWait()
                    swapChain = null
                }
            }

            override fun onResized(width: Int, height: Int) {
                if (width <= 0 || height <= 0) return
                view.setViewport(Viewport(0, 0, width, height))
                camera.setLensProjection(FOCAL, width.toDouble() / height, NEAR, FAR)
                wake(WARM_FRAMES)
            }
        })
        ui.attachTo(tv)
        helper = ui
        texture = tv
        wake(SURFACE_WAIT_FRAMES)
    }

    fun detach(tv: TextureView) {
        if (wanted === tv) wanted = null
        if (texture === tv) detachCurrent()
    }

    private fun detachCurrent() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        scheduled = false
        helper?.detach()
        helper = null
        texture = null
        shown = false
    }

    /** Libère tout (fermeture de l'appli). */
    fun destroy() {
        main.removeCallbacksAndMessages(null)
        detachCurrent()
        val e = engine ?: return
        if (stage < 4) {
            // Démarrage inachevé : on ne démonte que ce qui existe.
            try { e.destroy() } catch (_: Throwable) {}
            engine = null
            return
        }
        try {
            asset?.let {
                scene.removeEntities(it.entities)
                loader.destroyAsset(it)
            }
            asset = null
            loader.destroy()
            provider.destroyMaterials()
            provider.destroy()
            resources.destroy()
            iblLight?.let { e.destroyIndirectLight(it) }
            iblCube?.let { e.destroyTexture(it) }
            e.destroyEntity(sun)
            EntityManager.get().destroy(sun)
            e.destroyRenderer(renderer)
            e.destroyView(view)
            e.destroyScene(scene)
            e.destroyCameraComponent(camera.entity)
            EntityManager.get().destroy(camera.entity)
            e.destroy()
        } catch (t: Throwable) {
            Log.e("Car3D", "fermeture de la 3D", t)
        }
        engine = null
    }

    // ------------------------------------------------------------------ gestes

    fun dragStart() {
        dragging = true
        velocity = 0f
        lastMoveAt = SystemClock.uptimeMillis()
        wake(0)
    }

    fun drag(dx: Float, dy: Float) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastMoveAt).coerceAtLeast(1L)
        lastMoveAt = now
        val turn = -dx * DEG_PER_PX
        yaw += turn
        pitch = (pitch + dy * DEG_PER_PX * 0.6f).coerceIn(MIN_PITCH, MAX_PITCH)
        velocity = 0.6f * velocity + 0.4f * (turn / dt)
        wake(0)
    }

    fun dragEnd() {
        dragging = false
        // Un doigt qui s'est arrêté avant de lâcher ne lance pas la voiture.
        if (SystemClock.uptimeMillis() - lastMoveAt > 80L) velocity = 0f
        velocity = velocity.coerceIn(-MAX_SPIN, MAX_SPIN)
        wake(0)
    }

    /** Remet la vue de départ. */
    fun resetView() {
        yaw = START_YAW
        pitch = START_PITCH
        velocity = 0f
        wake(0)
    }

    // ------------------------------------------------------------------ images

    private fun wake(extraFrames: Int) {
        if (extraFrames > warm) warm = extraFrames
        if (scheduled || stage < 4 || (swapChain == null && helper == null)) return
        scheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun frame(frameTimeNanos: Long) {
        scheduled = false
        val e = engine ?: return
        val chain = swapChain
        if (chain == null || helper?.isReadyToRender != true) {
            // La surface n'est pas encore prête : on réessaie quelques images, pas plus.
            if (helper != null && warm > 0) {
                warm--
                scheduled = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
            return
        }

        val dt = if (lastFrameNanos == 0L) 16f else ((frameTimeNanos - lastFrameNanos) / 1_000_000f).coerceIn(1f, 50f)
        lastFrameNanos = frameTimeNanos

        var moving = dragging
        if (!dragging) {
            if (abs(velocity) > MIN_SPIN) {
                yaw += velocity * dt
                velocity *= FRICTION.pow(dt / 16f)
                moving = true
            } else {
                velocity = 0f
            }
        }

        resources.asyncUpdateLoad()
        var loading = resources.asyncGetLoadProgress() < 1f
        asset?.let { a ->
            var n = a.popRenderables(ready)
            while (n != 0) {
                scene.addEntities(ready.copyOf(n))
                loading = true
                n = a.popRenderables(ready)
            }
        }

        aim()
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
            framesDrawn++
            // Quelques images d'avance avant d'afficher : les textures et les shaders mettent un instant.
            if (!shown && framesDrawn >= 6 && !loading) {
                shown = true
                // Une image est sortie : le démarrage de la 3D a réussi.
                sp.edit().putInt("tries", 0).apply()
            }
        }

        if (warm > 0) warm--
        if (moving || loading || warm > 0) {
            scheduled = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else {
            lastFrameNanos = 0L
        }
    }

    private fun aim() {
        if (yaw > 180f) yaw -= 360f
        if (yaw < -180f) yaw += 360f
        val y = Math.toRadians(yaw.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        camera.lookAt(
            TARGET_X + DIST * sin(y) * cos(p),
            TARGET_Y + DIST * sin(p),
            TARGET_Z + DIST * cos(y) * cos(p),
            TARGET_X, TARGET_Y, TARGET_Z,
            0.0, 1.0, 0.0,
        )
    }

    companion object {
        // Vue de départ : trois quarts avant, l'avant de la voiture vers la droite de l'écran.
        const val START_YAW = -35f
        const val START_PITCH = 10f
        const val MIN_PITCH = 2f
        const val MAX_PITCH = 60f
        const val DEG_PER_PX = 0.32f
        const val MAX_SPIN = 0.6f          // degrés par milliseconde
        const val MIN_SPIN = 0.01f
        const val FRICTION = 0.94f         // par image de 16 ms

        // La voiture mesure 3,86 m de long, l'avant est vers +Z, le sol est à y = 0.
        const val TARGET_X = 0.0
        const val TARGET_Y = 0.78
        const val TARGET_Z = 0.13
        const val DIST = 5.2
        const val FOCAL = 55.0
        const val NEAR = 0.2
        const val FAR = 60.0

        const val SUN_LUX = 70_000f
        const val IBL_LUX = 30_000f
        const val WARM_FRAMES = 40
        const val SURFACE_WAIT_FRAMES = 180
        const val START_DELAY_MS = 1500L   // après le premier affichage de l'accueil
        const val STEP_GAP_MS = 60L
    }
}

/**
 * La TextureView de la voiture. Les gestes ne sont PAS gérés ici : la carte qui la contient les attrape
 * (voir CarCard), pour que le doigt ne change jamais de page quand il est sur la voiture.
 */
@Composable
fun Car3DView(car: Car3D, modifier: Modifier = Modifier) {
    val a by animateFloatAsState(if (car.shown) 1f else 0f, tween(260), label = "car3d")
    val holder = remember { arrayOfNulls<TextureView>(1) }
    DisposableEffect(car) {
        onDispose { holder[0]?.let { car.detach(it) } }
    }
    AndroidView(
        factory = { c ->
            TextureView(c).also {
                it.isOpaque = false
                holder[0] = it
                car.attach(it)
            }
        },
        modifier = modifier,
        update = { it.alpha = a },
    )
}
