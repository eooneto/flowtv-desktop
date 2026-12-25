package app.nite

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SIDE get() = if (TV) 48.dp else 20.dp
/** Na TV o menu fica em cima, e o conteúdo começa abaixo dele. */
private val TOP get() = if (TV) 92.dp else 14.dp
private val GAP get() = if (TV) 16.dp else 10.dp
private val SHEET = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
fun NiteUi(nite: AppState) = CompositionLocalProvider(LocalNite provides nite) { TvSetup {
    Box(Modifier.fillMaxSize().background(Night)) {
        AnimatedContent(nite.outer, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tela") {
            when (it) { Outer.GUIDE -> GuideScreen(); Outer.LOADING -> LoadingScreen(); Outer.PROFILES -> ProfilesScreen(); Outer.MAIN -> MainScreen() }
        }
        nite.playing?.let { p -> key(p.item.key.takeIf { p.channel == null } ?: "canal") { PlayerScreen(p) } }
        Toast()
    }
} }

@Composable
private fun BoxScope.Toast() {
    val nite = LocalNite.current; var text by remember { mutableStateOf("") }
    LaunchedEffect(nite.toast) { if (nite.toast.isNotEmpty()) { text = nite.toast; delay(2600); nite.toast = "" } }
    AnimatedVisibility(nite.toast.isNotEmpty(), Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp, start = SIDE, end = SIDE), fadeIn() + slideInVertically { it / 2 }, fadeOut()) {
        Box(Modifier.clip(CircleShape).background(Color(0xF22A2A31)).border(1.dp, GlassEdge, CircleShape).padding(horizontal = 20.dp, vertical = 12.dp)) { T(text, 14.5.sp, weight = 600) }
    }
}

@Composable
private fun LoadingScreen() {
    val nite = LocalNite.current
    FocusLayer(Modifier.fillMaxSize()) {
        Waves(Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.Center).padding(30.dp), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), "Nite", Modifier.width(200.dp))
            if (nite.loadError.isEmpty()) Loader() else { T(nite.loadError, 16.sp, align = TextAlign.Center); Pill("Tentar de novo", primary = true) { nite.open() }; Pill("Usar outra lista") { nite.leave() } }
        }
    }
}

// ---------- Perfis ----------
@Composable fun Avatar(n: Int, modifier: Modifier, photo: String = "") = AsyncImage(photo.ifEmpty { "file:///android_asset/avatares/$n.svg" }, null, modifier.clip(CircleShape).background(Card), contentScale = ContentScale.Crop, alignment = androidx.compose.ui.BiasAlignment(0f, -.6f))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilesScreen() {
    val nite = LocalNite.current; var editing by remember { mutableStateOf<Profile?>(if (nite.profiles.isEmpty()) Profile(System.currentTimeMillis(), "", 0, false) else null) }; var manage by remember { mutableStateOf(false) }; var faces by remember { mutableStateOf(false) }
    BackHandler(editing != null && nite.profiles.isNotEmpty()) { editing = null }
    FocusLayer(Modifier.fillMaxSize()) {
        Waves(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(30.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val e = editing
            if (e == null) {
                T(if (manage) "Qual perfil você quer mudar?" else "Quem está assistindo?", 28.sp, weight = 800, align = TextAlign.Center)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(26.dp), maxItemsInEachRow = if (TV) 7 else 2) {
                    nite.profiles.forEach { p ->
                        Column(Modifier.width(124.dp).tap(p.name, shape = RoundedCornerShape(28.dp)) { if (manage) editing = p else nite.choose(p) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box { Avatar(p.avatar, Modifier.size(112.dp).border(2.dp, Color(0x33FFFFFF), CircleShape), p.photo); if (manage) Box(Modifier.size(112.dp).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) { Icon("edit", 28.dp) } }
                            T(p.name, 16.sp, Modifier.padding(top = 10.dp), weight = 650, lines = 1); if (p.kids) T("Infantil", 13.sp, color = Soft)
                        }
                    }
                    if (nite.profiles.size < 6 && !manage) Column(Modifier.width(124.dp).tap("Novo perfil", shape = RoundedCornerShape(28.dp)) { editing = Profile(System.currentTimeMillis(), "", nite.profiles.size % 12, false) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(112.dp).glass(CircleShape), Alignment.Center) { Icon("plus", 32.dp) }; T("Novo perfil", 16.sp, Modifier.padding(top = 10.dp), color = Soft)
                    }
                }
                Pill(if (manage) "Pronto" else "Editar perfis") { manage = !manage }
            } else {
                val old = nite.profiles.any { it.id == e.id }; var sure by remember { mutableStateOf(false) }
                T(if (old) "Editar perfil" else "Crie o seu perfil", 28.sp, weight = 800)
                Avatar(e.avatar, Modifier.size(124.dp).border(2.dp, Color(0x55FFFFFF), CircleShape), e.photo)
                Column(Modifier.widthIn(max = 620.dp).glass(RoundedCornerShape(26.dp)).padding(18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), maxItemsInEachRow = if (TV) 6 else 4) { repeat(12) { n -> Avatar(n, Modifier.size(58.dp).tap("Ícone ${n + 1}") { editing = e.copy(avatar = n, photo = "") }.border(if (n == e.avatar && e.photo.isEmpty()) 3.dp else 0.dp, if (n == e.avatar && e.photo.isEmpty()) Color.White else Color.Transparent, CircleShape)) } }
                    if (nite.vault["tmdb"].isNotEmpty()) Pill("Personagens de filmes e séries", Modifier.fillMaxWidth()) { faces = true }
                    Field(e.name, { editing = e.copy(name = it.take(20)) }, "Nome", "Nome", last = true)
                    Toggle("Perfil infantil", "Mostra só as categorias infantis da lista.", e.kids) { editing = e.copy(kids = it) }
                    Pill("Salvar", Modifier.fillMaxWidth(), primary = true, enabled = e.name.isNotBlank()) { val p = e.copy(name = e.name.trim()); nite.saveProfile(p); editing = null; manage = false; if (!old) nite.choose(p) }
                    if (old) Pill(if (sure) "Toque de novo para excluir" else "Excluir perfil", Modifier.fillMaxWidth()) { if (sure) { nite.removeProfile(e); editing = null; manage = false } else sure = true }
                }
            }
        }
    }
    editing?.let { e -> if (faces) FacesScreen({ faces = false }) { editing = e.copy(photo = it); faces = false } }
}

