package app.nite

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.sin

/** Ondas de luz ao fundo: uma malha por onda, que a placa de vídeo pinta de uma vez. */
@Composable
fun Waves(modifier: Modifier = Modifier, push: Int = 0) {
    var time by remember { mutableFloatStateOf(6f) }; val boost = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(push) { if (push > 0) { boost.snapTo(1f); boost.animateTo(0f, androidx.compose.animation.core.tween(1400)) } }
    val still = android.provider.Settings.Global.getFloat(androidx.compose.ui.platform.LocalContext.current.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    if (!still) LaunchedEffect(Unit) { var last = 0L; while (isActive) withFrameNanos { if (last == 0L) last = it else if (it - last > 30_000_000) { time += (it - last) / 1e9f * (1f + boost.value * 5f); last = it } } }
    val n = 40; val pos = remember { FloatArray(n * 5 * 12) }; val col = remember { IntArray(n * 5 * 6) }; val fillP = remember { android.graphics.Path() }
    val light = remember { android.graphics.Paint().apply { isAntiAlias = true } }; val dark = remember { android.graphics.Paint().apply { isAntiAlias = true; color = 0xFF08080A.toInt() } }
    Canvas(modifier.background(Night)) {
        val w = size.width; val h = size.height; val s = time * .16f
        val stops = floatArrayOf(0f, .14f, .32f, .6f, 1f, 1.3f)
        drawIntoCanvas { c ->
            for (k in 5 downTo 0) {
                fun top(x: Float) = h * (1 - (.02f + .165f * k + .055f * sin(x * 2.6f + k * 2.3f - s * 1.7f) + .03f * sin(x * 4.9f + k * 1.4f + s * 1.6f)))
                fun lit(x: Float) = (.06f + .30f * x) * (.4f + .6f * sin(x * 3.4f + k * 1.9f - s * 1.4f).pow(2))
                fillP.rewind(); fillP.moveTo(0f, top(0f)); for (i in 1..n) fillP.lineTo(w * i / n, top(i / n.toFloat())); fillP.lineTo(w, h * 1.1f); fillP.lineTo(0f, h * 1.1f); fillP.close()
                c.nativeCanvas.drawPath(fillP, dark)
                var p = 0; var q = 0; val band = h * .17f
                for (i in 0 until n) { val a = i / n.toFloat(); val b = (i + 1) / n.toFloat(); val ya = top(a); val yb = top(b); val la = lit(a); val lb = lit(b)
                    for (r in 0 until 5) {
                        val u = stops[r]; val v = stops[r + 1]; val fu = (1 - u / 1.3f).pow(2.4f); val fv = (1 - v / 1.3f).pow(2.4f)
                        fun put(x: Float, y: Float, alpha: Float) { pos[p++] = x * w; pos[p++] = y; col[q++] = ((alpha * 255).toInt().coerceIn(0, 255) shl 24) or 0xB4B8C8 }
                        put(a, ya - band * u, la * fu); put(b, yb - band * u, lb * fu); put(a, ya - band * v, la * fv)
                        put(b, yb - band * u, lb * fu); put(b, yb - band * v, lb * fv); put(a, ya - band * v, la * fv)
                    }
                }
                c.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, pos.size, pos, 0, null, 0, col, 0, null, 0, 0, light)
            }
        }
    }
}

