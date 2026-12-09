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
import androidx.compose.runtime.mutableIntStateOf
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
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** La voiture en 3D vit ici pour toute la durée de l'appli : les pages vont et viennent, la voiture reste chargée. */
object Car3DHost {
    var car: Car3D? = null

    /** Monte d'un cran quand le test automatique demande d'ouvrir la voiture en page entière. */
    var openRequest by mutableIntStateOf(0)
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

    /** 0 : la caméra tourne autour de la voiture ; 1 : assis côté conducteur ; 2 : assis côté passager. */
    var seat by mutableIntStateOf(0)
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

    // Caméra extérieure : cap (0 = vue de face, + vers la gauche de la voiture), hauteur, zoom, élan.
    private var yaw = START_YAW
    private var pitch = START_PITCH
    private var zoom = 1.0
    private var velocity = 0f            // degrés par milliseconde
    private var dragging = false
    private var lastMoveAt = 0L
    private var lastFrameNanos = 0L
    private var warm = 0                 // images encore à dessiner sans que rien ne bouge
    private var scheduled = false
    private var framesDrawn = 0
    private var probing = false
    private var probeMisses = 0
    private var baseDist = 11.0
    private var aspect = 1.7
    private var viewW = 0
    private var viewH = 0
    private var attachedAt = 0L
    private val ready = IntArray(128)

    // Caméra assise : la tête tourne sur place (cap, hauteur) ; le pincement change la focale.
    private var headYaw = 0f
    private var headPitch = 0f
    private var fpFocal = FP_FOCAL
    private var seatSide = CarRig.LEFT
    private var fp = 0f                  // 0 : dehors, 1 : assis (passage en douceur de l'un à l'autre)

    // Portières : angle actuel, état voulu, nœud du modèle et sa matrice d'origine.
    private var doorL = 0f
    private var doorR = 0f
    private var doorOpenL = false
    private var doorOpenR = false
    private var doorEntL = 0
    private var doorEntR = 0
    private var doorBaseL: FloatArray? = null
    private var doorBaseR: FloatArray? = null