@Composable
private fun FacesScreen(close: () -> Unit, pick: (String) -> Unit) {
    val nite = LocalNite.current; var query by remember { mutableStateOf("") }; val found = remember { mutableStateListOf<Faces>() }; var busy by remember { mutableStateOf(true) }
    BackHandler { close() }
    LaunchedEffect(query) {
        busy = true; if (query.isNotEmpty()) kotlinx.coroutines.delay(400); found.clear()
        kotlinx.coroutines.coroutineScope { val scope = this; nite.tmdb.faceTitles(query.trim()).map { r -> scope.async { nite.tmdb.faces(r) } }.forEach { it.await()?.let(found::add) } }; busy = false
    }
    FocusLayer(Modifier.fillMaxSize().background(Night)) { LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { Row(Modifier.padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) { Round("back", "Voltar", onTap = close); T("Personagens", 24.sp, Modifier.padding(start = 14.dp), weight = 800) } }
        item { Box(Modifier.padding(SIDE)) { Field(query, { query = it }, "Buscar filme ou série", "Buscar filme ou série", last = true) } }
        items(found.size) { i -> val f = found[i]
            T(f.title, 18.sp, Modifier.padding(start = SIDE, top = 10.dp), weight = 750, lines = 1)
            LazyRow(contentPadding = PaddingValues(horizontal = SIDE, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(f.people.size) { k -> val (name, url) = f.people[k]
                Column(Modifier.width(88.dp).tap(name, shape = RoundedCornerShape(20.dp)) { pick(url) }, horizontalAlignment = Alignment.CenterHorizontally) { Avatar(0, Modifier.size(88.dp), url); T(name, 13.sp, Modifier.padding(top = 7.dp), color = Soft, lines = 1) } } }
        }
        if (found.isEmpty()) item { T(if (busy) "Buscando personagens…" else "Não achei personagens.", 15.sp, Modifier.padding(SIDE), color = Soft) }
    } }
}

@Composable
fun Toggle(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().tap(title, shape = RoundedCornerShape(16.dp), wide = true) { onChange(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 14.dp)) { T(title, 15.5.sp, weight = 650); if (text.isNotEmpty()) T(text, 13.5.sp, color = Soft) }
    Box(Modifier.size(48.dp, 28.dp).clip(CircleShape).background(if (on) Color.White else Color(0x33FFFFFF)).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) Night else Color.White)) }
}

// ---------- Principal ----------
@Composable
private fun MainScreen() {
    val nite = LocalNite.current; val haze = remember { HazeState() }; val page = remember { FocusRequester() }; val menu = remember { FocusRequester() }; val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    BackHandler(nite.tab != Tab.HOME) { nite.tab = Tab.HOME }
    FocusLayer(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().page(page, menu).hazeSource(haze).background(Night)) {
            AnimatedContent(nite.tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "aba") { t -> holder.SaveableStateProvider(t) { when (t) { Tab.HOME -> HomePage(); Tab.MOVIES -> GridPage(Kind.MOVIE); Tab.SERIES -> GridPage(Kind.SERIES); Tab.LIVE -> LivePage(); Tab.SEARCH -> SearchPage() } } }
        }
        if (TV) Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xF208080A), Color(0xB308080A), Color.Transparent))).padding(horizontal = SIDE).padding(top = 18.dp, bottom = 26.dp)) {
            Image(painterResource(R.drawable.logo), "Nite", Modifier.height(24.dp).align(Alignment.CenterStart))
            nite.profile?.let { Avatar(it.avatar, Modifier.align(Alignment.CenterEnd).size(42.dp).downTo(page).tap("Perfil e configurações") { nite.settings = true }.border(1.dp, Color(0x40FFFFFF), CircleShape), it.photo) }
        }
        Row((if (TV) Modifier.align(Alignment.TopCenter).padding(top = 14.dp) else Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp)).glass(CircleShape, haze).padding(5.dp)) {
            Tab.entries.forEach { t ->
                val on = nite.tab == t
                Row(Modifier.height(if (TV) 40.dp else 50.dp).widthIn(min = 54.dp).then(if (TV && on) Modifier.focusRequester(menu) else Modifier).downTo(page).tap(t.label) { nite.tab = t }.clip(CircleShape).background(if (on) Color.White else Color.Transparent).padding(horizontal = 16.dp), Arrangement.Center, Alignment.CenterVertically) {
                    Icon(when (t) { Tab.HOME -> "home"; Tab.MOVIES -> "film"; Tab.SERIES -> "series"; Tab.LIVE -> "live"; Tab.SEARCH -> "search" }, 22.dp, if (on) Night else Ink)
                    AnimatedVisibility(on) { T(t.label, 14.sp, Modifier.padding(start = 8.dp), color = Night, weight = 700, lines = 1) }
                }
            }
        }
        nite.details.forEach { item -> key(item.key) { DetailScreen(item) } }
        AnimatedVisibility(nite.settings, enter = slideInVertically { it / 6 } + fadeIn(), exit = slideOutVertically { it / 6 } + fadeOut()) { SettingsScreen() }
        ItemMenu()
    }
}