@Composable
fun GuideScreen(startAt: Int = 0) {
    val nite = LocalNite.current; val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(startAt) }; var push by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf("") }
    var tmdb by remember { mutableStateOf(nite.vault["tmdb"]) }; var subs by remember { mutableStateOf(nite.vault["subs"]) }
    var link by remember { mutableStateOf(false) }; var server by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var m3u by remember { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        nite.sound.play("abrir"); nite.sound.startMusic()
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) nite.sound.stopMusic() else if (e == Lifecycle.Event.ON_START) nite.sound.startMusic() }
        owner.lifecycle.addObserver(watch); onDispose { owner.lifecycle.removeObserver(watch); nite.sound.stopMusic() }
    }
    fun go(by: Int) { step += by; error = ""; push++; nite.sound.play(if (by > 0) "avancar" else "voltar") }
    fun fail(m: String) { error = m; nite.sound.play("erro") }
    fun next() {
        if (busy) return
        scope.launch {
            busy = true; error = ""
            try {
                when (step) {
                    0 -> go(1)
                    1 -> if (tmdb.isBlank()) fail(if (TV) "Escreva a chave ou escolha Pular." else "Cole a chave ou toque em Pular.") else nite.tmdb.save(tmdb).let { if (it.isEmpty()) go(1) else fail(it) }
                    2 -> if (subs.isBlank()) fail(if (TV) "Escreva a chave ou escolha Pular." else "Cole a chave ou toque em Pular.") else nite.subs.save(subs).let { if (it.isEmpty()) go(1) else fail(it) }
                    3 -> {
                        val a = accountFromLink(if (link) m3u else server) ?: if (link) Account(m3u = m3u.trim()) else Account(serverOf(server), user.trim(), pass.trim())
                        val missing = if (link && a.user.isEmpty()) !a.m3u.startsWith("http", true) else a.server.isEmpty() || a.user.isEmpty() || a.pass.isEmpty()
                        if (missing) fail(if (link) "Cole o link da lista, começando com http." else "Preencha servidor, usuário e senha.")
                        else nite.enter(a).let { if (it.isEmpty()) nite.sound.play("concluir") else fail(it) }
                    }
                }
            } finally { busy = false }
        }
    }
    BackHandler(step > 0 && !busy) { go(-1) }
    FocusLayer(Modifier.fillMaxSize()) {
        Waves(Modifier.fillMaxSize(), push); FocusAgain(step)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = if (TV) 150.dp else 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.End) {
                Round(if (nite.sound.on) "vol" else "mute", if (nite.sound.on) "Desligar o som" else "Ligar o som", sound = null) { nite.sound.set(!nite.sound.on); if (nite.sound.on) nite.sound.startMusic() }
            }
            AnimatedContent(step, Modifier.weight(1f), { val d = if (targetState > initialState) 1 else -1; (slideInHorizontally { it / 4 * d } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * d } + fadeOut()) }, label = "passo") { at ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), if (at == 0) Arrangement.Center else Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
                    when (at) {
                        0 -> { Image(painterResource(R.drawable.logo), "Nite", Modifier.fillMaxWidth(if (TV) .6f else .82f).aspectRatio(1860 / 422f)); T("A sua lista, com cara de cinema.", 18.sp, Modifier.padding(top = 18.dp)) }
                        1 -> KeyStep("Capas e sinopses", "Elas vêm do TMDB, um site grátis. Você só precisa de uma chave sua.", "Crie sua conta grátis", "https://www.themoviedb.org/signup", "Peça uma chave de API, para uso pessoal", "https://www.themoviedb.org/settings/api", tmdb, { tmdb = it }, "Chave do TMDB", error, false, ::next)
                        2 -> KeyStep("Legendas", "Para buscar legendas de filmes e séries. Se pular, ainda dá para abrir um arquivo de legenda seu.", "Crie sua conta no OpenSubtitles", "https://www.opensubtitles.com/pt-BR/users/sign_up", "Crie uma chave em API Consumers", "https://www.opensubtitles.com/pt-BR/consumers", subs, { subs = it }, "Chave do OpenSubtitles", error, true, ::next)
                        else -> {
                            Head("Sua lista", "Use os dados que o seu provedor mandou.")
                            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(18.dp), Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Chip("Usuário e senha", !link, Modifier.weight(1f)) { link = false; error = "" }; Chip("Link M3U", link, Modifier.weight(1f)) { link = true; error = "" } }
                                if (link) Field(m3u, { m3u = it }, "Link da lista", "http://site.com/lista.m3u", type = KeyboardType.Uri, last = true, onDone = ::next)
                                else { Field(server, { server = it }, "Servidor", "http://servidor.com:8080", type = KeyboardType.Uri, modifier = Modifier.firstFocus()); Field(user, { user = it }, "Usuário", "Usuário"); Field(pass, { pass = it }, "Senha", "Senha", secret = true, last = true, onDone = ::next) }
                                T(error.ifEmpty { if (busy) "Entrando. Listas grandes levam um pouco mais." else "Fica guardado só neste aparelho." }, 13.5.sp, color = if (error.isEmpty()) Soft else Color(0xFFFFB4A8))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) Round("back", "Voltar", Modifier.padding(end = 14.dp), 50.dp, sound = null) { if (!busy) go(-1) }
                Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) { repeat(4) { Box(Modifier.size(if (it == step) 24.dp else 7.dp, 5.dp).clip(CircleShape).background(if (it == step) Color.White else Color(0x59FFFFFF))) } }
                if (step in 1..2) Box(Modifier.height(50.dp).tap(sound = null) { if (!busy) go(1) }.padding(horizontal = 16.dp), Alignment.Center) { T("Pular", 15.5.sp, weight = 600) }
                if (busy) Loader(Modifier.padding(horizontal = 30.dp)) else Pill(when (step) { 0 -> "Começar"; 3 -> "Entrar"; else -> "Próximo" }, if (step < 3) Modifier.firstFocus() else Modifier, primary = true, sound = null, onTap = ::next)
            }
        }
    }
}
@Composable private fun Head(title: String, text: String) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { T(title, 34.sp, weight = 800, height = 1.1f); T(text, 16.sp, color = Color(0xFFD0D0D8)) }

@Composable
private fun KeyStep(title: String, text: String, one: String, oneUrl: String, two: String, twoUrl: String, value: String, onValue: (String) -> Unit, label: String, error: String, secret: Boolean, done: () -> Unit) {
    val open = LocalUriHandler.current; Head(title, text)
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(18.dp), Arrangement.spacedBy(16.dp)) {
        listOf(Triple(one, "Criar conta", oneUrl), Triple(two, "Pegar a chave", twoUrl)).forEachIndexed { i, (t, b, url) ->
            Row(verticalAlignment = Alignment.CenterVertically) { Number(i + 1); T(t, 15.sp, Modifier.weight(1f).padding(horizontal = 12.dp)); if (TV) T(url.removePrefix("https://www."), 14.sp, color = Soft) else Chip(b, false) { runCatching { open.openUri(url) } } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) { Number(3); T(if (TV) "Escreva a chave aqui" else "Cole a chave aqui", 15.sp, Modifier.padding(start = 12.dp)) }
        Field(value, onValue, label, label, secret, last = true, onDone = done)
        if (error.isNotEmpty()) T(error, 13.5.sp, color = Color(0xFFFFB4A8))
    }
}
@Composable private fun Number(n: Int) = Box(Modifier.size(28.dp).glass(CircleShape), Alignment.Center) { T("$n", 13.sp, weight = 700) }
