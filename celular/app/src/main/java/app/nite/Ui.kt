package app.nite

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

val LocalNite = staticCompositionLocalOf<AppState> { error("sem estado") }

val Night = Color(0xFF08080A); val Ink = Color(0xFFF4F4F6); val Soft = Color(0xFFB4B4BC); val Card = Color(0xFF15151A)
val GlassFill = Color(0x1FFFFFFF); val GlassEdge = Color(0x24FFFFFF)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun face(w: Int) = Font(R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Figtree = FontFamily(face(400), face(500), face(600), face(700), face(800))

@Composable
fun T(text: String, size: TextUnit = 15.sp, modifier: Modifier = Modifier, color: Color = Ink, weight: Int = 500, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Start, height: Float = 1.35f, shadow: Boolean = false) =
    BasicText(text, modifier, TextStyle(color, size, FontWeight(weight), fontFamily = Figtree, textAlign = align, lineHeight = size * height, letterSpacing = if (size.value >= 24) (-.4).sp else 0.sp,
        shadow = if (shadow) Shadow(Color(0xB0000000), blurRadius = 14f) else null), overflow = TextOverflow.Ellipsis, maxLines = lines)

/** Toque com retorno: encolhe de leve, toca o som e, se for longo, vibra. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tap(label: String? = null, sound: String? = "toque", enabled: Boolean = true, onLong: (() -> Unit)? = null, shape: Shape = CircleShape, wide: Boolean = false, onTap: () -> Unit): Modifier = composed {
    val nite = LocalNite.current; val haptic = LocalHapticFeedback.current; val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val lit by src.collectIsFocusedAsState(); val layer = LocalLayer.current; val me = remember { FocusRequester() }
    val s by animateFloatAsState(if (down) .96f else if (TV && lit && !wide) 1.05f else 1f, spring(stiffness = 700f), label = "toque")
    graphicsLayer { val k = if (s > 1f && size.width > 0) minOf(s, 1f + 10.dp.toPx() / size.width) else s; scaleX = k; scaleY = k }
        .then(if (TV) Modifier.ring(lit, shape, wide) else Modifier)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .then(if (TV) Modifier.focusRequester(me).onFocusChanged { if (it.isFocused) layer?.last = me } else Modifier)
        .combinedClickable(src, null, enabled, role = Role.Button, onLongClick = onLong?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } }) { sound?.let(nite.sound::play); onTap() }
}

fun Modifier.glass(shape: Shape, haze: HazeState? = null, strong: Boolean = false): Modifier = clip(shape)
    .then(if (haze != null && TV) Modifier.background(Color(0xE0141418)) else if (haze != null) Modifier.hazeEffect(haze, HazeStyle(Night, listOf(HazeTint(if (strong) Color(0xB3101014) else Color(0x8C18181D))), 26.dp, 0f)) else Modifier.background(GlassFill))
    .border(BorderStroke(1.dp, GlassEdge), shape)

val ICONS = mapOf(
    "search" to "M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5L21 21", "back" to "M19 12H5M11 6l-6 6 6 6", "vol" to "M4 9v6h4l5 4V5L8 9zM16.5 9a4 4 0 0 1 0 6M19 6.5a8 8 0 0 1 0 11",
    "mute" to "M4 9v6h4l5 4V5L8 9zM17 9.5l5 5M22 9.5l-5 5", "full" to "M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5", "rew" to "M4 12a8 8 0 1 0 3-6.2M7 2v4h4", "fwd" to "M20 12a8 8 0 1 1-3-6.2M17 2v4h-4",
    "down" to "M6 9l6 6 6-6", "close" to "M6 6l12 12M18 6L6 18", "plus" to "M12 5v14M5 12h14", "check" to "M5 12l5 5 9-10", "tune" to "M4 7h10M18 7h2M4 17h2M10 17h10M14 5v4M6 15v4",
    "pip" to "M3 5h18v14H3zM12 12h6v4h-6z", "next" to "M5 5l10 7-10 7zM19 5v14", "prev" to "M19 5L9 12l10 7zM5 5v14", "play" to "M6 3l15 9-15 9z", "pause" to "M5 3h5v18H5zM14 3h5v18h-5z",
    "home" to "M4 11l8-7 8 7v9h-5v-6H9v6H4z", "film" to "M4 5h16v14H4zM8 5v14M16 5v14M4 10h4M4 14h4M16 10h4M16 14h4", "series" to "M4 8h16v11H4zM7 5h10", "live" to "M12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM7.500 7.500a6.400 6.400 0 0 0 0 9M16.500 7.500a6.400 6.400 0 0 1 0 9M4.500 4.500a10.600 10.600 0 0 0 0 15M19.500 4.500a10.600 10.600 0 0 1 0 15",
    "lock" to "M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3", "list" to "M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01", "cc" to "M3 5h18v14H3zM10.500 10.500a2 2 0 1 0 0 3M17 10.500a2 2 0 1 0 0 3", "heart" to "M12 20S4 15 4 9.500A4.200 4.200 0 0 1 12 7a4.200 4.200 0 0 1 8 2.500C20 15 12 20 12 20z",
    "sun" to "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v2.500M12 19.500V22M2 12h2.500M19.500 12H22M5 5l1.800 1.800M17.200 17.200L19 19M19 5l-1.800 1.800M6.800 17.200L5 19", "speed" to "M12 14l4-5M4.500 18a9 9 0 1 1 15 0", "edit" to "M4 20h4L19 9l-4-4L4 16z",
)
private val paths = HashMap<String, Path>()
@Composable
fun Icon(name: String, size: Dp = 22.dp, color: Color = Ink, solid: Boolean = name == "play" || name == "pause", modifier: Modifier = Modifier) {
    val p = paths.getOrPut(name) { PathParser().parsePathString(ICONS.getValue(name)).toPath() }
    Canvas(modifier.size(size)) { scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) { if (solid) drawPath(p, color); if (!solid || name == "heart") drawPath(p, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
}

@Composable
fun Round(icon: String, label: String, modifier: Modifier = Modifier, size: Dp = 46.dp, haze: HazeState? = null, solid: Boolean = false, sound: String? = "toque", onTap: () -> Unit) =
    Box(modifier.size(size).tap(label, sound, onTap = onTap).glass(CircleShape, haze), Alignment.Center) { Icon(icon, size * .46f, solid = solid || icon == "play" || icon == "pause") }

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, icon: String? = null, primary: Boolean = false, enabled: Boolean = true, height: Dp = 50.dp, sound: String? = "toque", onTap: () -> Unit) =
    Row(modifier.height(height).tap(sound = sound, enabled = enabled, onTap = onTap).then(if (primary) Modifier.clip(CircleShape).background(if (enabled) Color.White else Color(0x99FFFFFF)) else Modifier.glass(CircleShape)).padding(horizontal = 22.dp),
        Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, 17.dp, if (primary) Night else Ink); Spacer(Modifier.width(9.dp)) }
        T(text, 15.5.sp, color = if (primary) Night else Ink, weight = 700, lines = 1)
    }

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit) =
    Box(modifier.heightIn(min = 40.dp).tap(onTap = onTap).then(if (on) Modifier.clip(CircleShape).background(Color.White) else Modifier.glass(CircleShape)).padding(horizontal = 17.dp, vertical = 9.dp), Alignment.Center) { T(text, 14.sp, color = if (on) Night else Ink, weight = 650, lines = 1) }

@Composable
fun Field(value: String, onValue: (String) -> Unit, label: String, hint: String = "", secret: Boolean = false, type: KeyboardType = KeyboardType.Text, last: Boolean = false, modifier: Modifier = Modifier, icon: String? = null, onDone: () -> Unit = {}) {
    if (TV) { TvField(value, onValue, label, hint, secret, type, last, modifier, icon, onDone); return }
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(value, onValue, modifier.fillMaxWidth().semantics { contentDescription = label }, textStyle = TextStyle(Ink, 16.sp, FontWeight(500), fontFamily = Figtree), singleLine = true, cursorBrush = SolidColor(Color.White),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = if (secret) KeyboardType.Password else type, imeAction = if (icon == "search") androidx.compose.ui.text.input.ImeAction.Search else if (last) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Next),
        keyboardActions = if (last) KeyboardActions { onDone() } else KeyboardActions.Default,
        decorationBox = { inner -> Row(Modifier.clip(shape).background(Color(0x66000000)).border(1.dp, GlassEdge, shape).height(52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, 20.dp, Soft); Spacer(Modifier.width(12.dp)) }
            Box(Modifier.weight(1f)) { if (value.isEmpty()) T(hint, 16.sp, color = Color(0xFF85858F), lines = 1); inner() }
            if (icon == "search" && value.isNotEmpty()) Box(Modifier.size(40.dp).tap("Limpar") { onValue("") }, Alignment.Center) { Icon("close", 18.dp, Soft) }
        } })
}

/** Na TV o campo é um item comum: só o OK abre o teclado, para ele não pular na tela a cada passada. */
@Composable
private fun TvField(value: String, onValue: (String) -> Unit, label: String, hint: String, secret: Boolean, type: KeyboardType, last: Boolean, modifier: Modifier, icon: String?, onDone: () -> Unit) {
    val shape = RoundedCornerShape(16.dp); var editing by remember { mutableStateOf(false) }; var inside by remember { mutableStateOf(false) }; val field = remember { FocusRequester() }; val box = remember { FocusRequester() }
    // O foco volta para o campo antes de o editor sumir; senão o sistema o joga em outro botão.
    fun stop() { if (!box.take()) editing = false }
    androidx.activity.compose.BackHandler(editing) { stop() }
    LaunchedEffect(editing) { inside = false; if (editing) field.take() }
    fun done() { stop(); if (last) onDone() }
    Row(modifier.fillMaxWidth().focusRequester(box).tap(label, shape = RoundedCornerShape(20.dp), wide = true) { editing = true }.clip(shape).background(Color(0x66000000)).border(1.dp, if (editing) Color.White else GlassEdge, shape).height(52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, 20.dp, Soft); Spacer(Modifier.width(12.dp)) }
        if (!editing) T(if (value.isEmpty()) hint else if (secret) "•".repeat(minOf(value.length, 24)) else value, 16.sp, color = if (value.isEmpty()) Color(0xFF85858F) else Ink, lines = 1)
        else BasicTextField(value, onValue, Modifier.weight(1f).focusRequester(field).onFocusChanged { if (it.isFocused) inside = true else if (inside) editing = false }.semantics { contentDescription = "Escrever: $label" }, textStyle = TextStyle(Ink, 16.sp, FontWeight(500), fontFamily = Figtree), singleLine = true, cursorBrush = SolidColor(Color.White),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = if (secret) KeyboardType.Password else type, imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = KeyboardActions { done() })
    }
}