fun open(nite: AppState, item: Item) { if (nite.details.none { it.key == item.key }) nite.details.add(item) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomePage() {
    val nite = LocalNite.current; val list = rememberLazyListState(); val height = (LocalConfiguration.current.screenHeightDp * if (TV) .8f else .72f).dp
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 300 } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 120.dp)) {
            item("destaque") {
                val f = nite.featured
                if (f.isEmpty()) Spacer(Modifier.statusBarsPadding().height(76.dp)) else if (TV) TvHero(f, Modifier.height(height).showTop { list.animateScrollToItem(0) }) else {
                    val pager = rememberPagerState { f.size }
                    LaunchedEffect(pager.settledPage, f.size) { delay(8000); if (f.size > 1 && !pager.isScrollInProgress && nite.playing == null && nite.details.isEmpty()) pager.animateScrollToPage((pager.currentPage + 1) % f.size) }
                    Box(Modifier.fillMaxWidth().height(height).graphicsLayer { if (list.firstVisibleItemIndex == 0) translationY = list.firstVisibleItemScrollOffset * .35f }) {
                        HorizontalPager(pager, Modifier.fillMaxSize()) { i -> HeroPage(f[i]) }
                        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), Arrangement.spacedBy(6.dp)) { f.indices.forEach { Box(Modifier.size(if (it == pager.currentPage) 20.dp else 6.dp, 4.dp).clip(CircleShape).background(if (it == pager.currentPage) Color.White else Color(0x59FFFFFF))) } }
                    }
                }
            }
            if (nite.progress.isNotEmpty()) item("vendo") { Shelf("Continuar assistindo") { LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(nite.progress, { it.item.key }) { ContinueCard(it) } } } }
            if (nite.favorites.isNotEmpty()) item("favoritos") { Shelf("Minha lista") { Posters(nite.favorites) } }
            itemsIndexed(nite.rows, { i, r -> "$i${r.title}" }) { _, r -> Shelf(r.title) { Posters(r.items) } }
            if (nite.rows.isEmpty() && nite.progress.isEmpty()) item("vazio") { T(if (nite.profile?.kids == true) "Sua lista não tem uma categoria infantil." else "Sua lista ainda não tem filmes nem séries.", 16.sp, Modifier.fillMaxWidth().padding(40.dp), color = Soft, align = TextAlign.Center) }
        }
        if (!TV) Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(if (scrolled) 0xF008080A else 0x8C08080A), Color.Transparent))).statusBarsPadding().padding(start = SIDE, end = SIDE, top = 8.dp, bottom = 26.dp)) {
            Image(painterResource(R.drawable.logo), "Nite", Modifier.height(24.dp).align(Alignment.CenterStart))
            nite.profile?.let { Avatar(it.avatar, Modifier.align(Alignment.CenterEnd).size(38.dp).tap("Perfil e configurações") { nite.settings = true }.border(1.dp, Color(0x40FFFFFF), CircleShape), it.photo) }
        }
    }
}

@Composable
fun rememberDetails(item: Item): Details? { val nite = LocalNite.current; return produceState(nite.known(item), item.key, nite.tmdb.key) { value = nite.detailsOf(item) }.value }

/** Sombra para o texto se ler por cima da imagem; sempre preta, nunca da cor do filme. */
private val FADE = Brush.verticalGradient(0f to Color(0x4008080A), .3f to Color.Transparent, .55f to Color(0x5908080A), .82f to Color(0xE608080A), 1f to Night)

@Composable
private fun TitleArt(item: Item, d: Details?, center: Boolean) {
    // A imagem é pedida no tamanho original: medir pelo espaço reservado antes de carregar a deixava borrada.
    var ratio by remember(d?.logo) { mutableFloatStateOf(0f) }; val logo = ratio > 0; val width = if (TV) 380f else LocalConfiguration.current.screenWidthDp * .72f
    if (d?.logo?.isNotEmpty() == true) {
        val context = androidx.compose.ui.platform.LocalContext.current; val request = remember(d.logo) { coil3.request.ImageRequest.Builder(context).data(d.logo).size(coil3.size.Size.ORIGINAL).build() }
        AsyncImage(request, item.title, if (logo) Modifier.size(width.dp, minOf(width / ratio, 112f).dp) else Modifier.size(1.dp).alpha(0f), contentScale = ContentScale.Fit, alignment = if (center) Alignment.Center else Alignment.CenterStart,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High, onSuccess = { val i = it.result.image; if (i.height > 0) ratio = i.width / i.height.toFloat() })
    }
    if (!logo) T(item.title, 34.sp, weight = 800, lines = 3, height = 1.08f, align = if (center) TextAlign.Center else TextAlign.Start, shadow = true)
}

@Composable
private fun HeroPage(item: Item) {
    val nite = LocalNite.current; val d = rememberDetails(item); val art = d?.poster?.ifEmpty { null } ?: item.cover.ifEmpty { item.art }
    Box(Modifier.fillMaxSize().block { open(nite, item) }) {
        AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        Box(Modifier.fillMaxSize().background(FADE))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 26.dp).padding(bottom = 30.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            TitleArt(item, d, true)
            if (!d?.meta.isNullOrEmpty()) T(d!!.meta.take(3).joinToString(", "), 14.5.sp, weight = 600, shadow = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { WatchButton(item); Round(if (nite.isFavorite(item)) "check" else "plus", if (nite.isFavorite(item)) "Tirar da Minha lista" else "Pôr na Minha lista", size = 50.dp) { nite.toggle(item) } }
        }
    }
}
@Composable
private fun WatchButton(item: Item, modifier: Modifier = Modifier) {
    val nite = LocalNite.current; val p = nite.progressOf(item)
    Pill(when { p == null -> "Assistir"; p.episode != null -> "Continuar T${p.episode.season} E${p.episode.num}"; else -> "Continuar" }, modifier.firstFocus(), "play", true) { nite.play(item) }
}

