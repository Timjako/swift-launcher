package lu.swift.launcher

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.sin

/**
 * Repères de la voiture dans le modèle (swift_sport.glb), en mètres : l'avant est vers +Z, la gauche de la voiture
 * vers +X, le haut vers +Y, le sol à y = 0. Aucune dépendance à Android : ces calculs sont testés à part.
 *
 * Les portières sont des nœuds dont l'origine est déjà sur la charnière (door_L, door_R) : il suffit de les
 * tourner autour de l'axe vertical.
 */
object CarRig {
    /** Ouverture d'une portière, en degrés. */
    const val DOOR_OPEN_DEG = 62.0

    // Charnières (origine des nœuds door_L / door_R).
    const val HINGE_X = 0.868
    const val HINGE_Y = 0.863
    const val HINGE_Z = 0.754

    // Volume de la portière dans son propre repère (origine = charnière), pour la gauche. Pour la droite, x est inversé.
    private const val DOOR_X_MIN = -0.25
    private const val DOOR_X_MAX = 0.20
    private const val DOOR_Y_MIN = -0.58
    private const val DOOR_Y_MAX = 0.59
    private const val DOOR_Z_MIN = -1.32
    private const val DOOR_Z_MAX = 0.05

    // Sièges avant : centre en x (conducteur à gauche, +X), volume du siège et du dossier.
    const val SEAT_X = 0.37
    private const val SEAT_HALF_W = 0.24
    private const val SEAT_Y_MIN = 0.30
    private const val SEAT_Y_MAX = 1.25
    private const val SEAT_Z_MIN = -0.50
    private const val SEAT_Z_MAX = 0.30

    /** Position des yeux assis, au-dessus du siège et un peu devant le dossier. */
    const val EYE_Y = 1.17
    const val EYE_Z = -0.02

    const val LEFT = 1
    const val RIGHT = 2

    enum class Kind { NONE, DOOR_L, DOOR_R, SEAT_L, SEAT_R }

    class Pick(val kind: Kind, val distance: Double)

    /** Angle appliqué au nœud de la portière (autour de l'axe Y) pour l'ouvrir de [openDeg] degrés vers l'extérieur. */
    fun doorAngle(side: Int, openDeg: Double): Double = if (side == LEFT) -openDeg else openDeg

    /** Position des yeux assis : côté gauche = conducteur. */
    fun eye(side: Int): DoubleArray = doubleArrayOf(if (side == LEFT) SEAT_X else -SEAT_X, EYE_Y, EYE_Z)

    /**
     * Rayon qui part de [o] dans la direction [d] : distance jusqu'à la boîte, ou -1 si elle n'est pas touchée.
     * Méthode des plans parallèles (« slab »).
     */
    fun rayBox(
        ox: Double, oy: Double, oz: Double,
        dx: Double, dy: Double, dz: Double,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
    ): Double {
        var tMin = 0.0
        var tMax = Double.MAX_VALUE
        val o = doubleArrayOf(ox, oy, oz)
        val d = doubleArrayOf(dx, dy, dz)
        val lo = doubleArrayOf(x0, y0, z0)
        val hi = doubleArrayOf(x1, y1, z1)
        for (i in 0..2) {
            if (abs(d[i]) < 1e-12) {
                if (o[i] < lo[i] || o[i] > hi[i]) return -1.0
            } else {
                var a = (lo[i] - o[i]) / d[i]
                var b = (hi[i] - o[i]) / d[i]
                if (a > b) {
                    val t = a
                    a = b
                    b = t
                }
                tMin = max(tMin, a)
                tMax = min(tMax, b)
                if (tMin > tMax) return -1.0
            }
        }
        return tMin
    }

