package lu.swift.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Palettes

class Pal(
    val ink: Color,
    val dim: Color,
    val tile: Color,
    val hair: Color,
    val bar: Color,
    val pop: Color,
    val onAccent: Color,
    val veil: Color,
    val bodyA: Color,
    val bodyB: Color,
    val bodyC: Color,
    val glassA: Color,
    val glassB: Color,
)

val NightPal = Pal(
    ink = Color(0xFFF5F6F8),
    dim = Color(0xFFF5F6F8).copy(alpha = 0.68f),
    tile = Color.White.copy(alpha = 0.08f),
    hair = Color.White.copy(alpha = 0.08f),
    bar = Color.White.copy(alpha = 0.05f),
    pop = Color(0xE0182032),
    onAccent = Color(0xFF0B0D14),
    veil = Color(0xFF040810).copy(alpha = 0.22f),
    bodyA = Color(0xFF6A7391),
    bodyB = Color(0xFF3A4158),
    bodyC = Color(0xFF232838),
    glassA = Color(0xFF9FB4D8),
    glassB = Color(0xFF1A2234),
)

val DayPal = Pal(
    ink = Color(0xFF14171C),
    dim = Color(0xFF14171C).copy(alpha = 0.7f),
    tile = Color.White.copy(alpha = 0.5f),
    hair = Color(0xFF14171C).copy(alpha = 0.08f),
    bar = Color.White.copy(alpha = 0.38f),
    pop = Color.White.copy(alpha = 0.92f),
    onAccent = Color(0xFFF8F9FB),
    veil = Color.Transparent,
    bodyA = Color(0xFFD6DCEA),
    bodyB = Color(0xFFA4ADC2),
    bodyC = Color(0xFF7D869C),
    glassA = Color(0xFFC3D3EE),
    glassB = Color(0xFF56627C),
)

// ---------------------------------------------------------------- Pictogrammes (grille 24 x 24)

private const val SUN = "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z M12 2.5v2.2 M12 19.3v2.2 M2.5 12h2.2 M19.3 12h2.2 M5.3 5.3l1.6 1.6 M17.1 17.1l1.6 1.6 M18.7 5.3l-1.6 1.6 M6.9 17.1l-1.6 1.6"
private const val SUN_SMALL = "M12 8.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z M12 3v2 M12 19v2 M3 12h2 M19 12h2"
private const val PHONE = "M8 2.5h8a1.5 1.5 0 0 1 1.5 1.5v16a1.5 1.5 0 0 1-1.5 1.5H8A1.5 1.5 0 0 1 6.5 20V4A1.5 1.5 0 0 1 8 2.5z M10.5 18.5h3"
internal const val SLIDERS = "M4 7h10 M18 7h2 M4 17h2 M10 17h10 M16 5a2 2 0 1 0 0 4a2 2 0 1 0 0-4z M8 15a2 2 0 1 0 0 4a2 2 0 1 0 0-4z"
private const val HOUSE = "M4 11l8-7 8 7 M6 10v10h12V10 M10 20v-6h4v6"
private const val NOTE = "M9 18V6l10-2v12 M6.5 15.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z M16.5 13.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z"
private const val PREV = "M6.5 5v14 M18 5.5v13L9 12z"
private const val NEXT = "M17.5 5v14 M6 5.5v13l9-6.5z"
private const val PLAY = "M8 5.5v13l11-6.5z"
private const val PAUSE = "M8.5 5.5v13 M15.5 5.5v13"
private const val POWER = "M12 3v9 M6.6 6.8a8 8 0 1 0 10.8 0"
private const val MINUS = "M6 12h12"
private const val DOWNLOAD = "M12 4v10 M7.5 10.5L12 15l4.5-4.5 M5 19h14"
private const val PENCIL = "M4 20l1-4L16.5 4.5a2 2 0 0 1 3 3L8 19z M14.5 6.5l3 3"
private const val CHECK = "M5 12.5l4.5 4.5L19 7.5"
private const val SHIELD = "M12 3l7 3v5c0 5-3 8.5-7 10-4-1.5-7-5-7-10V6z M9 12l2 2 4-4"
private const val UNDO = "M4 12a8 8 0 1 0 2.6-5.9 M4 4v5h5"

@Composable
internal fun Glyph(
    d: String,
    color: Color,
    size: Dp,
    stroke: Float = 1.7f,
    fill: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val path = remember(d) {
        try { PathParser().parsePathString(d).toPath() } catch (e: Throwable) { androidx.compose.ui.graphics.Path() }
    }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, s, Offset.Zero) {
            if (fill) drawPath(path, color, style = Fill)
            drawPath(
                path,
                color,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
private fun GridGlyph(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val pts = listOf(6f, 12f, 18f)
        for (y in pts) for (x in pts) drawCircle(color, radius = 2f * s, center = Offset(x * s, y * s))
    }
}

// ---------------------------------------------------------------- Petits outils

internal fun ts(
    color: Color,
    size: Int,
    weight: FontWeight = FontWeight.Medium,
    lineHeight: TextUnit = TextUnit.Unspecified,
    align: TextAlign = TextAlign.Start,
) = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = weight,
    lineHeight = lineHeight,
    textAlign = align,
)