/** Destaque da TV: imagem deitada, texto à esquerda. Os botões ficam parados enquanto os títulos se revezam. */
@Composable
private fun TvHero(f: List<Item>, modifier: Modifier) {
    val nite = LocalNite.current; var at by remember { mutableIntStateOf(0) }; val item = f[at % f.size]; val d = rememberDetails(item)
    LaunchedEffect(at, f.size, nite.playing == null && nite.details.isEmpty()) { delay(10_000); if (f.size > 1 && nite.playing == null && nite.details.isEmpty()) at = (at + 1) % f.size }
    Box(modifier.fillMaxWidth()) {
        androidx.compose.animation.Crossfade(item, animationSpec = androidx.compose.animation.core.tween(700), label = "destaque") { WideArt(it) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = SIDE, bottom = 26.dp).width(470.dp), Arrangement.spacedBy(12.dp)) {
            TitleArt(item, d, false); TvFacts(item, d)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { WatchButton(item); Pill("Detalhes") { open(nite, item) }; Round(if (nite.isFavorite(item)) "check" else "plus", if (nite.isFavorite(item)) "Tirar da Minha lista" else "Pôr na Minha lista", size = 50.dp) { nite.toggle(item) } }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = SIDE, bottom = 48.dp), Arrangement.spacedBy(6.dp)) { f.indices.forEach { Box(Modifier.size(if (it == at % f.size) 20.dp else 6.dp, 4.dp).clip(CircleShape).background(if (it == at % f.size) Color.White else Color(0x59FFFFFF))) } }
    }
}
@Composable
private fun WideArt(item: Item) {
    val d = rememberDetails(item)
    Box(Modifier.fillMaxSize()) {
        AsyncImage(d?.backdrop?.ifEmpty { null } ?: item.art.ifEmpty { item.cover }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = androidx.compose.ui.BiasAlignment(0f, -.4f))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF008080A), .38f to Color(0xA608080A), .75f to Color.Transparent))); Box(Modifier.fillMaxSize().background(FADE))
    }
}
@Composable
private fun TvFacts(item: Item, d: Details?) {
    val m = d?.meta?.ifEmpty { null } ?: listOf(item.year).filter { it.isNotEmpty() }; val plot = d?.plot?.ifEmpty { null } ?: item.plot
    if (m.isNotEmpty()) T(m.joinToString(", "), 14.5.sp, weight = 600, shadow = true); if (plot.isNotEmpty()) T(plot, 14.5.sp, color = Color(0xFFD8D8DE), lines = 3, height = 1.45f)
}

@Composable private fun Shelf(title: String, content: @Composable () -> Unit) = Column(Modifier.padding(top = 26.dp)) { T(title, 19.sp, Modifier.padding(start = SIDE, end = SIDE, bottom = 12.dp), weight = 700, lines = 1); content() }
@Composable private fun Posters(l: List<Item>) { val nite = LocalNite.current; LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(if (TV) 16.dp else 10.dp)) { items(l, { it.key }) { Poster(it, Modifier.width(118.dp), onLong = { nite.menu = it }) { open(nite, it) } } } }

@Composable
private fun ContinueCard(p: Progress) {
    val nite = LocalNite.current; val d = rememberDetails(p.item); val art = d?.backdrop?.ifEmpty { null } ?: p.item.art.ifEmpty { p.item.cover }; val shape = RoundedCornerShape(16.dp)
    Box(Modifier.size(232.dp, 132.dp).tap("Continuar ${p.item.title}", onLong = { nite.menu = p.item }, shape = RoundedCornerShape(20.dp)) { nite.play(p.item) }.clip(shape).background(Card).border(1.dp, Color(0x14FFFFFF), shape)) {
        AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color(0xE608080A))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            T(p.item.title, 14.5.sp, weight = 700, lines = 1); T(listOfNotNull(p.episode?.let { "T${it.season} E${it.num}" }, if (p.duration > 0) "faltam ${maxOf(1, (p.duration - p.position) / 60000)} min" else "próximo episódio").joinToString(", "), 12.5.sp, color = Color(0xFFD0D0D8), lines = 1)
            if (p.duration > 0) Bar(p.position / p.duration.toFloat(), Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}

// ---------- Filmes e séries ----------
private enum class Order(val label: String) { LIST("Ordem da lista"), NEW("Mais novos"), NAME("De A a Z") }
@Composable
private fun GridPage(kind: Kind) {
    val nite = LocalNite.current; val c = nite.catalog; val all = if (kind == Kind.MOVIE) c.movies else c.series
    val cats = remember(c) { val used = all.mapTo(HashSet()) { it.cat }; (if (kind == Kind.MOVIE) c.movieCats else c.seriesCats).filter { it.id in used } }
    var cat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; var order by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Order.LIST) }; var pick by remember { mutableStateOf(false) }
    val shown by produceState(emptyList<Item>(), c, cat, order) { value = withContext(Dispatchers.Default) { all.filter { cat.isEmpty() || it.cat == cat }.let { l -> when (order) { Order.LIST -> l; Order.NEW -> l.sortedByDescending { it.added }; Order.NAME -> l.sortedBy { plain(it.name) } } }.distinctBy { it.key } } }
    val grid = rememberLazyGridState(); LaunchedEffect(cat, order) { if (grid.firstVisibleItemIndex > 3) grid.scrollToItem(0) }
    LazyVerticalGrid(GridCells.Adaptive(if (TV) 118.dp else 104.dp), Modifier.fillMaxSize(), grid, PaddingValues(start = SIDE, end = SIDE, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(GAP)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding().showTop { grid.animateScrollToItem(0) }.padding(top = TOP, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { T(if (kind == Kind.MOVIE) "Filmes" else "Séries", 32.sp, Modifier.weight(1f), weight = 800); Round("tune", "Ordenar", size = 44.dp) { pick = true } }
                Chips(cats, cat) { cat = it }
            }
        }
        items(shown, { it.key }) { Poster(it, onLong = { nite.menu = it }) { open(nite, it) } }
        if (all.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { T(if (nite.profile?.kids == true) "Sua lista não tem uma categoria infantil aqui." else "Sua lista não tem nada aqui.", 16.sp, Modifier.padding(40.dp), color = Soft, align = TextAlign.Center) }
    }
    if (pick) Sheet({ pick = false }) { T("Ordenar", 20.sp, Modifier.padding(bottom = 6.dp), weight = 700); Order.entries.forEach { o -> Choice(o.label, order == o) { order = o; pick = false } } }
}
@Composable
private fun Chips(cats: List<Category>, on: String, extra: List<Category> = emptyList(), pick: (String) -> Unit) = LazyRow(Modifier.fillMaxWidth().padding(top = 14.dp).layoutBleed(), contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items(listOf(Category("", "Tudo")) + extra + cats, { "c" + it.id }) { Chip(it.name, on == it.id) { pick(it.id) } }
}
/** Deixa a fileira encostar nas bordas da tela, mesmo dentro de uma grade com margem. */
private fun Modifier.layoutBleed() = layout { m, c -> val s = SIDE.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + s * 2, maxWidth = c.maxWidth + s * 2)); layout(c.maxWidth, p.height) { p.place(-s, 0) } }

