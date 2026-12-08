package lu.swift.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemSink : TripSink {
    val saved = LinkedHashMap<Long, TripInfo>()
    val points = HashMap<Long, List<Pt>>()
    val dropped = ArrayList<Long>()

    override fun save(info: TripInfo, pts: List<Pt>) {
        saved[info.id] = info
        points[info.id] = pts
    }

    override fun drop(id: Long) {
        saved.remove(id)
        dropped.add(id)
    }

    val closed: List<TripInfo> get() = saved.values.filter { !it.open }
}

/** Une voiture simulée qui envoie une position par seconde. */
private class Sim(val engine: TripEngine, val reportSpeed: Boolean = true) {
    var t = 1_700_000_000_000L
    var lat = 49.61
    var lon = 6.13
    var alt = 300.0

    private fun fix(mps: Double, noiseM: Double = 0.0) {
        t += 1000
        engine.onFix(
            Fix(
                lat + noiseM / 111_195.0,
                lon,
                t,
                if (reportSpeed) mps.toFloat() else -1f,
                5f,
                alt,
            ),
        )
    }

    /** Roule droit vers le nord. */
    fun drive(mps: Double, seconds: Int, climbPerSecond: Double = 0.0, altNoise: Double = 0.0) {
        for (i in 0 until seconds) {
            lat += mps / 111_195.0
            alt += climbPerSecond
            val saved = alt
            if (altNoise != 0.0) alt += if (i % 2 == 0) altNoise else -altNoise
            fix(mps)
            alt = saved
        }
    }

    /** Arrêtée, avec un peu de bruit GPS. */
    fun stand(seconds: Int, noiseM: Double = 0.0) {
        for (i in 0 until seconds) fix(0.0, if (i % 2 == 0) noiseM else -noiseM)
    }
}

class TripEngineTest {

    private fun engine(sink: TripSink, endGap: Long = 5 * 60_000L) = TripEngine(sink, endGap)