    // Dernière caméra utilisée, pour savoir ce que touche un doigt.
    private val camEye = DoubleArray(3)
    private val camTarget = DoubleArray(3)
    private var camTanV = 12.0 / FOCAL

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
        camera.setExposure(16f, 1f / 125f, 250f)
        view = e.createView()
        view.setScene(scene)
        view.setCamera(camera)
        // Fond transparent grâce à la surface (UiHelper) et au clear alpha 0, pas grâce à BlendMode.TRANSLUCENT :
        // ce mode, comme le MSAA, ajoute une passe finale (shader « blitLow ») qui ne compile pas sur
        // tous les pilotes, et Filament s'arrête alors net. Même raison pour couper tout le post-traitement
        // (FXAA, étalonnage) ; cela coûte aussi moins cher au GPU de l'autoradio.
        view.setBlendMode(View.BlendMode.OPAQUE)
        view.setPostProcessingEnabled(false)
        view.setAntiAliasing(View.AntiAliasing.NONE)
        view.setDithering(View.Dithering.NONE)
        view.setMultiSampleAntiAliasingOptions(View.MultiSampleAntiAliasingOptions())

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
        findDoors(e, a)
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
                viewW = width
                viewH = height
                view.setViewport(Viewport(0, 0, width, height))
                aspect = width.toDouble() / height
                // La voiture doit tenir en entier sous tous les angles : on recule jusqu'à ce que sa sphère englobante
                // (rayon vu de dessus) entre dans la largeur, et sa hauteur dans la hauteur de la vue.
                val tanV = 12.0 / FOCAL
                baseDist = maxOf(RADIUS_PLAN / (tanV * aspect), RADIUS_HAUT / tanV) * FIT_MARGIN
                wake(WARM_FRAMES)
            }
        })
        ui.attachTo(tv)
        helper = ui
        texture = tv
        attachedAt = SystemClock.uptimeMillis()
        framesDrawn = 0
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
        probing = false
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

    /** Un doigt (ou plus) se pose sur la voiture. */
    fun touchStart() {
        dragging = true
        velocity = 0f
        lastMoveAt = SystemClock.uptimeMillis()
        wake(0)
    }

    /**
     * Un doigt glisse de [dx] et [dy] pixels.
     * Dehors : la voiture tourne ([dx] seul), la hauteur de la caméra ne change jamais.
     * Assis : la tête tourne sur place dans tous les sens, dans le même sens que le doigt (la scène suit le doigt).
     */
    fun turn(dx: Float, dy: Float) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastMoveAt).coerceAtLeast(1L)
        lastMoveAt = now
        if (seat == 0) {
            val deg = -dx * DEG_PER_PX
            yaw += deg
            velocity = 0.6f * velocity + 0.4f * (deg / dt)
        } else {
            val deg = dx * FP_DEG_PER_PX
            headYaw += deg
            headPitch = (headPitch + dy * FP_DEG_PER_PX).coerceIn(FP_MIN_PITCH, FP_MAX_PITCH)
            velocity = 0.6f * velocity + 0.4f * (deg / dt)
        }
        wake(0)
    }

    /** Deux doigts glissent de [dy] pixels : la caméra monte ou descend, sans tourner. Sans effet une fois assis. */
    fun tilt(dy: Float) {
        if (seat != 0) return
        pitch = (pitch + dy * TILT_DEG_PER_PX).coerceIn(MIN_PITCH, MAX_PITCH)
        wake(0)
    }

    /** Deux doigts s'écartent (facteur > 1) ou se rapprochent (< 1) : zoom. Assis, c'est la focale qui change. */
    fun pinch(factor: Float) {
        if (factor <= 0f) return
        if (seat == 0) {
            zoom = (zoom * factor).coerceIn(ZOOM_MIN, ZOOM_MAX)
        } else {
            fpFocal = (fpFocal * factor).coerceIn(FP_FOCAL_MIN, FP_FOCAL_MAX)
        }
        wake(0)
    }

    /** Tous les doigts sont levés. */
    fun touchEnd() {
        dragging = false
        // Un doigt qui s'est arrêté avant de lâcher ne lance pas la voiture.
        if (SystemClock.uptimeMillis() - lastMoveAt > 80L) velocity = 0f
        velocity = velocity.coerceIn(-MAX_SPIN, MAX_SPIN)
        wake(0)
    }

    /**
     * Un appui à (x, y), en pixels dans la zone de dessin : touche une portière (elle s'ouvre ou se ferme) ou,
     * portière ouverte, un siège (la caméra s'y assoit). Assis, un appui ne fait rien.
     */
    fun tap(x: Float, y: Float) {
        if (seat != 0 || viewW <= 0 || viewH <= 0 || stage < 4) return
        val ray = CarRig.screenRay(camEye, camTarget, camTanV, viewW.toDouble(), viewH.toDouble(), x.toDouble(), y.toDouble())
        val hit = CarRig.pick(camEye, ray, doorL.toDouble(), doorR.toDouble(), doorOpenL, doorOpenR)
        when (hit.kind) {
            CarRig.Kind.DOOR_L -> toggleDoor(CarRig.LEFT)
            CarRig.Kind.DOOR_R -> toggleDoor(CarRig.RIGHT)
            CarRig.Kind.SEAT_L -> sit(CarRig.LEFT)
            CarRig.Kind.SEAT_R -> sit(CarRig.RIGHT)
            CarRig.Kind.NONE -> {}
        }
    }

    private fun toggleDoor(side: Int) {
        if (side == CarRig.LEFT) doorOpenL = !doorOpenL else doorOpenR = !doorOpenR
        wake(0)
    }

    private fun sit(side: Int) {
        seatSide = side
        seat = side
        headYaw = 0f
        headPitch = 0f
        fpFocal = FP_FOCAL
        velocity = 0f
        wake(0)
    }

    /** Sort de la voiture : la caméra revient dehors. */
    fun leave() {
        seat = 0
        velocity = 0f
        wake(0)
    }

    /** Commandes du test automatique (voir MainActivity) : portières et sièges sans passer par le toucher. */
    fun demo(cmd: String) {
        when (cmd) {
            "doorL" -> { doorOpenL = true; wake(0) }
            "doorR" -> { doorOpenR = true; wake(0) }
            "seatL" -> { doorOpenL = true; sit(CarRig.LEFT) }
            "seatR" -> { doorOpenR = true; sit(CarRig.RIGHT) }
            "leave" -> leave()
        }
    }

    /** Retrouve les nœuds des portières et garde leur matrice d'origine. */
    private fun findDoors(e: Engine, a: FilamentAsset) {
        val tm = e.transformManager
        fun base(name: String): Pair<Int, FloatArray?> {
            val ent = a.getFirstEntityByName(name)
            if (ent == 0) return 0 to null
            val inst = tm.getInstance(ent)
            if (inst == 0) return 0 to null
            return ent to tm.getTransform(inst, FloatArray(16))
        }
        base("door_L").let { doorEntL = it.first; doorBaseL = it.second }
        base("door_R").let { doorEntR = it.first; doorBaseR = it.second }
        Log.i("Car3D", "portières : ${if (doorBaseL != null) "gauche" else "gauche absente"}, ${if (doorBaseR != null) "droite" else "droite absente"}")
    }

    private fun applyDoor(side: Int, deg: Float) {
        val e = engine ?: return
        val ent = if (side == CarRig.LEFT) doorEntL else doorEntR
        val base = (if (side == CarRig.LEFT) doorBaseL else doorBaseR) ?: return
        val tm = e.transformManager
        val inst = tm.getInstance(ent)
        if (inst == 0) return
        tm.setTransform(inst, CarRig.mul(base, CarRig.rotY(CarRig.doorAngle(side, deg.toDouble()))))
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

        val elapsed = if (lastFrameNanos == 0L) 16f else (frameTimeNanos - lastFrameNanos) / 1_000_000f
        val dt = elapsed.coerceIn(1f, 50f)
        lastFrameNanos = frameTimeNanos

        var moving = dragging
        if (!dragging) {
            if (abs(velocity) > MIN_SPIN) {
                if (seat == 0) yaw += velocity * dt else headYaw += velocity * dt
                velocity *= FRICTION.pow(dt / 16f)
                moving = true
            } else {
                velocity = 0f
            }
        }
        // Portières et passage dehors / assis : suivent l'heure réelle, même si les images sont lentes.
        if (animate(elapsed.coerceIn(1f, 2000f))) moving = true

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
            framesDrawn++
            if (framesDrawn == 1 || framesDrawn == 5 || framesDrawn % 25 == 0) {
                Log.i("Car3D", "image $framesDrawn, ${SystemClock.uptimeMillis() - attachedAt} ms après le branchement")
            }
            // Tant que la voiture n'a pas vraiment été vue à l'écran, on lit quelques pixels au centre.
            if (!shown && !probing && !loading && framesDrawn >= 3 && viewW > 0) probe()
            renderer.endFrame()
        }

        if (warm > 0) warm--
        if (moving || loading || warm > 0) {
            scheduled = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else {
            lastFrameNanos = 0L
        }
    }

    /** Fait avancer les portières et le passage dehors / assis. Renvoie vrai tant que quelque chose bouge. */
    private fun animate(ms: Float): Boolean {
        var busy = false
        val kd = 1f - exp(-ms / DOOR_TAU_MS)
        val open = CarRig.DOOR_OPEN_DEG.toFloat()
        val tl = if (doorOpenL) open else 0f
        if (doorL != tl) {
            doorL += (tl - doorL) * kd
            if (abs(doorL - tl) < 0.1f) doorL = tl else busy = true
            applyDoor(CarRig.LEFT, doorL)
        }
        val tr = if (doorOpenR) open else 0f
        if (doorR != tr) {
            doorR += (tr - doorR) * kd
            if (abs(doorR - tr) < 0.1f) doorR = tr else busy = true
            applyDoor(CarRig.RIGHT, doorR)
        }
        val tf = if (seat != 0) 1f else 0f
        if (fp != tf) {
            fp += (tf - fp) * (1f - exp(-ms / SEAT_TAU_MS))
            if (abs(fp - tf) < 0.003f) fp = tf else busy = true
        }
        return busy
    }

    /** Lit un carré de pixels au centre de l'image : la voiture est là si l'un d'eux n'est pas transparent. */
    private fun probe() {
        probing = true
        val side = 24
        val buf = ByteBuffer.allocateDirect(side * side * 4)
        val done = Runnable {
            probing = false
            var seen = false
            for (i in 0 until side * side * 4) {
                if (buf.get(i).toInt() != 0) {
                    seen = true
                    break
                }
            }
            if (helper != null) {
                if (seen) {
                    shown = true
                    // Une vraie image est sortie : le démarrage de la 3D a réussi.
                    sp.edit().putInt("tries", 0).apply()
                    Log.i("Car3D", "voiture affichée ${SystemClock.uptimeMillis() - attachedAt} ms après le branchement")
                } else {
                    probeMisses++
                    if (probeMisses > MAX_PROBES) {
                        Log.e("Car3D", "la voiture n'apparaît pas à l'écran, le dessin reste")
                        failed = true
                    } else {
                        wake(WARM_FRAMES)
                    }
                }
            }
        }
        val desc = Texture.PixelBufferDescriptor(
            buf, Texture.Format.RGBA, Texture.Type.UBYTE, 1, 0, 0, 0, main, done,
        )
        renderer.readPixels(maxOf(0, viewW / 2 - side / 2), maxOf(0, viewH / 2 - side / 2), side, side, desc)
    }

    private fun aim() {
        if (yaw > 180f) yaw -= 360f
        if (yaw < -180f) yaw += 360f
        if (headYaw > 180f) headYaw -= 360f
        if (headYaw < -180f) headYaw += 360f
        // Dehors : la caméra tourne autour du centre de la voiture.
        val y = Math.toRadians(yaw.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        val d = baseDist / zoom
        val outX = TARGET_X + d * sin(y) * cos(p)
        val outY = TARGET_Y + d * sin(p)
        val outZ = TARGET_Z + d * cos(y) * cos(p)
        // Assis : l'œil ne bouge pas, la tête tourne.
        val eye = CarRig.eye(seatSide)
        val hy = Math.toRadians(headYaw.toDouble())
        val hp = Math.toRadians(headPitch.toDouble())
        val inX = eye[0] + sin(hy) * cos(hp)
        val inY = eye[1] + sin(hp)
        val inZ = eye[2] + cos(hy) * cos(hp)
        // Passage en douceur de l'un à l'autre.
        val t = fp.toDouble()
        val s = t * t * (3.0 - 2.0 * t)
        camEye[0] = outX + (eye[0] - outX) * s
        camEye[1] = outY + (eye[1] - outY) * s
        camEye[2] = outZ + (eye[2] - outZ) * s
        camTarget[0] = TARGET_X + (inX - TARGET_X) * s
        camTarget[1] = TARGET_Y + (inY - TARGET_Y) * s
        camTarget[2] = TARGET_Z + (inZ - TARGET_Z) * s
        val focal = FOCAL + (fpFocal - FOCAL) * s
        camTanV = 12.0 / focal
        camera.setLensProjection(focal, aspect, NEAR, FAR)
        camera.lookAt(
            camEye[0], camEye[1], camEye[2],
            camTarget[0], camTarget[1], camTarget[2],
            0.0, 1.0, 0.0,
        )
        // Lumière principale : au-dessus et à gauche de l'œil, elle suit la caméra.
        var fx = camTarget[0] - camEye[0]
        var fy = camTarget[1] - camEye[1]
        var fz = camTarget[2] - camEye[2]
        val fl = Math.sqrt(fx * fx + fy * fy + fz * fz)
        if (fl < 1e-6) return
        fx /= fl; fy /= fl; fz /= fl
        // droite de la caméra = avant x haut
        var rx = -fz
        var rz = fx
        val rl = Math.sqrt(rx * rx + rz * rz)
        if (rl < 1e-6) return
        rx /= rl; rz /= rl
        val lx = -0.55 * fx - 0.5 * rx
        val ly = -0.55 * fy + 0.9
        val lz = -0.55 * fz - 0.5 * rz
        val n = Math.sqrt(lx * lx + ly * ly + lz * lz)
        val lights = engine?.lightManager ?: return
        val li = lights.getInstance(sun)
        if (li != 0) {
            lights.setDirection(li, (-lx / n).toFloat(), (-ly / n).toFloat(), (-lz / n).toFloat())
        }
    }

    companion object {
        // Vue de départ : trois quarts avant, l'avant de la voiture vers la droite de l'écran.
        const val START_YAW = -35f
        const val START_PITCH = 10f
        const val MIN_PITCH = 2f
        const val MAX_PITCH = 75f
        const val DEG_PER_PX = 0.32f           // un doigt : cap
        const val TILT_DEG_PER_PX = 0.2f       // deux doigts : hauteur
        const val ZOOM_MIN = 0.6
        const val ZOOM_MAX = 3.2

        // Assis : focale courte (grand angle), la tête tourne plus finement.
        const val FP_FOCAL = 20.0
        const val FP_FOCAL_MIN = 14.0
        const val FP_FOCAL_MAX = 60.0
        const val FP_DEG_PER_PX = 0.12f
        const val FP_MIN_PITCH = -65f
        const val FP_MAX_PITCH = 75f
        const val DOOR_TAU_MS = 130f
        const val SEAT_TAU_MS = 220f
        const val MAX_SPIN = 0.6f          // degrés par milliseconde
        const val MIN_SPIN = 0.01f
        const val FRICTION = 0.94f         // par image de 16 ms

        // La voiture mesure 3,86 m de long, l'avant est vers +Z, le sol est à y = 0.
        const val TARGET_X = 0.0
        const val TARGET_Y = 0.78
        const val TARGET_Z = 0.13
        const val RADIUS_PLAN = 2.15       // rayon de la voiture vue de dessus (m)
        const val RADIUS_HAUT = 1.45       // demi-hauteur utile à l'écran (m)
        const val FIT_MARGIN = 1.06
        const val FOCAL = 55.0
        const val NEAR = 0.05
        const val FAR = 60.0

        const val SUN_LUX = 55_000f
        const val IBL_LUX = 40_000f
        const val WARM_FRAMES = 40
        const val SURFACE_WAIT_FRAMES = 180
        const val START_DELAY_MS = 1500L   // après le premier affichage de l'accueil
        const val STEP_GAP_MS = 60L
        const val MAX_PROBES = 400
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
