package lu.swift.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import kotlinx.coroutines.withTimeoutOrNull

/** Nombre maximum de raccourcis dans la barre de gauche (le bouton de luminosité et le bouton de page en plus). */
const val MAX_BAR = 6

/** Ce qu'on est en train de déplacer : une appli de la grille ou un raccourci de la barre. */
class DragPayload(
    val key: String,
    val fromBar: Boolean,
    val ghost: @Composable () -> Unit,
)

/**
 * Glisser-déposer entre la grille des applis et la barre de gauche.
 * Les positions sont toutes en pixels de l'écran (« root »), pour comparer la grille et la barre.
 */
class DragController {
    var payload by mutableStateOf<DragPayload?>(null)
        private set
    var pos by mutableStateOf(Offset.Zero)
        private set

    /** Appli de la grille survolée (pour la mettre en évidence). */
    var hoverKey by mutableStateOf<String?>(null)
        private set

    /** Place d'insertion dans la barre, -1 si le doigt n'est pas au-dessus de la barre. */
    var barInsert by mutableIntStateOf(-1)
        private set

    /** Hauteur du trait d'insertion dans la barre. */
    var barLineY by mutableFloatStateOf(0f)
        private set

    /** Le doigt est au-dessus de la barre mais elle est pleine. */
    var barFull by mutableStateOf(false)
        private set

    val active: Boolean get() = payload != null

    val cells = mutableMapOf<String, LayoutCoordinates>()
    val slots = mutableMapOf<String, LayoutCoordinates>()
    var gridArea: LayoutCoordinates? = null
    var barArea: LayoutCoordinates? = null

    /** Raccourcis actuellement visibles dans la barre, dans l'ordre. Mis à jour par l'écran principal. */
    var barKeys: List<String> = emptyList()

    fun rect(c: LayoutCoordinates?): Rect? = if (c != null && c.isAttached) c.boundsInRoot() else null

    fun cellAt(p: Offset): String? =
        cells.entries.firstOrNull { rect(it.value)?.contains(p) == true }?.key

    fun slotAt(p: Offset): String? =
        slots.entries.firstOrNull { rect(it.value)?.contains(p) == true }?.key

    fun start(p: DragPayload, at: Offset) {
        payload = p
        pos = at
        update(at)
    }

    fun move(to: Offset) {
        pos = to
        update(to)
    }

    fun end() {
        payload = null
        hoverKey = null
        barInsert = -1
        barFull = false
    }

    private fun update(p: Offset) {
        val d = payload ?: return
        val bar = rect(barArea)
        val full = barKeys.size >= MAX_BAR && d.key !in barKeys
        val over = bar != null && bar.contains(p)
        barFull = over && full
        if (bar != null && over && !full) {
            val keys = barKeys.filter { it != d.key }
            val rects = keys.mapNotNull { rect(slots[it]) }
            var idx = 0
            rects.forEachIndexed { i, r -> if (r.center.y < p.y) idx = i + 1 }
            barInsert = idx
            barLineY = when {
                rects.isEmpty() -> bar.top + 100f
                idx <= 0 -> rects.first().top - 6f
                idx >= rects.size -> rects.last().bottom + 6f
                else -> (rects[idx - 1].bottom + rects[idx].top) / 2f
            }
            hoverKey = null
        } else {
            barInsert = -1
            hoverKey = if (d.fromBar) null else cellAt(p)?.takeIf { it != d.key }
        }
    }
}

/**
 * Appui long puis glissement. Les événements sont lus avant les enfants (passe « Initial ») :
 * tant que l'appui long n'a pas eu lieu, rien n'est consommé, donc les appuis brefs et le défilement
 * fonctionnent normalement ; après l'appui long, tout est consommé, donc ni la grille ni les pages ne bougent.
 */
@Composable
fun Modifier.longPressDrag(
    coordsOf: () -> LayoutCoordinates?,
    onStart: (Offset) -> Boolean,
    onMove: (Offset) -> Unit,
    onEnd: (completed: Boolean) -> Unit,
): Modifier {
    val coordsNow by rememberUpdatedState(coordsOf)
    val startNow by rememberUpdatedState(onStart)
    val moveNow by rememberUpdatedState(onMove)
    val endNow by rememberUpdatedState(onEnd)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop

            // On attend l'appui long : interrompu si le doigt se lève, bouge trop, ou si quelqu'un d'autre prend le geste.
            val interrupted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var stop = false
                while (!stop) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || change.isConsumed ||
                        (change.position - down.position).getDistance() > slop
                    ) {
                        stop = true
                    }
                }
                true
            }
            if (interrupted != null) return@awaitEachGesture

            val coords = coordsNow() ?: return@awaitEachGesture
            if (!coords.isAttached) return@awaitEachGesture
            if (!startNow(coords.localToRoot(down.position))) return@awaitEachGesture

            var completed = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val stillDown = change.pressed
                change.consume()
                if (coords.isAttached) moveNow(coords.localToRoot(change.position))
                if (!stillDown) {
                    completed = true
                    break
                }
            }
            endNow(completed)
        }
    }
}