/** Appui avec un léger effet de pression, sans ondulation. */
@Composable
internal fun Modifier.tap(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.94f else 1f, tween(90), label = "press")
    return this
        .graphicsLayer {
            scaleX = s
            scaleY = s
        }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

/** Absorbe les appuis : ils ne traversent pas jusqu'au fond qui referme le réglage. */
internal fun Modifier.swallowTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

private val Swatches = listOf(
    "Blanc" to 0xFFFFFFFF,
    "Bleu" to 0xFF3DA5FF,
    "Cyan" to 0xFF35E0D0,
    "Vert" to 0xFF4AE27C,
    "Ambre" to 0xFFFFB02E,
    "Rouge" to 0xFFFF4D4D,
    "Violet" to 0xFFA47BFF,
)

internal val Squircle = RoundedCornerShape(percent = 22)

// ---------------------------------------------------------------- Écran principal

@Composable
fun LauncherScreen(
    prefs: Prefs,
    apps: List<AppEntry>,
    media: MediaWatcher,
    speed: Int,
    systemDark: Boolean,
    homeTick: Int,
    onLaunch: (AppEntry) -> Unit,
    onCarLink: () -> Unit,
    onSettings: () -> Unit,
    updater: Updater,
    onOldHome: () -> Unit,
    autoSub: String,
    autoLevel: Int,
    onAutoStart: () -> Unit,
    guardSub: String,
    guardLevel: Int,
    onGuard: () -> Unit,
    onBrightness: (Float) -> Unit,
) {
    var themeSel by remember { mutableStateOf(prefs.theme) }
    val dark = when (themeSel) {
        "jour" -> false
        "nuit" -> true
        else -> systemDark
    }
    val pal = if (dark) NightPal else DayPal

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val progress = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)

    var showBright by remember { mutableStateOf(false) }
    var showGlow by remember { mutableStateOf(false) }
    var showTrips by remember { mutableStateOf(false) }
    var showMusicPick by remember { mutableStateOf(false) }
    var glowOn by remember { mutableStateOf(prefs.glowOn) }
    var glowColor by remember { mutableStateOf(Color(prefs.glowColor)) }
    var glowLevel by remember { mutableIntStateOf(prefs.glowLevel) }
    var bright by remember { mutableIntStateOf(prefs.brightness) }

    // Raccourcis de la barre de gauche et glisser-déposer.
    val drag = remember { DragController() }
    var bar by remember { mutableStateOf(prefs.bar) }
    fun setBar(v: List<String>) {
        val clean = v.distinct().take(MAX_BAR)
        bar = clean
        prefs.bar = clean
    }
    val byKey = remember(apps) { apps.associateBy { it.key } }
    val barItems = remember(bar, byKey) { resolveBar(bar, byKey) }
    SideEffect { drag.barKeys = barItems.map { it.key } }

    val dayAlpha by animateFloatAsState(if (dark) 0f else 1f, tween(400), label = "day")

    // L'appli de musique choisie, retrouvée parmi les applis installées.
    val musicApp = remember(apps, media.appKey) { apps.firstOrNull { it.key == media.appKey } }

    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            showBright = false
            showGlow = false
            showTrips = false
            showMusicPick = false
            pager.animateScrollToPage(0)
        }
    }

    BackHandler(enabled = showMusicPick || showBright || showGlow || pager.currentPage == 1) {
        when {
            showMusicPick -> showMusicPick = false
            showBright -> showBright = false
            showGlow -> showGlow = false
            else -> scope.launch { pager.animateScrollToPage(0) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0B1220))) {
        Wallpaper(R.drawable.wp_night, 1f, progress)
        Wallpaper(R.drawable.wp_day, dayAlpha, progress)
        Box(Modifier.fillMaxSize().background(pal.veil))

        Row(Modifier.fillMaxSize()) {
            SideBar(
                pal = pal,
                progress = progress,
                brightOpen = showBright,
                onBright = { showBright = !showBright },
                items = barItems,
                drag = drag,
                onTapItem = { item ->
                    when (item.key) {
                        "sys:carlink" -> onCarLink()
                        "sys:settings" -> onSettings()
                        else -> byKey[item.key]?.let(onLaunch)
                    }
                },
                onBarChange = { setBar(it) },
                onTogglePage = {
                    if (showTrips) {
                        showTrips = false
                    } else {
                        scope.launch { pager.animateScrollToPage(if (pager.currentPage == 0) 1 else 0) }
                    }
                },
            )
            if (showTrips) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    TripsScreen(pal, prefs) { showTrips = false }
                }
            } else HorizontalPager(
                state = pager,
                userScrollEnabled = !showGlow && !drag.active,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { page ->
                if (page == 0) {
                    HomePage(
                        pal = pal,
                        showGlow = showGlow,
                        glowOn = glowOn,
                        glowColor = glowColor,
                        glowLevel = glowLevel,
                        onToggleGlow = { showGlow = !showGlow },
                        onPower = {
                            glowOn = !glowOn
                            prefs.glowOn = glowOn
                        },
                        onColor = {
                            glowColor = it
                            glowOn = true
                            prefs.glowColor = it.toArgb()
                            prefs.glowOn = true
                        },
                        onLevel = {
                            glowLevel = it
                            glowOn = true
                            prefs.glowLevel = it
                            prefs.glowOn = true
                        },
                        media = media,
                        speed = speed,
                        musicApp = musicApp,
                        onMusicOpen = {
                            val app = musicApp
                            if (app != null) onLaunch(app) else showMusicPick = true
                        },
                        onMusicPick = { showMusicPick = true },
                        trip = Trips.live,
                        onTrips = { showTrips = true },
                    )
                } else {
                    AppsPage(
                        pal = pal,
                        apps = apps,
                        prefs = prefs,
                        updater = updater,
                        onLaunch = onLaunch,
                        onOldHome = onOldHome,
                        autoSub = autoSub,
                        autoLevel = autoLevel,
                        onAutoStart = onAutoStart,
                        guardSub = guardSub,
                        guardLevel = guardLevel,
                        onGuard = onGuard,
                        onTrips = { showTrips = true },
                        drag = drag,
                        barCustom = bar != Prefs.DefaultBar,
                        onResetBar = { setBar(Prefs.DefaultBar) },
                        onBarDrop = { key, index ->
                            val visible = barItems.map { it.key }
                            if (key in visible || visible.size < MAX_BAR) {
                                val rest = visible - key
                                setBar(rest.toMutableList().apply { add(index.coerceIn(0, rest.size), key) })
                            }
                        },
                    )
                }
            }
        }

        if (showBright) {
            // Un appui en dehors du menu le referme.
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        showBright = false
                    },
            )
            BrightPopover(
                pal = pal,
                brightness = bright,
                themeSel = themeSel,
                onBrightness = {
                    bright = it
                    prefs.brightness = it
                    onBrightness(it / 100f)
                },
                onTheme = {
                    themeSel = it
                    prefs.theme = it
                },
            )
        }

        if (showMusicPick) {
            MusicPicker(
                pal = pal,
                apps = apps,
                selected = media.appKey,
                onPick = { app ->
                    val first = media.appKey.isEmpty()
                    media.choose(app.key)
                    showMusicPick = false
                    if (first) onLaunch(app)
                },
                onClose = { showMusicPick = false },
            )
        }

        DragOverlay(drag, pal)
    }
}

