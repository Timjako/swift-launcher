package lu.swift.launcher

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Moteur des trajets : il reçoit des positions GPS et décide quand un trajet commence, quand il finit,
 * combien de kilomètres, de temps et de dénivelé il compte. Aucune dépendance à Android : il se teste sur un PC.
 */

/** Une position GPS. `speedMps` vaut -1 quand le GPS ne donne pas de vitesse, `accuracy` 0 quand elle est inconnue. */
class Fix(
    val lat: Double,
    val lon: Double,
    /** Heure de la position, en millisecondes (horloge de l'autoradio). */
    val timeMs: Long,
    val speedMps: Float = -1f,
    val accuracy: Float = 0f,
    val alt: Double = Double.NaN,
)

/** Un point de la trace d'un trajet : position, seconde depuis le départ, vitesse en km/h, altitude en mètres. */
class Pt(val lat: Double, val lon: Double, val sec: Int, val kmh: Int, val alt: Int) {
    companion object {
        const val NO_ALT = Int.MIN_VALUE
    }
}

/** Résumé d'un trajet. `id` est l'heure de départ. `end` est l'heure du dernier mouvement. */
data class TripInfo(
    val id: Long,
    val end: Long,
    val meters: Double,
    val moveMs: Long,
    val maxKmh: Float,
    val up: Int,
    val down: Int,
    val open: Boolean,
) {
    val durationMs: Long get() = max(0L, end - id)
    val avgKmh: Double get() = if (moveMs > 0) meters / (moveMs / 1000.0) * 3.6 else 0.0
}

/** Où le moteur range ses trajets. */
interface TripSink {
    /** Appelé régulièrement pendant un trajet (open = true), puis une dernière fois à la fin. */
    fun save(info: TripInfo, pts: List<Pt>)

    /** Trajet trop court pour être gardé. */
    fun drop(id: Long)
}

object Geo {
    /** Distance en mètres entre deux positions. */
    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}

