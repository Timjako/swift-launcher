package lu.swift.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

// ---------------------------------------------------------------- Pictogrammes (grille 24 x 24)

private const val ROUTE =
    "M6 20a2.2 2.2 0 1 0 0-4.4a2.2 2.2 0 1 0 0 4.4z M18 8.4a2.2 2.2 0 1 0 0-4.4a2.2 2.2 0 1 0 0 4.4z " +
        "M8.2 17.8h6.3a3.2 3.2 0 0 0 0-6.4h-5a3.2 3.2 0 0 1 0-6.4h6.3"
private const val CLOCK = "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16z M12 8v4.5l3 2"
private const val BACK = "M15 5l-7 7 7 7"
private const val ARROW_UP = "M12 19V5 M6 11l6-6 6 6"
private const val ARROW_DOWN = "M12 5v14 M6 13l6 6 6-6"
internal const val ROUTE_GLYPH = ROUTE

private val Amber = Color(0xFFFFB02E)
private val Sky = Color(0xFF3DA5FF)
private val Alert = Color(0xFFFF453A)
private val French = Locale("fr", "FR")

// ---------------------------------------------------------------- Mise en forme

private fun distNum(meters: Double, miles: Boolean): String =
    String.format(French, "%.1f", if (miles) meters / 1609.344 else meters / 1000.0)

private fun distUnit(miles: Boolean) = if (miles) "mi" else "km"

private fun fmtDist(meters: Double, miles: Boolean) = distNum(meters, miles) + " " + distUnit(miles)

private fun fmtSpeed(kmh: Double, miles: Boolean): String =
    String.format(French, "%.0f", if (miles) kmh / 1.609344 else kmh) + if (miles) " mph" else " km/h"

/** 14 h 48 min, ou 48 min quand il n'y a pas une heure. */
private fun fmtHm(ms: Long): String {
    val total = ms / 60_000L
    val h = total / 60
    val m = total % 60
    return if (h > 0) "$h h ${String.format(French, "%02d", m)} min" else "$m min"
}

/** 01:06:43 */
private fun fmtClock(ms: Long): String {
    val s = ms / 1000L
    return String.format(French, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}

private fun fmtDate(t: Long): String = SimpleDateFormat("d MMM yyyy · HH:mm", French).format(Date(t))

private fun fmtHour(t: Long): String = SimpleDateFormat("HH:mm", French).format(Date(t))

private class Totals(val meters: Double, val ms: Long, val up: Int, val down: Int, val count: Int)

private fun totals(list: List<TripInfo>, live: TripInfo?, withBase: Boolean): Totals {
    val all = if (live != null) list + live else list
    var meters = all.sumOf { it.meters }
    var ms = all.sumOf { it.durationMs }
    var up = all.sumOf { it.up }
    var down = all.sumOf { it.down }
    var count = all.size
    if (withBase) {
        meters += TripBase.METERS
        ms += TripBase.MS
        up += TripBase.UP
        down += TripBase.DOWN
        count += TripBase.COUNT
    }
    return Totals(meters, ms, up, down, count)
}

// ---------------------------------------------------------------- Écran des trajets

/** Les trajets : totaux, historique, et le détail d'un trajet avec son tracé. */
@Composable
fun TripsScreen(pal: Pal, prefs: Prefs, onClose: () -> Unit) {
    var miles by remember { mutableStateOf(prefs.miles) }
    var baseOn by remember { mutableStateOf(prefs.tripBaseOn) }
    var settings by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<Long?>(null) }

    val list = Trips.list
    val live = Trips.live

    BackHandler {
        when {
            settings -> settings = false
            openId != null -> openId = null
            else -> onClose()
        }
    }

    val detail = openId?.let { id -> if (live?.id == id) live else list.firstOrNull { it.id == id } }

    Box(Modifier.fillMaxSize()) {
        if (detail != null) {
            DetailView(pal, detail, miles, onBack = { openId = null }, onDelete = {
                Trips.delete(detail.id)
                openId = null
            })
        } else {
            Row(
                Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 28.dp, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                SummaryPanel(
                    Modifier.weight(1f).fillMaxHeight(),
                    pal, totals(list, live, baseOn), baseOn, miles,
                ) { settings = true }
                HistoryPanel(
                    Modifier.weight(1.05f).fillMaxHeight(),
                    pal, live, list, baseOn, miles,
                ) { openId = it }
            }
        }
        if (settings) {
            SettingsPanel(
                pal, miles, baseOn,
                onMiles = {
                    miles = it
                    prefs.miles = it
                },
                onBase = {
                    baseOn = it
                    prefs.tripBaseOn = it
                },
                onClose = { settings = false },
            )
        }
    }
}