/** Ce qui suit le doigt pendant un glisser-déposer, et le trait qui montre où l'élément se posera dans la barre. */
@Composable
private fun DragOverlay(drag: DragController, pal: Pal) {
    val d = drag.payload ?: return
    val bar = drag.rect(drag.barArea)
    if (bar != null && drag.barInsert >= 0) {
        Box(
            Modifier
                .offset { IntOffset((bar.center.x - 28.dp.toPx()).roundToInt(), (drag.barLineY - 2.dp.toPx()).roundToInt()) }
                .size(56.dp, 4.dp)
                .clip(CircleShape)
                .background(pal.ink),
        )
    }
    Box(
        Modifier
            .offset { IntOffset((drag.pos.x - 36.dp.toPx()).roundToInt(), (drag.pos.y - 36.dp.toPx()).roundToInt()) }
            .size(72.dp)
            .graphicsLayer {
                scaleX = 1.08f
                scaleY = 1.08f
                alpha = 0.92f
            },
    ) {
        d.ghost()
        if (d.fromBar && drag.barInsert < 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-6).dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF453A)),
                contentAlignment = Alignment.Center,
            ) { Glyph(MINUS, Color.White, 16.dp, 3f) }
        }
    }
    if (drag.barFull) {
        Box(
            Modifier
                .offset { IntOffset(112.dp.roundToPx(), 28.dp.roundToPx()) }
                .clip(RoundedCornerShape(14.dp))
                .background(pal.pop)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) { BasicText("La barre est pleine : $MAX_BAR raccourcis au maximum.", style = ts(pal.ink, 16)) }
    }
}