// ---------- Ao vivo ----------
@Composable
private fun LivePage() {
    val nite = LocalNite.current; val c = nite.catalog; val cats = remember(c) { val used = c.channels.mapTo(HashSet()) { it.cat }; c.liveCats.filter { it.id in used } }
    var cat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val shown = remember(c, cat, nite.favChannels) { c.channels.filter { cat.isEmpty() || (cat == "*" && it.key in nite.favChannels) || it.cat == cat } }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = SIDE, end = SIDE, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(if (TV) 14.dp else 8.dp)) {
        item { Column(Modifier.statusBarsPadding().showTop { list.animateScrollToItem(0) }.padding(top = TOP, bottom = 8.dp)) { Row(verticalAlignment = Alignment.Bottom) { T("Ao vivo", 32.sp, weight = 800); if (TV) T("Segure OK em um canal para favoritar.", 13.5.sp, Modifier.padding(start = 16.dp, bottom = 7.dp), color = Soft) }; Chips(cats, cat, if (nite.favChannels.isNotEmpty()) listOf(Category("*", "Favoritos")) else emptyList()) { cat = it } } }
        items(shown, { it.key }) { ChannelRow(it, false) { nite.play(it, shown) } }
        if (shown.isEmpty()) item { T(if (c.channels.isEmpty()) (if (nite.profile?.kids == true) "Sua lista não tem canais infantis." else "Sua lista não tem canais ao vivo.") else "Nenhum canal aqui ainda.", 16.sp, Modifier.fillMaxWidth().padding(40.dp), color = Soft, align = TextAlign.Center) }
    }
}
@Composable
fun ChannelRow(c: Channel, on: Boolean, onTap: () -> Unit) {
    val nite = LocalNite.current; val shape = RoundedCornerShape(18.dp)
    // Só pergunta a programação de quem parou na tela, para não encher o servidor de pedidos.
    val show by produceState<Xtream.Show?>(null, c.key) { delay(450); val now = System.currentTimeMillis() / 1000; value = nite.guide(c).let { l -> l.firstOrNull { now in it.start until it.end } } }
    Row(Modifier.fillMaxWidth().tap(c.name, onLong = if (TV) { { nite.toggle(c) } } else null, shape = RoundedCornerShape(22.dp), wide = true, onTap = onTap).clip(shape).background(if (on) Color(0x33FFFFFF) else Color(0x12FFFFFF)).border(1.dp, Color(0x14FFFFFF), shape).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(66.dp, 48.dp).clip(RoundedCornerShape(11.dp)).background(Color(0x59000000)), Alignment.Center) { Image(painterResource(R.drawable.ondas), null, Modifier.width(28.dp), alpha = if (c.logo.isEmpty()) .35f else 0f); if (c.logo.isNotEmpty()) AsyncImage(c.logo, null, Modifier.fillMaxSize().padding(6.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            T(c.name, 16.sp, weight = 650, lines = 1); show?.let { s -> T(s.title, 13.5.sp, color = Soft, lines = 1); Bar(((System.currentTimeMillis() / 1000 - s.start).toFloat() / (s.end - s.start)), Modifier.fillMaxWidth().padding(top = 7.dp)) }
        }
        val fav = c.key in nite.favChannels
        if (TV) { if (fav) Icon("heart", 20.dp, solid = true, modifier = Modifier.padding(end = 10.dp)) } else Box(Modifier.size(44.dp).tap(if (fav) "Tirar dos favoritos" else "Pôr nos favoritos") { nite.toggle(c) }, Alignment.Center) { Icon("heart", 20.dp, if (fav) Color.White else Color(0x80FFFFFF), fav) }
    }
}

// ---------- Busca ----------
@Composable
private fun SearchPage() {
    val nite = LocalNite.current; var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val found by produceState<List<Any>?>(null, text, nite.catalog) { if (text.isBlank()) { value = null; return@produceState }; delay(180); value = withContext(Dispatchers.Default) { nite.search(text) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal = SIDE).padding(top = TOP, bottom = 14.dp), Arrangement.spacedBy(14.dp)) { T("Buscar", 32.sp, weight = 800); Field(text, { text = it }, "Buscar", "Filme, série ou canal", last = true, icon = "search") { keyboard?.hide() } }
        val r = found
        LazyVerticalGrid(GridCells.Adaptive(if (TV) 118.dp else 104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SIDE, end = SIDE, top = if (TV) 14.dp else 0.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(GAP)) {
            if (r != null) {
                val ch = r.filterIsInstance<Channel>(); val it2 = r.filterIsInstance<Item>().distinctBy { it.key }
                items(ch, { it.key }, { GridItemSpan(maxLineSpan) }) { ChannelRow(it, false) { nite.play(it, ch) } }
                items(it2, { it.key }) { Poster(it, onLong = { nite.menu = it }) { keyboard?.hide(); open(nite, it) } }
                if (r.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { T("Nada com esse nome na sua lista.", 16.sp, Modifier.padding(40.dp), color = Soft, align = TextAlign.Center) }
            } else items(nite.rows.firstOrNull()?.items.orEmpty(), { it.key }) { Poster(it, onLong = { nite.menu = it }) { open(nite, it) } }
        }
    }
}

// ---------- Ficha ----------
@Composable
private fun DetailScreen(item: Item) {
    val nite = LocalNite.current; val d = rememberDetails(item); val uri = LocalUriHandler.current; val list = rememberLazyListState(); val haze = remember { HazeState() }
    BackHandler(nite.playing == null && nite.details.lastOrNull()?.key == item.key) { nite.details.remove(item) }
    var failed by remember { mutableStateOf(false) }
    val eps by produceState<List<Episode>?>(null, item.key) { if (item.kind == Kind.SERIES) value = try { nite.episodes(item) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed = true; emptyList() } }
    var season by remember { mutableIntStateOf(-1) }; val seasons = eps?.map { it.season }?.distinct().orEmpty()
    LaunchedEffect(eps) { if (season < 0 && seasons.isNotEmpty()) season = nite.progressOf(item)?.episode?.season?.takeIf { it in seasons } ?: seasons.firstOrNull { it > 0 } ?: seasons[0] }
    val extra by produceState(emptyMap<Int, Triple<String, String, String>>(), d?.tmdb, season) { value = if ((d?.tmdb ?: 0) > 0 && season >= 0) nite.tmdb.season(d!!.tmdb, season) else emptyMap() }
    var enter by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { enter = true }; val a by androidx.compose.animation.core.animateFloatAsState(if (enter) 1f else 0f, androidx.compose.animation.core.tween(280), label = "ficha")
    val height = (LocalConfiguration.current.screenHeightDp * .62f).dp
    FocusLayer(Modifier.fillMaxSize().graphicsLayer { alpha = a; val s = .96f + .04f * a; scaleX = s; scaleY = s }.background(Night).block()) {
        LazyColumn(Modifier.fillMaxSize().hazeSource(haze), list, contentPadding = PaddingValues(bottom = 60.dp)) {
            if (TV) item {
                Box(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * .88f).dp).showTop { list.animateScrollToItem(0) }) {
                    WideArt(item)
                    Column(Modifier.align(Alignment.BottomStart).padding(start = SIDE, bottom = 24.dp).width(520.dp), Arrangement.spacedBy(14.dp)) {
                        TitleArt(item, d, false); TvFacts(item, d)
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            WatchButton(item); if (d?.trailer?.isNotEmpty() == true) Pill("Ver trailer") { runCatching { uri.openUri("https://www.youtube.com/watch?v=${d.trailer}") } }
                            Round(if (nite.isFavorite(item)) "check" else "plus", if (nite.isFavorite(item)) "Tirar da Minha lista" else "Pôr na Minha lista", size = 50.dp) { nite.toggle(item) }
                        }
                        nite.progressOf(item)?.takeIf { it.duration > 0 }?.let { Bar(it.position / it.duration.toFloat(), Modifier.width(300.dp)) }
                    }
                }
            } else item {
                Box(Modifier.fillMaxWidth().height(height)) {
                    AsyncImage(d?.poster?.ifEmpty { null } ?: item.cover.ifEmpty { d?.backdrop }, null, Modifier.fillMaxSize().graphicsLayer { if (list.firstVisibleItemIndex == 0) translationY = list.firstVisibleItemScrollOffset * .4f }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                    Box(Modifier.fillMaxSize().background(FADE))
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = SIDE), Arrangement.spacedBy(10.dp)) { TitleArt(item, d, false); val m = d?.meta?.ifEmpty { null } ?: listOf(item.year).filter { it.isNotEmpty() }; if (m.isNotEmpty()) T(m.joinToString(", "), 14.5.sp, color = Color(0xFFD8D8DE), weight = 600) }
                }
            }
            if (!TV) item {
                Column(Modifier.padding(horizontal = SIDE).padding(top = 18.dp), Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { WatchButton(item, Modifier.weight(1f)); Round(if (nite.isFavorite(item)) "check" else "plus", if (nite.isFavorite(item)) "Tirar da Minha lista" else "Pôr na Minha lista", size = 50.dp) { nite.toggle(item) } }
                    nite.progressOf(item)?.takeIf { it.duration > 0 }?.let { Bar(it.position / it.duration.toFloat(), Modifier.fillMaxWidth()) }
                    var all by remember { mutableStateOf(false) }; val plot = d?.plot?.ifEmpty { null } ?: item.plot
                    if (plot.isNotEmpty()) Box(Modifier.tap(sound = null) { all = !all }) { T(plot, 15.5.sp, color = Color(0xFFD8D8DE), lines = if (all) 99 else 4, height = 1.5f) }
                    if (d?.trailer?.isNotEmpty() == true) Pill("Ver trailer", icon = "play") { runCatching { uri.openUri("https://www.youtube.com/watch?v=${d.trailer}") } }
                }
            }
            if (item.kind == Kind.SERIES) {
                item { Column(Modifier.padding(top = 28.dp)) { T("Episódios", 19.sp, Modifier.padding(horizontal = SIDE), weight = 700); if (seasons.size > 1) LazyRow(Modifier.padding(top = 12.dp), contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(seasons) { Chip(if (it == 0) "Especiais" else "Temporada $it", it == season) { season = it } } }; Spacer(Modifier.height(12.dp)) } }
                val l = eps
                if (l == null) item { Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { Loader() } } else if (l.isEmpty()) item { T(if (failed) "Não consegui carregar os episódios. Confira a conexão e abra de novo." else "Esta série ainda não tem episódios na lista.", 15.sp, Modifier.padding(SIDE), color = Soft) }
                items(l.orEmpty().filter { it.season == season }, { "ep" + it.id }) { e -> EpisodeRow(item, e, extra[e.num]) }
            }
            if (!d?.cast.isNullOrEmpty()) item { Shelf("Elenco") { LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(d!!.cast) { p -> Column(Modifier.width(82.dp).then(if (TV) Modifier.tap(p.name, null, shape = RoundedCornerShape(20.dp)) {} else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(74.dp).clip(CircleShape).background(Color(0xFF1D1D23)), Alignment.Center) { T(p.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), 20.sp, color = Soft, weight = 700); if (p.photo.isNotEmpty()) AsyncImage(p.photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                T(p.name, 12.5.sp, Modifier.padding(top = 8.dp), weight = 650, lines = 2, align = TextAlign.Center); if (p.role.isNotEmpty()) T(p.role, 12.sp, color = Soft, lines = 1) } } } } }
            if (!d?.similar.isNullOrEmpty()) item { Shelf("Parecidos na sua lista") { Posters(d!!.similar) } }
        }
        if (!TV) Round("back", "Voltar", Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp), haze = haze, sound = "voltar") { nite.details.remove(item) }
    }
}
@Composable
private fun EpisodeRow(item: Item, e: Episode, x: Triple<String, String, String>?) {
    val nite = LocalNite.current; val p = nite.progressOf(item)?.takeIf { it.episode?.id == e.id }; val seen = "ep:${e.id}" in nite.seen; val shape = RoundedCornerShape(13.dp)
    val art = x?.third?.ifEmpty { null } ?: e.image; val name = if (e.title.startsWith("Episódio ")) x?.first?.ifEmpty { null } ?: e.title else e.title
    Row(Modifier.fillMaxWidth().padding(horizontal = if (TV) SIDE - 12.dp else 0.dp, vertical = if (TV) 6.dp else 0.dp).tap("Episódio ${e.num}, $name", shape = RoundedCornerShape(20.dp), wide = true) { nite.play(item, e) }.padding(horizontal = if (TV) 12.dp else SIDE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(130.dp, 74.dp).clip(shape).background(Color(0xFF1D1D23)).border(1.dp, Color(0x14FFFFFF), shape), Alignment.Center) {
            Image(painterResource(R.drawable.ondas), null, Modifier.width(34.dp), alpha = .2f); if (art.isNotEmpty()) AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x8C000000)), Alignment.Center) { Icon(if (seen) "check" else "play", 13.dp) }
            if (p != null && p.duration > 0) Bar(p.position / p.duration.toFloat(), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp).alpha(if (seen && p == null) .6f else 1f)) {
            T("${e.num}. $name", 15.sp, weight = 650, lines = 2); val sub = if (e.seconds > 60) "${e.seconds / 60} min" else ""; val plot = x?.second?.ifEmpty { null } ?: e.plot
            if (sub.isNotEmpty() || plot.isNotEmpty()) T(listOf(sub, plot).filter { it.isNotEmpty() }.joinToString(". "), 13.sp, color = Soft, lines = 2)
        }
    }
}