class TripEngine(
    private val sink: TripSink,
    /** Un trajet se termine quand la voiture ne bouge plus depuis ce temps. */
    private val endGapMs: Long = 5 * 60_000L,
    /** Un trajet plus court n'est pas gardé. */
    private val minMeters: Double = 100.0,
    private val onChange: (TripInfo?) -> Unit = {},
) {
    private class Cur(val id: Long) {
        var meters = 0.0
        var moveMs = 0L
        var maxKmh = 0f
        var up = 0.0
        var down = 0.0
        var lastMoveMs = id
        var lastMoveFix: Fix? = null
        var smAlt = Double.NaN
        var refAlt = Double.NaN
        val pts = ArrayList<Pt>()
        var ptStep = 30.0
        var lastPtLat = 0.0
        var lastPtLon = 0.0
        var lastPtSec = -1000
        var lastSaveMs = 0L
    }

    private var cur: Cur? = null
    private var prev: Fix? = null
    private val streak = ArrayList<Fix>()

    /** Le trajet en cours, ou null. */
    val live: TripInfo? get() = cur?.let { info(it) }

    /** Copie de la trace du trajet en cours. */
    fun livePoints(): List<Pt> = cur?.let { ArrayList(it.pts) } ?: emptyList()

    private fun info(c: Cur, open: Boolean = true) = TripInfo(
        id = c.id,
        end = c.lastMoveMs,
        meters = c.meters,
        moveMs = c.moveMs,
        maxKmh = c.maxKmh,
        up = c.up.roundToInt(),
        down = c.down.roundToInt(),
        open = open,
    )

    /** Reprend un trajet enregistré avant un redémarrage de l'appli ou de l'autoradio, s'il est encore récent. */
    fun resume(info: TripInfo, pts: List<Pt>, nowMs: Long) {
        if (cur != null) return
        if (nowMs - info.end >= endGapMs) {
            finalize(info.copy(open = false), pts)
            return
        }
        val c = Cur(info.id)
        c.meters = info.meters
        c.moveMs = info.moveMs
        c.maxKmh = info.maxKmh
        c.up = info.up.toDouble()
        c.down = info.down.toDouble()
        c.lastMoveMs = info.end
        c.pts.addAll(pts)
        pts.lastOrNull()?.let {
            c.lastPtLat = it.lat
            c.lastPtLon = it.lon
            c.lastPtSec = it.sec
        }
        c.lastSaveMs = nowMs
        cur = c
        prev = null
        streak.clear()
        onChange(info(c))
    }

    fun onFix(f: Fix) {
        if (f.accuracy > 60f) return
        val p = prev
        prev = f
        if (p == null) return
        val dt = f.timeMs - p.timeMs
        if (dt <= 0L || dt > 120_000L) {
            streak.clear()
            tick(f.timeMs)
            return
        }
        val c = cur
        if (c != null) {
            step(c, p, f)
            if (f.timeMs - c.lastMoveMs >= endGapMs) {
                close()
            } else {
                if (f.timeMs - c.lastSaveMs >= 15_000L) {
                    c.lastSaveMs = f.timeMs
                    sink.save(info(c), ArrayList(c.pts))
                }
                onChange(info(c))
            }
            return
        }
        // Pas encore de trajet : il commence quand la voiture roule sur trois positions de suite.
        if (jumped(p, f)) {
            streak.clear()
            return
        }
        val kmh = speedMps(p, f) * 3.6
        if (kmh >= 6.0) {
            if (streak.isEmpty()) streak.add(p)
            streak.add(f)
            if (streak.size >= 4) {
                val first = streak[0]
                val n = Cur(first.timeMs)
                n.lastMoveFix = first
                addPoint(n, first, 0, first.alt)
                cur = n
                for (i in 1 until streak.size) step(n, streak[i - 1], streak[i])
                streak.clear()
                n.lastSaveMs = f.timeMs
                sink.save(info(n), ArrayList(n.pts))
                onChange(info(n))
            }
        } else {
            streak.clear()
        }
    }

    /** À appeler de temps en temps : ferme le trajet si la voiture ne bouge plus depuis assez longtemps. */
    fun tick(nowMs: Long) {
        val c = cur ?: return
        if (nowMs - c.lastMoveMs >= endGapMs) close()
    }

    /** Ferme le trajet maintenant. */
    fun close() {
        val c = cur ?: return
        cur = null
        streak.clear()
        val last = c.lastMoveFix
        if (last != null) {
            val sec = ((last.timeMs - c.id) / 1000).toInt()
            if (c.pts.isEmpty() || c.pts.last().sec < sec) addPoint(c, last, sec, last.alt)
        }
        finalize(info(c, open = false), c.pts)
        onChange(null)
    }

    private fun finalize(info: TripInfo, pts: List<Pt>) {
        if (info.meters < minMeters) sink.drop(info.id) else sink.save(info, ArrayList(pts))
    }

    /** Vitesse en m/s entre deux positions : celle du GPS, ou celle qu'on déduit si le GPS n'en donne pas. */
    private fun speedMps(p: Fix, f: Fix): Double {
        val dt = (f.timeMs - p.timeMs) / 1000.0
        if (dt <= 0.0) return 0.0
        val d = Geo.meters(p.lat, p.lon, f.lat, f.lon)
        val derived = d / dt
        val rep = f.speedMps
        return if (rep >= 0f) {
            // Une vitesse de zéro avec un déplacement net d'au moins 29 km/h : le GPS se trompe, on croit le déplacement.
            if (rep < 0.5f && derived > 8.0) derived else rep.toDouble()
        } else {
            // Pas de vitesse donnée : le bruit du GPS à l'arrêt ne doit pas compter comme du mouvement.
            if (d < max(5.0, f.accuracy.toDouble())) 0.0 else derived
        }
    }

    /** Position qui saute d'un point à un autre plus vite que n'importe quelle voiture (252 km/h) : erreur du GPS. */
    private fun jumped(p: Fix, f: Fix): Boolean {
        val dt = (f.timeMs - p.timeMs) / 1000.0
        return dt > 0.0 && Geo.meters(p.lat, p.lon, f.lat, f.lon) / dt > 70.0
    }

    private fun step(c: Cur, p: Fix, f: Fix) {
        val dtMs = f.timeMs - p.timeMs
        if (dtMs <= 0L) return
        if (jumped(p, f)) return
        val d = Geo.meters(p.lat, p.lon, f.lat, f.lon)
        val v = speedMps(p, f)
        val kmh = v * 3.6
        val rolling = kmh >= 3.0
        if (rolling && d >= 1.0 && v < 70.0) {
            c.meters += d
            c.moveMs += min(dtMs, 10_000L)
        }
        if (rolling) {
            c.lastMoveMs = f.timeMs
            c.lastMoveFix = f
            if (kmh < 250.0 && kmh > c.maxKmh) c.maxKmh = kmh.toFloat()
            updateAltitude(c, f.alt)
        }
        val sec = ((f.timeMs - c.id) / 1000).toInt()
        if (rolling) {
            val far = Geo.meters(c.lastPtLat, c.lastPtLon, f.lat, f.lon) >= c.ptStep
            if (c.pts.isEmpty() || far || sec - c.lastPtSec >= 30) addPoint(c, f, sec, f.alt, kmh)
        }
    }

    /** Le dénivelé compte seulement les variations nettes de l'altitude lissée : l'altitude GPS est très bruitée. */
    private fun updateAltitude(c: Cur, alt: Double) {
        if (alt.isNaN()) return
        if (c.smAlt.isNaN()) {
            c.smAlt = alt
            c.refAlt = alt
            return
        }
        c.smAlt += 0.15 * (alt - c.smAlt)
        val diff = c.smAlt - c.refAlt
        if (diff >= 4.0) {
            c.up += diff
            c.refAlt = c.smAlt
        } else if (diff <= -4.0) {
            c.down += -diff
            c.refAlt = c.smAlt
        }
    }

    private fun addPoint(c: Cur, f: Fix, sec: Int, alt: Double, kmh: Double = 0.0) {
        c.pts.add(
            Pt(
                lat = f.lat,
                lon = f.lon,
                sec = sec,
                kmh = kmh.roundToInt(),
                alt = if (alt.isNaN()) Pt.NO_ALT else alt.roundToInt(),
            ),
        )
        c.lastPtLat = f.lat
        c.lastPtLon = f.lon
        c.lastPtSec = sec
        // Trace trop longue : on garde un point sur deux et on espace les suivants.
        if (c.pts.size > 700) {
            val thin = ArrayList<Pt>(c.pts.size / 2 + 1)
            for (i in c.pts.indices) if (i % 2 == 0 || i == c.pts.lastIndex) thin.add(c.pts[i])
            c.pts.clear()
            c.pts.addAll(thin)
            c.ptStep *= 2
        }
    }
}