@Composable
private fun Wallpaper(res: Int, alpha: Float, progress: Float) {
    Box(
        Modifier
            .fillMaxHeight()
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .width(1144.dp)
            .graphicsLayer {
                translationX = -120f * density * progress
                this.alpha = alpha
            },
    ) {
        Image(painterResource(res), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

// ---------------------------------------------------------------- Barre de gauche

/** Un raccourci de la barre : un réglage de l'appli (pastille de couleur) ou une appli (son icône). */
private class BarItem(
    val key: String,
    val colors: List<Long>?,
    val glyph: String?,
    val icon: ImageBitmap?,
)

private fun resolveBar(keys: List<String>, byKey: Map<String, AppEntry>): List<BarItem> =
    keys.mapNotNull { key ->
        when (key) {
            "sys:carlink" -> BarItem(key, listOf(0xFF8B7CFF, 0xFF4B3AE0), PHONE, null)
            "sys:settings" -> BarItem(key, listOf(0xFFA3A9B6, 0xFF656C7B), SLIDERS, null)
            else -> byKey[key]?.let { BarItem(key, null, null, it.icon) }
        }
    }.take(MAX_BAR)

@Composable
private fun BarIcon(item: BarItem, size: Dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val base = modifier.size(size).let { if (onClick != null) it.tap(onClick) else it }
    if (item.icon != null) {
        Image(item.icon, null, base)
    } else {
        Box(
            base
                .clip(Squircle)
                .background(Brush.linearGradient((item.colors ?: listOf(0xFF8E8E93, 0xFF636366)).map { Color(it) })),
            contentAlignment = Alignment.Center,
        ) { Glyph(item.glyph ?: HOUSE, Color.White, size * 0.53f) }
    }
}

@Composable
private fun SideBar(
    pal: Pal,
    progress: Float,
    brightOpen: Boolean,
    onBright: () -> Unit,
    items: List<BarItem>,
    drag: DragController,
    onTapItem: (BarItem) -> Unit,
    onBarChange: (List<String>) -> Unit,
    onTogglePage: () -> Unit,
) {
    val itemsNow by rememberUpdatedState(items)
    BoxWithConstraints(
        Modifier
            .width(96.dp)
            .fillMaxHeight()
            .background(pal.bar)
            .onGloballyPositioned { drag.barArea = it }
            // Appui long sur un raccourci : on le déplace dans la barre, ou on le sort de la barre pour le retirer.
            .longPressDrag(
                coordsOf = { drag.barArea },
                onStart = { p ->
                    val key = drag.slotAt(p)
                    val item = itemsNow.firstOrNull { it.key == key }
                    if (item == null) {
                        false
                    } else {
                        drag.start(DragPayload(item.key, true) { BarIcon(item, 72.dp) }, p)
                        true
                    }
                },
                onMove = { drag.move(it) },
                onEnd = { completed ->
                    val d = drag.payload
                    if (d != null && completed) {
                        val keys = itemsNow.map { it.key }
                        if (drag.barInsert >= 0) {
                            val rest = keys - d.key
                            onBarChange(rest.toMutableList().apply { add(drag.barInsert.coerceIn(0, rest.size), d.key) })
                        } else {
                            onBarChange(keys - d.key)
                        }
                    }
                    drag.end()
                },
            ),
    ) {
        // Les boutons rétrécissent un peu quand la barre se remplit.
        val n = 1 + items.size
        val gap = if (items.size <= 3) 16.dp else 12.dp
        val size = ((maxHeight - 48.dp - 64.dp - 16.dp - gap * (n - 1)) / n).coerceIn(40.dp, 64.dp)

        Column(
            Modifier.fillMaxSize().padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.CenterHorizontally) {
                BarButton(
                    Brush.linearGradient(listOf(Color(0xFFFFBF4D), Color(0xFFFF8A00))),
                    size = size,
                    ring = if (brightOpen) Color(0x8CFF9F0A) else null,
                    onClick = onBright,
                ) { Glyph(SUN, Color.White, size * 0.53f) }
                for (item in items) {
                    DisposableEffect(item.key) { onDispose { drag.slots.remove(item.key) } }
                    val dragged = drag.payload?.let { it.fromBar && it.key == item.key } == true
                    BarIcon(
                        item,
                        size,
                        Modifier
                            .onGloballyPositioned { drag.slots[item.key] = it }
                            .graphicsLayer { alpha = if (dragged) 0.3f else 1f },
                        onClick = { onTapItem(item) },
                    )
                }
            }
            Box(
                Modifier
                    .size(64.dp)
                    .tap(onTogglePage)
                    .clip(Squircle)
                    .background(pal.tile)
                    .border(1.dp, pal.hair, Squircle),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.graphicsLayer {
                        alpha = 1f - progress
                        scaleX = 1f - 0.4f * progress
                        scaleY = 1f - 0.4f * progress
                    },
                ) { GridGlyph(pal.ink, 32.dp) }
                Box(
                    Modifier.graphicsLayer {
                        alpha = progress
                        scaleX = 0.6f + 0.4f * progress
                        scaleY = 0.6f + 0.4f * progress
                    },
                ) { Glyph(HOUSE, pal.ink, 32.dp, 1.8f) }
            }
        }
    }
}

@Composable
private fun BarButton(
    brush: Brush,
    size: Dp,
    ring: Color? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .tap(onClick)
            .clip(Squircle)
            .background(brush)
            .then(if (ring != null) Modifier.border(3.dp, ring, Squircle) else Modifier),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun BrightPopover(
    pal: Pal,
    brightness: Int,
    themeSel: String,
    onBrightness: (Int) -> Unit,
    onTheme: (String) -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .offset(x = 108.dp, y = 24.dp)
            .width(330.dp)
            .clip(shape)
            .background(pal.pop)
            .border(1.dp, pal.hair, shape)
            .swallowTaps()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(SUN_SMALL, pal.dim, 22.dp, 1.8f)
            Slider(
                value = brightness.toFloat(),
                onValueChange = { onBrightness(it.toInt()) },
                valueRange = 5f..100f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFFF9F0A),
                    activeTrackColor = Color(0xFFFF9F0A),
                    inactiveTrackColor = pal.ink.copy(alpha = 0.2f),
                ),
            )
            Glyph(SUN, pal.ink, 30.dp, 1.8f)
        }
        val inner = RoundedCornerShape(14.dp)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(pal.tile).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("auto" to "Auto", "jour" to "Jour", "nuit" to "Nuit").forEach { (id, label) ->
                val selected = themeSel == id
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .tap { onTheme(id) }
                        .clip(inner)
                        .background(if (selected) pal.ink else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        label,
                        style = ts(if (selected) pal.onAccent else pal.ink, 15, FontWeight.SemiBold, align = TextAlign.Center),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Page d'accueil

@Composable
private fun HomePage(
    pal: Pal,
    showGlow: Boolean,
    glowOn: Boolean,
    glowColor: Color,
    glowLevel: Int,
    onToggleGlow: () -> Unit,
    onPower: () -> Unit,
    onColor: (Color) -> Unit,
    onLevel: (Int) -> Unit,
    media: MediaWatcher,
    speed: Int,
    musicApp: AppEntry?,
    onMusicOpen: () -> Unit,
    onMusicPick: () -> Unit,
    trip: TripInfo?,
    onTrips: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 28.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            CarCard(
                Modifier.weight(1.25f).fillMaxHeight(),
                pal, showGlow, glowOn, glowColor, glowLevel, onToggleGlow,
            )
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                MusicCard(Modifier.weight(1f).fillMaxWidth(), pal, media, musicApp, onMusicOpen, onMusicPick)
                SpeedCard(Modifier.fillMaxWidth().height(150.dp), pal, speed, trip, onTrips)
            }
        }
        if (showGlow) {
            // Un appui en dehors du réglage de l'éclairage le referme, sans activer ce qui se trouve dessous.
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        onToggleGlow()
                    },
            )
            // Même découpage que ci-dessus, pour que le réglage retombe au bas de la carte de la voiture.
            Row(
                Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 28.dp, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(Modifier.weight(1.25f).fillMaxHeight()) {
                    GlowPanel(
                        Modifier.align(Alignment.BottomCenter).padding(16.dp),
                        pal, glowOn, glowColor, glowLevel, onPower, onColor, onLevel,
                    )
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CarCard(
    modifier: Modifier,
    pal: Pal,
    showGlow: Boolean,
    glowOn: Boolean,
    glowColor: Color,
    glowLevel: Int,
    onToggleGlow: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val pad by animateDpAsState(if (showGlow) 124.dp else 0.dp, tween(300), label = "carPad")
    // La voiture en 3D, si elle a pu démarrer ; sinon le dessin d'origine reste.
    val car = Car3DHost.car?.takeIf { !it.failed }
    val fade by animateFloatAsState(if (car != null && car.shown) 1f else 0f, tween(260), label = "carFade")
    Box(modifier.clip(shape).background(pal.tile).border(1.dp, pal.hair, shape)) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 22.dp).padding(bottom = pad),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(460f / 196f)) {
                // Ombre et éclairage sous la voiture ; le dessin de la carrosserie s'efface quand la 3D est là.
                CarView(pal, glowOn, glowColor, glowLevel, Modifier.fillMaxSize(), showCar = fade < 1f)
                if (car == null) {
                    // Zone sous la voiture : un appui ouvre le réglage de l'éclairage.
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(0.96f)
                            .fillMaxHeight(0.26f)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                onToggleGlow()
                            },
                    )
                }
            }
        }
        if (car != null) {
            // La 3D occupe toute la carte (la voiture doit tenir sous tous les angles) ; elle suit le décalage
            // du dessin quand le panneau d'éclairage s'ouvre.
            Car3DView(
                car,
                Modifier.fillMaxSize().graphicsLayer { translationY = -pad.toPx() / 2f },
            )
            // Toute la carte est une zone de rotation : le doigt fait tourner la voiture et ne change jamais
            // de page. Un appui dans le bas de la carte (sous la voiture) ouvre le réglage de l'éclairage.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(car) {
                        detectDragGestures(
                            onDragStart = { car.dragStart() },
                            onDragEnd = { car.dragEnd() },
                            onDragCancel = { car.dragEnd() },
                            onDrag = { change, amount ->
                                change.consume()
                                car.drag(amount.x, amount.y)
                            },
                        )
                    }
                    .pointerInput(onToggleGlow) {
                        detectTapGestures { offset ->
                            if (offset.y > size.height * 0.7f) onToggleGlow()
                        }
                    },
            )
        }
    }
}