// ---------- Folhas que sobem de baixo ----------
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    var on by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { on = true }
    BackHandler { onClose() }
    FocusLayer(Modifier.fillMaxSize().background(Color(0x99000000)).block(onClose)) {
        AnimatedVisibility(on, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn()) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(SHEET).background(Color(0xF517171C)).border(1.dp, GlassEdge, SHEET).block().navigationBarsPadding().padding(20.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp).size(38.dp, 4.dp).clip(CircleShape).background(Color(0x40FFFFFF))); content()
            }
        }
    }
}
@Composable
fun Choice(text: String, on: Boolean = false, sub: String = "", icon: String? = null, onTap: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = if (TV) 8.dp else 0.dp).tap(shape = RoundedCornerShape(14.dp), wide = true, onTap = onTap).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, 21.dp, solid = false); Spacer(Modifier.width(16.dp)) }
    Column(Modifier.weight(1f)) { T(text, 15.5.sp, weight = if (on) 700 else 550, lines = 2); if (sub.isNotEmpty()) T(sub, 13.sp, color = Soft, lines = 2) }
    if (on) Icon("check", 20.dp)
}
@Composable
private fun ItemMenu() {
    val nite = LocalNite.current; val i = nite.menu ?: return; fun close() { nite.menu = null }
    Sheet(::close) {
        T(i.title, 20.sp, Modifier.padding(bottom = 8.dp), weight = 700, lines = 2)
        Choice("Assistir", icon = "play") { close(); nite.play(i) }; Choice("Ver detalhes", icon = "list") { close(); open(nite, i) }
        Choice(if (nite.isFavorite(i)) "Tirar da Minha lista" else "Pôr na Minha lista", icon = if (nite.isFavorite(i)) "check" else "plus") { nite.toggle(i); close() }
        if (nite.progressOf(i) != null) Choice("Tirar de Continuar assistindo", icon = "close") { nite.forget(i); close() }
    }
}

