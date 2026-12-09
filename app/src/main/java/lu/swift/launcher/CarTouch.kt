package lu.swift.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Les gestes sur la voiture :
 * - un doigt qui glisse : la voiture tourne (jamais de changement de hauteur) ; assis dans la voiture,
 *   le doigt dirige la tête dans tous les sens ;
 * - deux doigts qui glissent vers le haut ou le bas : la caméra monte ou descend (jamais de rotation) ;
 * - deux doigts qui s'écartent ou se rapprochent : zoom (assis : champ de vision) ;
 * - un appui bref, sans glisser : [onTap] avec la position du doigt.
 *
 * Tous les mouvements sont consommés : le doigt posé sur la voiture ne change jamais la page de l'accueil.
 */
fun Modifier.carTouch(car: Car3D, onTap: (Offset) -> Unit): Modifier = pointerInput(car, onTap) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        car.touchStart()

        var travelled = 0f          // distance parcourue par le premier doigt
        var turning = false         // un seul doigt, au-delà du seuil : la voiture tourne
        var multi = false           // deux doigts ou plus ont été posés : plus de rotation jusqu'à la fin
        var prevCentroidY = 0f
        var prevSpan = 0f
        var prevCount = 0
        var lastTime = down.uptimeMillis

        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }

            if (pressed.size >= 2) {
                multi = true
                val a = pressed[0]
                val b = pressed[1]
                val cy = (a.position.y + b.position.y) / 2f
                val span = hypot(a.position.x - b.position.x, a.position.y - b.position.y)
                if (prevCount >= 2 && prevSpan > 1f) {
                    car.tilt(cy - prevCentroidY)
                    // Un pincement de moins d'un pixel n'est que du bruit.
                    if (abs(span - prevSpan) >= 1f) car.pinch(span / prevSpan)
                }
                prevCentroidY = cy
                prevSpan = span
            } else if (pressed.size == 1 && !multi) {
                val c = pressed[0]
                val delta = c.positionChange()
                travelled += hypot(delta.x, delta.y)
                if (!turning && travelled > slop) turning = true
                if (turning) car.turn(delta.x, delta.y)
            }
            prevCount = pressed.size
            event.changes.forEach {
                lastTime = it.uptimeMillis
                it.consume()
            }
        } while (event.changes.any { it.pressed })

        car.touchEnd()
        // Un appui : un seul doigt, qui n'a pas glissé, levé assez vite.
        if (!multi && !turning && travelled <= slop && lastTime - down.uptimeMillis < TAP_MAX_MS) onTap(down.position)
    }
}

private const val TAP_MAX_MS = 600L