    @Test
    fun drivingMakesATripOfTheRightLength() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 120)
        assertNotNull(e.live)
        assertTrue(e.live!!.open)
        sim.stand(6 * 60)
        assertNull(e.live)
        assertEquals(1, sink.closed.size)
        val t = sink.closed[0]
        assertEquals(15.0 * 119, t.meters, 15.0 * 119 * 0.02)
        assertEquals(119_000L, t.durationMs)
        assertEquals(119_000L, t.moveMs)
        assertEquals(54.0, t.maxKmh.toDouble(), 0.5)
        assertEquals(54.0, t.avgKmh, 1.0)
    }

    @Test
    fun aShortHopIsNotKept() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(10.0, 8)
        sim.stand(400)
        assertTrue(sink.closed.isEmpty())
        assertEquals(1, sink.dropped.size)
    }

    @Test
    fun gpsNoiseWhileParkedNeverStartsATrip() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.stand(1800, noiseM = 2.0)
        assertNull(e.live)
        assertTrue(sink.saved.isEmpty())
        assertTrue(sink.dropped.isEmpty())
    }

    @Test
    fun worksWhenTheGpsGivesNoSpeed() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e, reportSpeed = false)
        sim.drive(20.0, 100)
        sim.stand(6 * 60)
        assertEquals(1, sink.closed.size)
        assertEquals(20.0 * 99, sink.closed[0].meters, 20.0 * 99 * 0.03)
    }

    @Test
    fun aShortStopStaysInTheSameTrip() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 90)
        sim.stand(120)
        assertNotNull(e.live)
        sim.drive(15.0, 90)
        sim.stand(6 * 60)
        assertEquals(1, sink.closed.size)
        assertEquals(15.0 * 179, sink.closed[0].meters, 15.0 * 179 * 0.03)
    }

    @Test
    fun aLongStopMakesTwoTrips() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 90)
        sim.stand(10 * 60)
        sim.drive(15.0, 90)
        sim.stand(6 * 60)
        assertEquals(2, sink.closed.size)
        assertTrue(sink.closed[0].id != sink.closed[1].id)
    }

    @Test
    fun parkedWhileStillTrackingDoesNotCountTheWait() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 100)
        sim.stand(10 * 60, noiseM = 2.0)
        assertEquals(1, sink.closed.size)
        // La durée s'arrête au dernier mouvement, pas à la fin de l'attente.
        assertEquals(99_000L, sink.closed[0].durationMs)
        assertEquals(15.0 * 99, sink.closed[0].meters, 15.0 * 99 * 0.03)
    }

    @Test
    fun altitudeNoiseIsIgnoredButAClimbIsCounted() {
        val noisy = MemSink()
        val e1 = engine(noisy)
        Sim(e1).also {
            it.drive(15.0, 200, altNoise = 3.0)
            it.stand(6 * 60)
        }
        assertTrue(noisy.closed[0].up < 5)
        assertTrue(noisy.closed[0].down < 5)

        val climb = MemSink()
        val e2 = engine(climb)
        Sim(e2).also {
            it.drive(15.0, 200, climbPerSecond = 0.5)
            it.stand(6 * 60)
        }
        assertTrue("montée ${climb.closed[0].up}", climb.closed[0].up in 85..105)
        assertEquals(0, climb.closed[0].down)
    }

    @Test
    fun theTrackStaysShortOnLongTrips() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(25.0, 10_000)
        sim.stand(6 * 60)
        val id = sink.closed[0].id
        val pts = sink.points[id]!!
        assertTrue("points ${pts.size}", pts.size in 100..700)
        // La trace va du départ à l'arrivée.
        assertEquals(0, pts.first().sec)
        assertEquals(sink.closed[0].durationMs / 1000, pts.last().sec.toLong())
    }

    @Test
    fun aFreshOpenTripResumesAndAStaleOneIsClosed() {
        val sink = MemSink()
        val e = engine(sink)
        val now = 1_700_000_000_000L
        val info = TripInfo(now - 600_000L, now - 60_000L, 5000.0, 400_000L, 80f, 20, 10, true)
        e.resume(info, emptyList(), now)
        assertNotNull(e.live)
        assertEquals(5000.0, e.live!!.meters, 0.1)

        val sink2 = MemSink()
        val e2 = engine(sink2)
        val stale = TripInfo(now - 3_600_000L, now - 1_800_000L, 5000.0, 400_000L, 80f, 20, 10, true)
        e2.resume(stale, emptyList(), now)
        assertNull(e2.live)
        assertEquals(1, sink2.closed.size)
        assertEquals(false, sink2.closed[0].open)
    }

    @Test
    fun gpsGapsDoNotInventDistance() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 60)
        // Tunnel : plus de position pendant dix minutes, puis la voiture reparaît quinze kilomètres plus loin.
        sim.t += 10 * 60_000L
        sim.lat += 15_000.0 / 111_195.0
        sim.drive(15.0, 60)
        sim.stand(6 * 60)
        val total = sink.closed.sumOf { it.meters }
        assertTrue("distance $total", total < 3_000.0)
    }

    @Test
    fun aJumpOfTheGpsAddsNoDistance() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.drive(15.0, 60)
        // La position saute à plusieurs milliers de kilomètres, tout en annonçant 15 m/s.
        sim.lon += 100.0
        sim.drive(15.0, 60)
        sim.stand(6 * 60)
        val total = sink.closed.sumOf { it.meters }
        assertTrue("distance $total", total < 2_500.0)
    }

    @Test
    fun theFirstFixFarFromTheLastKnownOneDoesNotStartAFakeTrip() {
        val sink = MemSink()
        val e = engine(sink)
        val sim = Sim(e)
        sim.stand(3)
        sim.lon += 100.0
        sim.stand(600)
        assertNull(e.live)
        assertTrue(sink.saved.isEmpty())
    }
}