// ---------- Configurações ----------
@Composable
private fun SettingsScreen() {
    val nite = LocalNite.current; val scope = rememberCoroutineScope(); val uri = LocalUriHandler.current
    BackHandler { nite.settings = false }
    var tmdb by remember { mutableStateOf("") }; var tmdbSaid by remember { mutableStateOf("") }; var subs by remember { mutableStateOf("") }; var user by remember { mutableStateOf(nite.vault["subsUser"]) }; var pass by remember { mutableStateOf("") }; var subsSaid by remember { mutableStateOf("") }
    var autoNext by remember { mutableStateOf(nite.store.flag("proximo", true)) }; var sure by remember { mutableStateOf(false) }
    FocusLayer(Modifier.fillMaxSize().background(Night).block()) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(horizontal = if (TV) 170.dp else SIDE, vertical = if (TV) 32.dp else SIDE), Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { T("Configurações", 28.sp, Modifier.weight(1f), weight = 800); Round("close", "Fechar", sound = "voltar") { nite.settings = false } }
        nite.profile?.let { p -> Block { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(p.avatar, Modifier.size(52.dp), p.photo); T(p.name, 17.sp, Modifier.weight(1f).padding(horizontal = 14.dp), weight = 700, lines = 1); Chip("Trocar", false) { nite.switchProfile() } } } }
        Block { Toggle("Sons do app", "Toque dos botões e música da abertura.", nite.sound.on) { nite.sound.set(it) }; Toggle("Próximo episódio sozinho", "Quando um episódio acaba, o seguinte começa.", autoNext) { autoNext = it; nite.store.flag("proximo", true, it) } }
        Block {
            T("Capas e sinopses", 17.sp, weight = 700); T(if (nite.tmdb.key.isEmpty()) "Usa a sua chave grátis do TMDB." else "Chave do TMDB guardada.", 14.sp, color = Soft)
            Field(tmdb, { tmdb = it }, "Chave do TMDB", if (nite.tmdb.key.isEmpty()) "Chave do TMDB" else "Trocar a chave", last = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Salvar", primary = true, enabled = tmdb.isNotBlank(), height = 44.dp) { scope.launch { tmdbSaid = "Conferindo…"; tmdbSaid = nite.tmdb.save(tmdb).ifEmpty { tmdb = ""; nite.loadHot(); "Pronto. As capas já estão chegando." } } }; if (!TV) Pill("Pegar a chave", height = 44.dp) { runCatching { uri.openUri("https://www.themoviedb.org/settings/api") } } }
            if (tmdbSaid.isNotEmpty()) T(tmdbSaid, 14.sp)
        }
        Block {
            T("Legendas da internet", 17.sp, weight = 700); T("Usa a sua chave grátis do OpenSubtitles. Só com a chave são 5 downloads por dia; com usuário e senha da conta, sobe para 20.", 14.sp, color = Soft)
            Field(subs, { subs = it }, "Chave do OpenSubtitles", if (nite.subs.ready) "Chave guardada" else "Chave de API", secret = true); Field(user, { user = it }, "Usuário do OpenSubtitles", "Usuário (opcional)"); Field(pass, { pass = it }, "Senha do OpenSubtitles", "Senha (opcional)", secret = true, last = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Salvar", primary = true, enabled = subs.isNotBlank() || (nite.subs.ready && pass.isNotBlank()), height = 44.dp) { scope.launch { subsSaid = "Conferindo…"; subsSaid = nite.subs.save(subs, if (pass.isBlank()) "" else user, pass).ifEmpty { subs = ""; pass = ""; "Pronto. As legendas aparecem nas opções do player." } } }; if (!TV) Pill("Pegar a chave", height = 44.dp) { runCatching { uri.openUri("https://www.opensubtitles.com/pt-BR/consumers") } } }
            if (subsSaid.isNotEmpty()) T(subsSaid, 14.sp)
        }
        Block {
            T("Sua lista", 17.sp, weight = 700); T(nite.account?.let { if (it.m3u.isNotEmpty()) "Lista M3U" else it.user }.orEmpty() + ": ${nite.catalog.movies.size} filmes, ${nite.catalog.series.size} séries e ${nite.catalog.channels.size} canais.", 14.sp, color = Soft)
            Pill(if (nite.refreshing) "Atualizando…" else "Atualizar a lista", Modifier.fillMaxWidth(), enabled = !nite.refreshing, height = 46.dp) { nite.refresh() }
            Pill(if (sure) "Toque de novo para sair" else "Sair e usar outra lista", Modifier.fillMaxWidth(), height = 46.dp) { if (sure) nite.leave() else sure = true }
        }
        T("Nite ${BuildConfig.VERSION_NAME}. Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB. O Nite não traz canais nem filmes: ele toca a lista que você já tem.", 12.5.sp, color = Color(0xFF8E8E98))
    } }
}
@Composable private fun Block(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(18.dp), Arrangement.spacedBy(12.dp), content = content)
