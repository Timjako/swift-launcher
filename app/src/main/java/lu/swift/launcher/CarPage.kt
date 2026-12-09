package lu.swift.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val CAR_BACK = "M15 5l-7 7 7 7"

/**
 * La voiture en page entière. Un doigt tourne, deux doigts montent ou descendent, le pincement zoome ;
 * un appui sur une portière l'ouvre ; portière ouverte, un appui sur le siège y assoit la caméra, qui tourne alors
 * sur place comme une tête, dirigée par un seul doigt dans tous les sens. Le bouton en haut à gauche (et la touche Retour) sort du siège, puis ferme la page.
 */
@Composable
fun CarPage(pal: Pal, car: Car3D, onClose: () -> Unit) {
    val inside = car.seat != 0
    BackHandler {
        if (car.seat != 0) car.leave() else onClose()
    }
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    val alpha by animateFloatAsState(if (opened) 1f else 0f, tween(220), label = "carPage")

    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        Car3DView(car, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().carTouch(car) { car.tap(it.x, it.y) })
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 24.dp, top = 24.dp)
                .size(56.dp)
                .tap { if (car.seat != 0) car.leave() else onClose() }
                .clip(CircleShape)
                .background(pal.pop)
                .semantics { contentDescription = if (inside) "Sortir de la voiture" else "Fermer la voiture" },
            contentAlignment = Alignment.Center,
        ) { Glyph(CAR_BACK, pal.ink, 28.dp, 2.4f) }
    }
}
