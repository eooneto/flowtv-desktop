package app.nite

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** O mesmo app serve celular e TV. Na TV não há toque: tudo anda pelo foco do controle remoto. */
var TV = false
fun isTv(c: Context) = c.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION || c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

/** Uma tela ou janela por cima da outra. Só a de cima recebe o controle; ao fechar, a de baixo volta ao item em que estava. */
class Layer { var opened = false; var back: FocusRequester? = null; var last: FocusRequester? = null; val first = FocusRequester(); val group = FocusRequester() }
val LocalLayer = compositionLocalOf<Layer?> { null }
val LocalLayers = staticCompositionLocalOf { mutableStateListOf<Layer>() }

@Composable
fun FocusLayer(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    if (!TV) { Box(modifier, content = content); return }
    val layers = LocalLayers.current; val me = remember { Layer() }; var has by remember { mutableStateOf(false) }; val armed = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { layers.add(me); onDispose { layers.remove(me) } }
    val active = layers.lastOrNull() === me
    // Vale ao abrir, ao fechar o que estava por cima e quando o item em foco some da tela.
    // Ao abrir, procura o ponto de partida da tela, que pode demorar a carregar; desiste se a pessoa já andou.
    LaunchedEffect(active) {
        // O lugar é guardado quando algo abre por cima: ao fechar, o sistema joga o foco em outro item antes de nós.
        if (!active) { me.back = me.last; return@LaunchedEffect }
        if (me.opened) { delay(60); me.back?.take(); return@LaunchedEffect }
        delay(60); me.opened = true; var seen: FocusRequester? = null
        repeat(250) { if (me.first.take()) return@LaunchedEffect; if (!has) me.group.take(); delay(80); if (seen != null && me.last !== seen) return@LaunchedEffect; seen = me.last }
    }
    // Ao fechar o que estava por cima, e quando o item em foco some da tela.
    LaunchedEffect(active, has) { if (active && !has) { delay(120); while (true) { if (has || listOfNotNull(me.last, me.first, me.group).any { it.take() }) return@LaunchedEffect; delay(80) } } }
    CompositionLocalProvider(LocalLayer provides me) {
        // Segurar OK abre um menu com o dedo ainda na tecla: aqui, o OK só vale se foi apertado nesta tela.
        Box(modifier.onPreviewKeyEvent { val n = it.nativeKeyEvent; val ok = n.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == KeyEvent.KEYCODE_ENTER || n.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER; if (ok && n.action == KeyEvent.ACTION_DOWN && n.repeatCount == 0) armed[0] = true; ok && !armed[0] }.focusRequester(me.group).onFocusChanged { has = it.hasFocus }.focusProperties { onExit = { if (layers.lastOrNull() === me) cancelFocusChange() } }.focusGroup(), content = content)
    }
}
fun FocusRequester.take() = runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)

/** Volta ao ponto de partida quando o conteúdo da mesma tela muda. */
@Composable fun FocusAgain(key: Any?) { val me = LocalLayer.current ?: return; var old by remember { mutableStateOf(key) }; LaunchedEffect(key) { if (key != old) { old = key; delay(120); repeat(20) { if (me.first.take()) return@LaunchedEffect; delay(60) } } } }

/** A página ocupa a tela toda, por trás do menu: a descida até ela e a subida até a aba atual precisam ser ditas. */
fun Modifier.page(r: FocusRequester, menu: FocusRequester): Modifier = if (!TV) this else focusRequester(r).focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Up) menu.requestFocus() } }.focusGroup()
fun Modifier.downTo(r: FocusRequester): Modifier = if (!TV) this else focusProperties { this.down = r }

/** Onde o controle começa quando a tela abre. */
fun Modifier.firstFocus(): Modifier = if (!TV) this else composed { LocalLayer.current?.let { Modifier.focusRequester(it.first) } ?: Modifier }

/** Anel branco em volta do que está selecionado; itens largos ganham também um fundo claro. */
fun Modifier.ring(on: Boolean, shape: Shape, wide: Boolean) = drawWithContent {
    val g = if (wide) 6.dp.toPx() else 4.dp.toPx(); val o = shape.createOutline(Size(size.width + g * 2, size.height + g * 2), layoutDirection, this)
    if (on && wide) translate(-g, -g) { drawOutline(o, Color(0x24FFFFFF)) }
    drawContent()
    if (on) translate(-g, -g) { drawOutline(o, Color.White, style = Stroke(2.5.dp.toPx())) }
}

/** Segura os toques para não passarem ao que está atrás, sem virar um item do controle. */
fun Modifier.block(onTap: () -> Unit = {}): Modifier = composed { val now by rememberUpdatedState(onTap); pointerInput(Unit) { detectTapGestures { now() } } }

/** Rola só o necessário, com folga: o item em foco nunca encosta na borda nem fica atrás do menu. */
@OptIn(ExperimentalFoundationApi::class)
private object Ease : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val m = minOf(containerSize * .19f, maxOf(0f, (containerSize - size) / 2))
        return when { offset < m -> offset - m; offset + size > containerSize - m -> offset + size - containerSize + m; else -> 0f }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvSetup(content: @Composable () -> Unit) { val layers = remember { mutableStateListOf<Layer>() }; if (TV) CompositionLocalProvider(LocalBringIntoViewSpec provides Ease, LocalLayers provides layers, content = content) else content() }

/** Quando o foco entra no topo da página, mostra o topo inteiro, e não só o botão. */
fun Modifier.showTop(scroll: suspend () -> Unit): Modifier = if (!TV) this else composed { var inside by remember { mutableStateOf(false) }; LaunchedEffect(inside) { if (inside) { delay(90); scroll() } }; onFocusChanged { inside = it.hasFocus } }