private fun panelShape() = RoundedCornerShape(28.dp)

@Composable
private fun SummaryPanel(
    modifier: Modifier,
    pal: Pal,
    t: Totals,
    baseOn: Boolean,
    miles: Boolean,
    onSettings: () -> Unit,
) {
    Column(
        modifier.clip(panelShape()).background(pal.tile).border(1.dp, pal.hair, panelShape()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("Itinéraire total", modifier = Modifier.weight(1f), style = ts(pal.ink, 24, FontWeight.SemiBold))
            Box(
                Modifier.size(48.dp).tap(onSettings).clip(CircleShape).background(pal.ink.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) { Glyph(SLIDERS, pal.ink, 26.dp, 1.8f) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(Modifier.weight(1f), pal, CLOCK, "Temps", fmtHm(t.ms))
            StatTile(Modifier.weight(1f), pal, ROUTE, "Distance totale", fmtDist(t.meters, miles))
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            CarView(pal, false, Color.White, 0, Modifier.fillMaxWidth().aspectRatio(460f / 196f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MiniStat(pal, ARROW_DOWN, "${t.down} m", "Dénivelé −")
            MiniStat(pal, ARROW_UP, "${t.up} m", "Dénivelé +")
            MiniStat(pal, ROUTE, "${t.count}", "Trajets")
        }
    }
}

@Composable
private fun StatTile(modifier: Modifier, pal: Pal, glyph: String, label: String, value: String) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(pal.ink.copy(alpha = 0.07f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(glyph, Amber, 24.dp, 1.9f)
            BasicText(label, style = ts(pal.dim, 15), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicText(value, style = ts(pal.ink, 24, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MiniStat(pal: Pal, glyph: String, value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Glyph(glyph, Amber, 20.dp, 2.2f)
            BasicText(value, style = ts(pal.ink, 24, FontWeight.SemiBold), maxLines = 1)
        }
        BasicText(label, style = ts(pal.dim, 14), maxLines = 1)
    }
}

@Composable
private fun HistoryPanel(
    modifier: Modifier,
    pal: Pal,
    live: TripInfo?,
    list: List<TripInfo>,
    baseOn: Boolean,
    miles: Boolean,
    onOpen: (Long) -> Unit,
) {
    Column(
        modifier.clip(panelShape()).background(pal.tile).border(1.dp, pal.hair, panelShape()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("Historique", modifier = Modifier.weight(1f), style = ts(pal.ink, 24, FontWeight.SemiBold))
            val n = list.size + if (live != null) 1 else 0
            if (n > 0) BasicText(if (n == 1) "1 trajet" else "$n trajets", style = ts(pal.dim, 15))
        }
        if (live == null && list.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Glyph(ROUTE, pal.dim, 56.dp, 1.4f)
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "Aucun trajet enregistré pour l'instant",
                    style = ts(pal.ink, 20, FontWeight.SemiBold, align = TextAlign.Center),
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    "Chaque trajet est noté avec le GPS de l'autoradio dès que la voiture roule : distance, durée, tracé.",
                    modifier = Modifier.width(340.dp),
                    style = ts(pal.dim, 15, align = TextAlign.Center),
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (live != null) item(key = "live") { TripRow(pal, live, miles) { onOpen(live.id) } }
                items(list, key = { it.id }) { t -> TripRow(pal, t, miles) { onOpen(t.id) } }
                if (baseOn) item(key = "base") { BaseRow(pal, miles) }
            }
        }
    }
}

@Composable
private fun TripRow(pal: Pal, t: TripInfo, miles: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .tap(onClick)
            .clip(RoundedCornerShape(20.dp))
            .background(if (t.open) Amber.copy(alpha = 0.16f) else pal.ink.copy(alpha = 0.06f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(Squircle).background(pal.ink.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) { Glyph(ROUTE, if (t.open) Amber else pal.ink, 30.dp, 1.8f) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    distNum(t.meters, miles),
                    modifier = Modifier.alignByBaseline(),
                    style = ts(pal.ink, 30, FontWeight.SemiBold),
                    maxLines = 1,
                )
                BasicText(distUnit(miles), modifier = Modifier.alignByBaseline(), style = ts(pal.dim, 15))
            }
            BasicText(
                if (t.open) "En cours · départ à ${fmtHour(t.id)}" else fmtDate(t.id),
                style = ts(if (t.open) Amber else pal.dim, 14),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(CLOCK, Amber, 22.dp, 2f)
            BasicText(fmtClock(t.durationMs), style = ts(pal.ink, 20, FontWeight.SemiBold), maxLines = 1)
        }
    }
}

/** Ligne de fin de liste : ce que l'accueil d'origine avait déjà compté. */
@Composable
private fun BaseRow(pal: Pal, miles: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { Glyph(HOUSE_GLYPH, pal.dim, 28.dp, 1.6f) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText("Avant Swift Launcher", style = ts(pal.ink, 17, FontWeight.SemiBold))
            BasicText(
                "${fmtDist(TripBase.METERS, miles)} · ${fmtHm(TripBase.MS)} · ${TripBase.COUNT} trajets, comptés par l'ancien accueil",
                style = ts(pal.dim, 14),
                maxLines = 2,
            )
        }
    }
}

private const val HOUSE_GLYPH = "M4 11l8-7 8 7 M6 10v10h12V10 M10 20v-6h4v6"

// ---------------------------------------------------------------- Détail d'un trajet

@Composable
private fun DetailView(pal: Pal, t: TripInfo, miles: Boolean, onBack: () -> Unit, onDelete: () -> Unit) {
    val loaded by produceState<List<Pt>?>(null, t.id, t.open) {
        value = if (t.open) null else withContext(Dispatchers.IO) { Trips.points(t.id) }
    }
    val pts = if (t.open) Trips.livePoints() else (loaded ?: emptyList())
    var confirm by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 28.dp, bottom = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(
            Modifier.weight(1.3f).fillMaxHeight().clip(panelShape()).background(pal.tile)
                .border(1.dp, pal.hair, panelShape()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(48.dp).tap(onBack).clip(CircleShape).background(pal.ink.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) { Glyph(BACK, pal.ink, 26.dp, 2.2f) }
                BasicText(
                    if (t.open) "Trajet en cours" else fmtDate(t.id),
                    modifier = Modifier.weight(1f),
                    style = ts(pal.ink, 24, FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
            if (pts.size >= 2) {
                RouteTrace(pts, Modifier.fillMaxWidth().weight(1f))
                SpeedGraph(pal, pts, Modifier.fillMaxWidth().height(86.dp))
            } else {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    BasicText(
                        if (t.open) "Le tracé apparaît dès que la voiture a roulé un peu." else "Pas de tracé pour ce trajet.",
                        style = ts(pal.dim, 17, align = TextAlign.Center),
                    )
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(panelShape()).background(pal.tile)
                .border(1.dp, pal.hair, panelShape()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatRow(pal, "Distance", fmtDist(t.meters, miles), "Durée", fmtClock(t.durationMs))
            StatRow(pal, "En mouvement", fmtHm(t.moveMs), "Vitesse moyenne", fmtSpeed(t.avgKmh, miles))
            StatRow(pal, "Vitesse max", fmtSpeed(t.maxKmh.toDouble(), miles), "Dénivelé", "↑ ${t.up} m  ↓ ${t.down} m")
            StatRow(pal, "Départ", fmtHour(t.id), "Arrivée", if (t.open) "En cours" else fmtHour(t.end))
            Spacer(Modifier.weight(1f))
            if (!t.open) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .tap {
                            if (confirm) {
                                onDelete()
                            } else {
                                confirm = true
                            }
                        }
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (confirm) Alert else Alert.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (confirm) "Appuie encore pour supprimer" else "Supprimer ce trajet",
                        style = ts(if (confirm) Color.White else Alert, 17, FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatRow(pal: Pal, labelA: String, valueA: String, labelB: String, valueB: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Stat(Modifier.weight(1f), pal, labelA, valueA)
        Stat(Modifier.weight(1f), pal, labelB, valueB)
    }
}

@Composable
private fun Stat(modifier: Modifier, pal: Pal, label: String, value: String) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(label, style = ts(pal.dim, 14), maxLines = 1)
        BasicText(value, style = ts(pal.ink, 24, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Le tracé du trajet, de bleu (lent) à ambre (rapide), départ en vert, arrivée en rouge. Pas de fond de carte. */
@Composable
private fun RouteTrace(pts: List<Pt>, modifier: Modifier) {
    Canvas(modifier) {
        if (pts.size < 2) return@Canvas
        val minLat = pts.minOf { it.lat }
        val maxLat = pts.maxOf { it.lat }
        val minLon = pts.minOf { it.lon }
        val maxLon = pts.maxOf { it.lon }
        val kx = cos(Math.toRadians((minLat + maxLat) / 2))
        val spanX = max((maxLon - minLon) * kx, 1e-9)
        val spanY = max(maxLat - minLat, 1e-9)
        val pad = 28.dp.toPx()
        val s = min((size.width - 2 * pad) / spanX, (size.height - 2 * pad) / spanY)
        val ox = (size.width - spanX * s) / 2.0
        val oy = (size.height - spanY * s) / 2.0
        fun at(p: Pt) = Offset((ox + (p.lon - minLon) * kx * s).toFloat(), (oy + (maxLat - p.lat) * s).toFloat())
        val top = max(pts.maxOf { it.kmh }, 30).toFloat()
        for (i in 1 until pts.size) {
            val k = (pts[i].kmh / top).coerceIn(0f, 1f)
            drawLine(lerp(Sky, Amber, k), at(pts[i - 1]), at(pts[i]), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        val a = at(pts.first())
        val b = at(pts.last())
        drawCircle(Color.White, 10.dp.toPx(), a)
        drawCircle(Color(0xFF34C759), 7.dp.toPx(), a)
        drawCircle(Color.White, 10.dp.toPx(), b)
        drawCircle(Alert, 7.dp.toPx(), b)
    }
}

/** La vitesse au fil du trajet. */
@Composable
private fun SpeedGraph(pal: Pal, pts: List<Pt>, modifier: Modifier) {
    Canvas(modifier) {
        if (pts.size < 2) return@Canvas
        val tMax = max(pts.last().sec, 1).toFloat()
        val vMax = max(pts.maxOf { it.kmh }, 30).toFloat()
        val line = Path()
        val fill = Path()
        pts.forEachIndexed { i, p ->
            val x = p.sec / tMax * size.width
            val y = size.height - (p.kmh / vMax) * (size.height - 6.dp.toPx()) - 2.dp.toPx()
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(pts.last().sec / tMax * size.width, size.height)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(Amber.copy(alpha = 0.45f), Amber.copy(alpha = 0f))))
        drawPath(line, Amber, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(pal.ink.copy(alpha = 0.2f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
    }
}

// ---------------------------------------------------------------- Réglages

@Composable
private fun SettingsPanel(
    pal: Pal,
    miles: Boolean,
    baseOn: Boolean,
    onMiles: (Boolean) -> Unit,
    onBase: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    // Un appui en dehors du panneau le referme.
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier
                .width(560.dp)
                .clip(shape)
                .background(pal.pop)
                .border(1.dp, pal.hair, shape)
                .swallowTaps()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            BasicText("Réglages des trajets", style = ts(pal.ink, 24, FontWeight.SemiBold))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("Unités", modifier = Modifier.weight(1f), style = ts(pal.ink, 18))
                Choice(pal, "Kilomètres", !miles) { onMiles(false) }
                Spacer(Modifier.width(8.dp))
                Choice(pal, "Miles", miles) { onMiles(true) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText("Compter les trajets d'avant", style = ts(pal.ink, 18))
                    BasicText(
                        "${fmtDist(TripBase.METERS, miles)} déjà comptés par l'ancien accueil",
                        style = ts(pal.dim, 14),
                    )
                }
                Choice(pal, "Oui", baseOn) { onBase(true) }
                Spacer(Modifier.width(8.dp))
                Choice(pal, "Non", !baseOn) { onBase(false) }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .tap {
                        if (confirmClear) {
                            Trips.clear()
                            confirmClear = false
                        } else {
                            confirmClear = true
                        }
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (confirmClear) Alert else Alert.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (confirmClear) "Appuie encore pour tout effacer" else "Effacer les trajets enregistrés",
                    style = ts(if (confirmClear) Color.White else Alert, 17, FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun Choice(pal: Pal, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(42.dp)
            .tap(onClick)
            .clip(RoundedCornerShape(21.dp))
            .background(if (selected) pal.ink else pal.ink.copy(alpha = 0.08f))
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ts(if (selected) pal.onAccent else pal.ink, 16, FontWeight.SemiBold))
    }
}