    /** Distance jusqu'à la portière [side] ouverte de [openDeg] degrés, ou -1. Le rayon est dans le repère du modèle. */
    fun rayDoor(side: Int, openDeg: Double, o: DoubleArray, d: DoubleArray): Double {
        // Dans le repère de la portière : on défait la rotation autour de la charnière.
        val sign = if (side == LEFT) 1.0 else -1.0
        val hx = sign * HINGE_X
        val phi = -Math.toRadians(doorAngle(side, openDeg))
        val c = cos(phi)
        val s = sin(phi)
        val px = o[0] - hx
        val py = o[1] - HINGE_Y
        val pz = o[2] - HINGE_Z
        val lox = px * c + pz * s
        val loz = -px * s + pz * c
        val ldx = d[0] * c + d[2] * s
        val ldz = -d[0] * s + d[2] * c
        // Pour la portière droite, on retourne x pour retrouver le volume de la gauche.
        val fx = if (side == LEFT) 1.0 else -1.0
        return rayBox(
            fx * lox, py, loz, fx * ldx, d[1], ldz,
            DOOR_X_MIN, DOOR_Y_MIN, DOOR_Z_MIN, DOOR_X_MAX, DOOR_Y_MAX, DOOR_Z_MAX,
        )
    }

    /** Distance jusqu'au siège avant [side], ou -1. */
    fun raySeat(side: Int, o: DoubleArray, d: DoubleArray): Double {
        val cx = if (side == LEFT) SEAT_X else -SEAT_X
        return rayBox(
            o[0], o[1], o[2], d[0], d[1], d[2],
            cx - SEAT_HALF_W, SEAT_Y_MIN, SEAT_Z_MIN, cx + SEAT_HALF_W, SEAT_Y_MAX, SEAT_Z_MAX,
        )
    }

    /**
     * Ce que touche un rayon : une portière (ouverte ou non), ou un siège dont la portière est ouverte.
     * Le plus proche l'emporte ; [openL] et [openR] sont les angles actuels des portières, en degrés.
     */
    fun pick(o: DoubleArray, d: DoubleArray, openL: Double, openR: Double, doorOpenL: Boolean, doorOpenR: Boolean): Pick {
        var best = Pick(Kind.NONE, Double.MAX_VALUE)
        fun offer(kind: Kind, t: Double) {
            if (t >= 0.0 && t < best.distance) best = Pick(kind, t)
        }
        offer(Kind.DOOR_L, rayDoor(LEFT, openL, o, d))
        offer(Kind.DOOR_R, rayDoor(RIGHT, openR, o, d))
        if (doorOpenL) offer(Kind.SEAT_L, raySeat(LEFT, o, d))
        if (doorOpenR) offer(Kind.SEAT_R, raySeat(RIGHT, o, d))
        return best
    }

    /**
     * Rayon qui part de l'œil de la caméra et passe par le point (px, py) de l'écran (origine en haut à gauche).
     * [tanV] est la tangente du demi-angle vertical ; renvoie la direction (normalisée) dans le repère du modèle.
     */
    fun screenRay(
        eye: DoubleArray, target: DoubleArray, tanV: Double,
        width: Double, height: Double, px: Double, py: Double,
    ): DoubleArray {
        var fx = target[0] - eye[0]
        var fy = target[1] - eye[1]
        var fz = target[2] - eye[2]
        val fl = sqrt(fx * fx + fy * fy + fz * fz)
        fx /= fl; fy /= fl; fz /= fl
        // droite = avant x haut(0,1,0)
        var rx = fy * 0.0 - fz * 1.0
        var ry = fz * 0.0 - fx * 0.0
        var rz = fx * 1.0 - fy * 0.0
        val rl = sqrt(rx * rx + ry * ry + rz * rz)
        rx /= rl; ry /= rl; rz /= rl
        // haut = droite x avant
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx
        val aspect = width / height
        val nx = (2.0 * px / width - 1.0) * tanV * aspect
        val ny = (1.0 - 2.0 * py / height) * tanV
        val dx = fx + rx * nx + ux * ny
        val dy = fy + ry * nx + uy * ny
        val dz = fz + rz * nx + uz * ny
        val dl = sqrt(dx * dx + dy * dy + dz * dz)
        return doubleArrayOf(dx / dl, dy / dl, dz / dl)
    }

    /** Produit de deux matrices 4x4 en colonnes (a * b), comme les attend Filament. */
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (col in 0..3) for (row in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + row] * b[col * 4 + k]
            r[col * 4 + row] = s
        }
        return r
    }

    /** Rotation de [deg] degrés autour de l'axe Y, matrice 4x4 en colonnes. */
    fun rotY(deg: Double): FloatArray {
        val a = Math.toRadians(deg)
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f,
        )
    }
}
