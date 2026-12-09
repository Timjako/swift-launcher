package lu.swift.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarRigTest {
    private fun v(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)

    private val open = CarRig.DOOR_OPEN_DEG

    @Test
    fun uneRaieDeCoteTouchePortiereGaucheFermee() {
        val p = CarRig.pick(v(3.0, 0.86, -0.3), v(-1.0, 0.0, 0.0), 0.0, 0.0, false, false)
        assertEquals(CarRig.Kind.DOOR_L, p.kind)
        // Le volume de la portière s'arrête à x = 0,868 + 0,20.
        assertEquals(3.0 - 1.068, p.distance, 1e-6)
    }

    @Test
    fun uneRaieDeCoteTouchePortiereDroiteFermee() {
        val p = CarRig.pick(v(-3.0, 0.86, -0.3), v(1.0, 0.0, 0.0), 0.0, 0.0, false, false)
        assertEquals(CarRig.Kind.DOOR_R, p.kind)
        assertEquals(3.0 - 1.068, p.distance, 1e-6)
    }

    @Test
    fun uneRaieAuDessusDeLaVoitureNeToucheRien() {
        val p = CarRig.pick(v(3.0, 2.2, -0.3), v(-1.0, 0.0, 0.0), 0.0, 0.0, true, true)
        assertEquals(CarRig.Kind.NONE, p.kind)
    }

    @Test
    fun uneRaieVersLeCoffreNeToucheAucunePortiere() {
        val p = CarRig.pick(v(0.0, 0.86, -4.0), v(0.0, 0.0, 1.0), 0.0, 0.0, false, false)
        assertEquals(CarRig.Kind.NONE, p.kind)
    }

    @Test
    fun laPortiereOuverteSEcarteDeSaPlaceEtLeSiegeDevientTouchable() {
        // Portière gauche ouverte : le rayon qui visait la portière fermée passe maintenant jusqu'au siège gauche.
        val ferme = CarRig.pick(v(3.0, 0.86, -0.3), v(-1.0, 0.0, 0.0), open, 0.0, true, false)
        assertEquals(CarRig.Kind.SEAT_L, ferme.kind)
        // Sans portière ouverte, le siège n'est pas touchable à travers la vitre.
        val sansOuverture = CarRig.pick(v(3.0, 0.86, -0.3), v(-1.0, 0.0, 0.0), 0.0, 0.0, false, false)
        assertEquals(CarRig.Kind.DOOR_L, sansOuverture.kind)
    }

    @Test
    fun laPortiereOuvertePeutEtreTouchereLaOuElleEst() {
        // Le bord arrière d'une portière gauche ouverte de 62° est vers x = 2,0 ; z = 0,15 environ.
        val p = CarRig.pick(v(4.0, 0.86, 0.15), v(-1.0, 0.0, 0.0), open, 0.0, true, false)
        assertEquals(CarRig.Kind.DOOR_L, p.kind)
        assertTrue(p.distance > 1.5 && p.distance < 3.0)
    }

    @Test
    fun laPortiereDroiteOuvreVersLaDroite() {
        val p = CarRig.pick(v(-4.0, 0.86, 0.15), v(1.0, 0.0, 0.0), 0.0, open, false, true)
        assertEquals(CarRig.Kind.DOOR_R, p.kind)
        val sens = CarRig.pick(v(-3.0, 0.86, -0.3), v(1.0, 0.0, 0.0), 0.0, open, false, true)
        assertEquals(CarRig.Kind.SEAT_R, sens.kind)
    }

    @Test
    fun lAngleDeLaPortiereGaucheEstNegatif() {
        assertEquals(-open, CarRig.doorAngle(CarRig.LEFT, open), 1e-9)
        assertEquals(open, CarRig.doorAngle(CarRig.RIGHT, open), 1e-9)
    }

    @Test
    fun leRayonDuCentreDeLEcranVaVersLaCible() {
        val eye = v(5.0, 1.0, 0.0)
        val target = v(0.0, 1.0, 0.0)
        val d = CarRig.screenRay(eye, target, 0.218, 1024.0, 600.0, 512.0, 300.0)
        assertEquals(-1.0, d[0], 1e-9)
        assertEquals(0.0, d[1], 1e-9)
        assertEquals(0.0, d[2], 1e-9)
    }

    @Test
    fun leCoinHautGaucheEstAGaucheEtEnHautDeLaVue() {
        // L'œil est devant la voiture (z > 0) et regarde vers -Z : la droite de l'écran est +X.
        val eye = v(0.0, 1.0, 5.0)
        val target = v(0.0, 1.0, 0.0)
        val d = CarRig.screenRay(eye, target, 0.218, 1024.0, 600.0, 0.0, 0.0)
        assertTrue("le coin gauche regarde vers -X", d[0] < 0.0)
        assertTrue("le coin haut regarde vers le haut", d[1] > 0.0)
        assertTrue(d[2] < 0.0)
        val droite = CarRig.screenRay(eye, target, 0.218, 1024.0, 600.0, 1024.0, 300.0)
        assertTrue("le bord droit regarde vers +X", droite[0] > 0.0)
    }

    @Test
    fun toucherLaPortiereAEcranFonctionneDeBoutEnBout() {
        // Caméra du côté gauche, à 8 m, qui regarde la voiture : le centre de la portière doit toucher la portière.
        val eye = v(8.0, 1.0, 0.0)
        val target = v(0.0, 0.78, 0.13)
        val milieuPortiere = v(0.868, 0.86, 0.2)
        // On cherche le pixel qui vise le milieu de la portière en balayant l'écran.
        var best = Double.MAX_VALUE
        var bx = 0.0
        var by = 0.0
        var x = 0.0
        while (x <= 1024.0) {
            var y = 0.0
            while (y <= 600.0) {
                val d = CarRig.screenRay(eye, target, 0.218, 1024.0, 600.0, x, y)
                val t = (milieuPortiere[0] - eye[0]) / d[0]
                val dy = eye[1] + d[1] * t - milieuPortiere[1]
                val dz = eye[2] + d[2] * t - milieuPortiere[2]
                val e = dy * dy + dz * dz
                if (e < best) {
                    best = e
                    bx = x
                    by = y
                }
                y += 4.0
            }
            x += 4.0
        }
        val d = CarRig.screenRay(eye, target, 0.218, 1024.0, 600.0, bx, by)
        val p = CarRig.pick(eye, d, 0.0, 0.0, false, false)
        assertEquals(CarRig.Kind.DOOR_L, p.kind)
    }

    @Test
    fun produitDeMatricesEtRotation() {
        val id = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        val r = CarRig.rotY(90.0)
        val m = CarRig.mul(id, r)
        // L'axe +Z devient +X.
        assertEquals(1f, m[8], 1e-6f)
        assertEquals(0f, m[10], 1e-6f)
        // Avec une translation de 3 en x devant la rotation, la translation reste sur la 4e colonne.
        val t = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 3f, 0f, 0f, 1f)
        val tr = CarRig.mul(t, r)
        assertEquals(3f, tr[12], 1e-6f)
        assertEquals(1f, tr[8], 1e-6f)
    }

    @Test
    fun lesYeuxSontAssisDevantLeDossierDuBonCote() {
        val g = CarRig.eye(CarRig.LEFT)
        val d = CarRig.eye(CarRig.RIGHT)
        assertTrue(g[0] > 0.0 && d[0] < 0.0)
        assertEquals(g[1], d[1], 1e-9)
        assertEquals(g[2], d[2], 1e-9)
    }
}