@Composable
private fun GlowPanel(
    modifier: Modifier,
    pal: Pal,
    on: Boolean,
    color: Color,
    level: Int,
    onPower: () -> Unit,
    onColor: (Color) -> Unit,
    onLevel: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .clip(shape)
            .background(pal.pop)
            .border(1.dp, pal.hair, shape)
            .swallowTaps()
            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(40.dp)
                    .tap(onPower)
                    .clip(CircleShape)
                    .background(if (on) color else pal.tile),
                contentAlignment = Alignment.Center,
            ) { Glyph(POWER, if (on) Color(0xFF0B0D14) else pal.ink, 22.dp, 2f) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
                Swatches.forEach { (_, hex) ->
                    val c = Color(hex)
                    val selected = c == color
                    Box(
                        Modifier
                            .size(34.dp)
                            .tap { onColor(c) }
                            .clip(CircleShape)
                            .background(c)
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) pal.ink else Color.Gray.copy(alpha = 0.35f),
                                CircleShape,
                            ),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(SUN_SMALL, pal.dim, 20.dp, 1.8f)
            Slider(
                value = level.toFloat(),
                onValueChange = { onLevel(it.toInt()) },
                valueRange = 0f..100f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = color,
                    activeTrackColor = color,
                    inactiveTrackColor = pal.ink.copy(alpha = 0.2f),
                ),
            )
            Glyph(SUN, pal.ink, 26.dp, 1.8f)
        }
    }
}