/** Capa: a marca d'água fica atrás, e o nome aparece quando a imagem não existe. */
@Composable
fun Poster(item: Item, modifier: Modifier = Modifier, showName: Boolean = true, onLong: (() -> Unit)? = null, onTap: () -> Unit) {
    var ok by remember(item.key) { mutableStateOf(false) }; val shape = RoundedCornerShape(14.dp)
    Box(modifier.aspectRatio(2 / 3f).tap(item.title, onLong = onLong, shape = RoundedCornerShape(18.dp), onTap = onTap).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF1D1D23), Color(0xFF101014))))) {
        if (!ok) { Image(painterResource(R.drawable.ondas), null, Modifier.align(Alignment.Center).fillMaxWidth(.4f), alpha = .16f); if (showName) T(item.title, 13.sp, Modifier.align(Alignment.BottomCenter).padding(10.dp), weight = 600, lines = 3, align = TextAlign.Center) }
        if (item.cover.isNotEmpty()) AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { ok = true })
        Box(Modifier.fillMaxSize().border(1.dp, Color(0x14FFFFFF), shape))
    }
}
@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier) = Box(modifier.height(3.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Color.White)) }

@Composable
fun Loader(modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "carregando")
    val a by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "giro")
    Canvas(modifier.size(34.dp).semantics { contentDescription = "Carregando" }) { val w = 3.dp.toPx(); drawArc(Color(0x26FFFFFF), 0f, 360f, false, style = Stroke(w)); drawArc(Color.White, a, 80f, false, style = Stroke(w, cap = StrokeCap.Round)) }
}