@Composable
private fun MusicCard(
    modifier: Modifier,
    pal: Pal,
    media: MediaWatcher,
    app: AppEntry?,
    onOpen: () -> Unit,
    onPick: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier.clip(shape).background(pal.tile).border(1.dp, pal.hair, shape).padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(148.dp)
                    .clip(Squircle)
                    .background(Brush.linearGradient(listOf(Color(0xFFFF6A8A), Color(0xFFE0204A)))),
                contentAlignment = Alignment.Center,
            ) {
                if (app != null) {
                    Image(app.icon, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Glyph(NOTE, Color.White, 70.dp, 1.5f)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val known = media.title.isNotEmpty()
                val title = when {
                    known -> media.title
                    app != null -> app.label
                    else -> "Musique"
                }
                val sub = when {
                    known -> media.artist
                    app != null -> "Touche pour ouvrir"
                    else -> "Touche pour choisir ton appli de musique"
                }
                BasicText(
                    title,
                    style = ts(pal.ink, 24, FontWeight.SemiBold, lineHeight = 29.sp),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sub.isNotEmpty()) {
                    BasicText(sub, style = ts(pal.dim, 18), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (app != null) {
                    Box(
                        Modifier.padding(top = 4.dp).height(36.dp).tap(onPick).clip(RoundedCornerShape(18.dp))
                            .background(pal.ink.copy(alpha = 0.08f)).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { BasicText("Changer d'appli", style = ts(pal.dim, 14, FontWeight.SemiBold)) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(76.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        ) {
            Box(
                Modifier.size(68.dp).tap { media.previous() }.clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) { Glyph(PREV, pal.ink, 34.dp, 1.8f) }
            Box(
                Modifier.size(76.dp).tap { media.playPause() }.clip(CircleShape).background(pal.ink),
                contentAlignment = Alignment.Center,
            ) {
                if (media.playing) Glyph(PAUSE, pal.onAccent, 34.dp, 3.2f)
                else Glyph(PLAY, pal.onAccent, 34.dp, 1.6f, fill = true)
            }
            Box(
                Modifier.size(68.dp).tap { media.next() }.clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) { Glyph(NEXT, pal.ink, 34.dp, 1.8f) }
        }
    }
}

private val MusicPackages = setOf(
    "com.spotify.music", "com.google.android.apps.youtube.music", "deezer.android.app", "com.apple.android.music",
    "com.amazon.mp3", "org.videolan.vlc", "com.maxmpz.audioplayer", "com.android.music", "com.google.android.music",
    "org.lineageos.eleven", "com.soundcloud.android", "com.aspiro.tidal", "com.qobuz.music",
)

private fun looksLikeMusic(app: AppEntry): Boolean {
    if (app.component.packageName in MusicPackages) return true
    val l = app.label.lowercase()
    return listOf("music", "musique", "radio", "player", "lecteur", "podcast", "spotify", "deezer").any { it in l }
}

/** Liste des applis, celles de musique d'abord : on choisit celle que la carte ouvre. */
@Composable
private fun MusicPicker(
    pal: Pal,
    apps: List<AppEntry>,
    selected: String,
    onPick: (AppEntry) -> Unit,
    onClose: () -> Unit,
) {
    val sorted = remember(apps) { apps.sortedWith(compareBy({ !looksLikeMusic(it) }, { it.label.lowercase() })) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.3f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(26.dp)
        Column(
            Modifier
                .width(660.dp)
                .clip(shape)
                .background(pal.pop)
                .border(1.dp, pal.hair, shape)
                .swallowTaps()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText("Ton appli de musique", style = ts(pal.ink, 24, FontWeight.SemiBold))
            BasicText(
                "Les boutons précédent, lecture et suivant commandent l'appli qui joue. Ici, tu choisis celle que la carte ouvre.",
                style = ts(pal.dim, 15),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxWidth().height(330.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sorted, key = { it.key }) { app ->
                    Column(
                        Modifier.tap { onPick(app) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Image(
                            app.icon,
                            null,
                            Modifier
                                .size(64.dp)
                                .then(if (app.key == selected) Modifier.border(3.dp, pal.ink, Squircle) else Modifier),
                        )
                        BasicText(
                            app.label,
                            modifier = Modifier.fillMaxWidth(),
                            style = ts(pal.ink, 13, align = TextAlign.Center),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedCard(modifier: Modifier, pal: Pal, speed: Int, trip: TripInfo?, onTrips: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .clip(shape)
            .background(pal.tile)
            .border(1.dp, pal.hair, shape)
            .pointerInput(Unit) { detectTapGestures(onTap = { onTrips() }) }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(
                "$speed",
                modifier = Modifier.alignByBaseline(),
                style = TextStyle(
                    color = pal.ink,
                    fontSize = 104.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 104.sp,
                    letterSpacing = (-0.04).em,
                    fontFeatureSettings = "tnum",
                ),
            )
            BasicText(
                "km/h",
                modifier = Modifier.alignByBaseline(),
                style = ts(pal.dim, 26),
            )
        }
        // Coin du haut : le trajet en cours (ou un renvoi vers les trajets).
        val label = if (trip != null) {
            String.format(java.util.Locale.FRANCE, "%.1f km", trip.meters / 1000.0) + " · " + (trip.durationMs / 60_000L) + " min  ›"
        } else {
            "Trajets  ›"
        }
        BasicText(
            label,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp),
            style = ts(if (trip != null) Color(0xFFFFB02E) else pal.dim, 15, FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- Page des applications

@Composable
private fun AppsPage(
    pal: Pal,
    apps: List<AppEntry>,
    prefs: Prefs,
    updater: Updater,
    onLaunch: (AppEntry) -> Unit,
    onOldHome: () -> Unit,
    autoSub: String,
    autoLevel: Int,
    onAutoStart: () -> Unit,
    guardSub: String,
    guardLevel: Int,
    onGuard: () -> Unit,
    onTrips: () -> Unit,
    drag: DragController,
    barCustom: Boolean,
    onResetBar: () -> Unit,
    onBarDrop: (String, Int) -> Unit,
) {
    var order by remember { mutableStateOf(prefs.order) }
    var hidden by remember { mutableStateOf(prefs.hidden) }
    var editing by remember { mutableStateOf(false) }

    val list = remember(apps, order, hidden) { Apps.arrange(apps, order, hidden) }
    val listNow by rememberUpdatedState(list)
    val hiddenNow by rememberUpdatedState(hidden)
    val gridState = rememberLazyGridState()

    // La touche Retour termine l'organisation des applis.
    BackHandler(enabled = editing) { editing = false }

    fun commit(newOrder: List<String>, newHidden: Set<String>) {
        order = newOrder
        hidden = newHidden
        prefs.order = newOrder
        prefs.hidden = newHidden
    }

    val wiggle = rememberInfiniteTransition(label = "wiggle")
    val rot by wiggle.animateFloat(
        initialValue = -1.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(260, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "rot",
    )

    // Pendant qu'on tient une appli tout près du haut ou du bas de la grille, la grille défile doucement.
    val fromGrid = drag.payload?.let { !it.fromBar } == true
    LaunchedEffect(fromGrid) {
        if (fromGrid) {
            while (true) {
                delay(16)
                val area = drag.rect(drag.gridArea) ?: continue
                val p = drag.pos
                if (drag.barInsert >= 0 || p.x < area.left) continue
                val dy = when {
                    p.y < area.top + 28f -> -18f
                    p.y > area.bottom - 28f -> 18f
                    else -> 0f
                }
                if (dy != 0f) {
                    gridState.scrollBy(dy)
                    drag.move(p)
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { drag.gridArea = it }
            // Appui long sur une appli : on la déplace dans la grille ou on la dépose dans la barre de gauche.
            .longPressDrag(
                coordsOf = { drag.gridArea },
                onStart = { p ->
                    val key = drag.cellAt(p)
                    val app = listNow.firstOrNull { it.key == key }
                    if (app == null) {
                        false
                    } else {
                        drag.start(
                            DragPayload(app.key, false) { Image(app.icon, null, Modifier.fillMaxSize()) },
                            p,
                        )
                        true
                    }
                },
                onMove = { drag.move(it) },
                onEnd = { completed ->
                    val d = drag.payload
                    if (d != null && completed) {
                        val insert = drag.barInsert
                        val target = drag.hoverKey
                        if (insert >= 0) {
                            onBarDrop(d.key, insert)
                        } else if (target != null) {
                            val keys = listNow.map { it.key }.toMutableList()
                            val to = keys.indexOf(target)
                            if (to >= 0 && keys.remove(d.key)) {
                                keys.add(to.coerceAtMost(keys.size), d.key)
                                commit(keys, hiddenNow)
                            }
                        }
                    }
                    drag.end()
                },
            ),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            state = gridState,
            userScrollEnabled = !drag.active,
            modifier = Modifier.fillMaxSize().padding(start = 24.dp, top = 24.dp, end = 28.dp, bottom = 36.dp),
            contentPadding = PaddingValues(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.key }) { app ->
                AppCell(
                    app = app,
                    pal = pal,
                    editing = editing,
                    rot = rot,
                    drag = drag,
                    onTap = { if (!editing) onLaunch(app) },
                    onRemove = { commit(list.map { it.key } - app.key, hidden + app.key) },
                )
            }

            // Les réglages de l'appli se rangent à la suite des applis, comme des applis.
            if (!editing) {
                item(key = "sys-trips") {
                    SysCell(
                        "Trajets", "", ROUTE_GLYPH,
                        listOf(0xFFFF8A3D, 0xFFE0521F), null, pal, onTrips,
                    )
                }
                item(key = "sys-update") {
                    SysCell(
                        "Mise à jour", updater.status, DOWNLOAD,
                        listOf(0xFF4DA3FF, 0xFF1E6BE0), null, pal,
                    ) { updater.check() }
                }
                item(key = "sys-auto") {
                    val badge = when (autoLevel) {
                        2 -> Color(0xFF34C759)
                        1 -> Color(0xFFFFB02E)
                        else -> Color(0xFF8E8E93)
                    }
                    SysCell(
                        "Démarrage auto", autoSub, POWER,
                        listOf(0xFF4AE27C, 0xFF1FA85A), badge, pal, onAutoStart,
                    )
                }
                item(key = "sys-guard") {
                    val badge = when (guardLevel) {
                        2 -> Color(0xFF34C759)
                        1 -> Color(0xFFFFB02E)
                        else -> Color(0xFF8E8E93)
                    }
                    SysCell(
                        "Bouton Accueil", guardSub, SHIELD,
                        listOf(0xFFFFB02E, 0xFFFF7A00), badge, pal, onGuard,
                    )
                }
                item(key = "sys-old") {
                    SysCell(
                        "Ancien accueil", "", HOUSE,
                        listOf(0xFFA3A9B6, 0xFF656C7B), null, pal, onOldHome,
                    )
                }
                item(key = "sys-edit") {
                    SysCell(
                        "Organiser", "", PENCIL,
                        listOf(0xFF35D0C0, 0xFF0E8F86), null, pal,
                    ) { editing = true }
                }
            } else {
                if (hidden.isNotEmpty() || order.isNotEmpty() || barCustom) {
                    item(key = "sys-reset") {
                        SysCell(
                            "Tout remettre", "", UNDO,
                            listOf(0xFFA3A9B6, 0xFF656C7B), null, pal,
                        ) {
                            commit(emptyList(), emptySet())
                            onResetBar()
                        }
                    }
                }
                item(key = "sys-done") {
                    SysCell(
                        "Terminé", "", CHECK,
                        listOf(0xFF4AE27C, 0xFF1FA85A), null, pal,
                    ) { editing = false }
                }
            }
        }

        if (editing) {
            BasicText(
                "Maintiens une appli et glisse-la pour la déplacer, ou dépose-la dans la barre de gauche. Le « − » la retire de l'écran.",
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 9.dp),
                style = ts(pal.dim, 14),
            )
        }
    }
}

@Composable
private fun AppCell(
    app: AppEntry,
    pal: Pal,
    editing: Boolean,
    rot: Float,
    drag: DragController,
    onTap: () -> Unit,
    onRemove: () -> Unit,
) {
    DisposableEffect(app.key) { onDispose { drag.cells.remove(app.key) } }
    val dragging = drag.payload?.let { !it.fromBar && it.key == app.key } == true
    val hover = drag.hoverKey == app.key
    Box(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { drag.cells[app.key] = it }
            .graphicsLayer {
                rotationZ = if (editing && !dragging) rot else 0f
                alpha = if (dragging) 0.3f else 1f
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.tap(onTap),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Image(
                app.icon,
                null,
                Modifier
                    .size(68.dp)
                    .then(if (hover) Modifier.border(3.dp, pal.ink, Squircle) else Modifier),
            )
            BasicText(
                app.label,
                modifier = Modifier.fillMaxWidth(),
                style = ts(pal.ink, 15, align = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (editing) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(x = (-31).dp, y = (-4).dp)
                    .size(26.dp)
                    .tap(onRemove)
                    .clip(CircleShape)
                    .background(Color(0xFFFF453A)),
                contentAlignment = Alignment.Center,
            ) { Glyph(MINUS, Color.White, 16.dp, 3f) }
        }
    }
}

/** Une action de l'appli, présentée comme une appli : pastille de couleur, nom, et une ligne d'état éventuelle. */
@Composable
private fun SysCell(
    label: String,
    sub: String,
    glyph: String,
    colors: List<Long>,
    badge: Color?,
    pal: Pal,
    onTap: () -> Unit,
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.tap(onTap),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(68.dp)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(Squircle)
                        .background(Brush.linearGradient(colors.map { Color(it) })),
                    contentAlignment = Alignment.Center,
                ) { Glyph(glyph, Color.White, 36.dp, 1.9f) }
                if (badge != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(badge)
                            .border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                    )
                }
            }
            BasicText(
                label,
                modifier = Modifier.fillMaxWidth(),
                style = ts(pal.ink, 15, align = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotEmpty()) {
                BasicText(
                    sub,
                    modifier = Modifier.fillMaxWidth(),
                    style = ts(pal.dim, 12, align = TextAlign.Center),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
