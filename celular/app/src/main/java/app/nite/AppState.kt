package app.nite

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class Outer { GUIDE, LOADING, PROFILES, MAIN }
enum class Tab(val label: String) { HOME("Início"), MOVIES("Filmes"), SERIES("Séries"), LIVE("Ao vivo"), SEARCH("Buscar") }
data class Playing(val item: Item, val episode: Episode? = null, val episodes: List<Episode> = emptyList(), val channel: Channel? = null, val channels: List<Channel> = emptyList())
data class Shelf(val title: String, val items: List<Item>)

class Sounds(context: Context, private val store: Store) {
    private val app = context.applicationContext
    private val pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = mapOf("toque" to R.raw.toque, "avancar" to R.raw.avancar, "voltar" to R.raw.voltar, "erro" to R.raw.erro, "abrir" to R.raw.abrir, "concluir" to R.raw.concluir).mapValues { pool.load(app, it.value, 1) }
    private var music: MediaPlayer? = null
    var on by mutableStateOf(store.flag("sons", true)); private set
    fun set(value: Boolean) { on = value; store.flag("sons", true, value); if (!value) stopMusic() }
    fun play(name: String) { if (on) ids[name]?.let { pool.play(it, .5f, .5f, 1, 0, 1f) } }
    fun startMusic() {
        if (!on || music != null) return
        music = runCatching { MediaPlayer.create(app, R.raw.guia)?.apply { isLooping = true; setVolume(.35f, .35f); start() } }.getOrNull()
    }
    fun stopMusic() { runCatching { music?.stop(); music?.release() }; music = null }
}

class AppState(val app: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val vault = Vault(app); val store = Store(app)
    val tmdb = Tmdb(vault); val subs = Subs(vault, File(app.filesDir, "legendas"))
    val sound = Sounds(app, store)
    private val cache = Cache(File(app.filesDir, "lista"), vault)

    var outer by mutableStateOf(Outer.LOADING)
    var account by mutableStateOf<Account?>(null); private set
    var loadError by mutableStateOf("")
    var refreshing by mutableStateOf(false); private set
    var profiles by mutableStateOf<List<Profile>>(emptyList()); private set
    var profile by mutableStateOf<Profile?>(null); private set
    private var full = Catalog()
    var catalog by mutableStateOf(Catalog()); private set
    var featured by mutableStateOf<List<Item>>(emptyList()); private set
    var rows by mutableStateOf<List<Shelf>>(emptyList()); private set
    private var hot: List<Shelf> = emptyList()

    var tab by mutableStateOf(Tab.HOME)
    val details = mutableStateListOf<Item>()
    var playing by mutableStateOf<Playing?>(null)
    var settings by mutableStateOf(false)
    var menu by mutableStateOf<Item?>(null)
    var toast by mutableStateOf("")

    var progress by mutableStateOf<List<Progress>>(emptyList()); private set
    var favorites by mutableStateOf<List<Item>>(emptyList()); private set
    var favChannels by mutableStateOf<Set<String>>(emptySet()); private set
    var seen by mutableStateOf<Set<String>>(emptySet()); private set

    private val xtream get() = account?.takeIf { it.m3u.isEmpty() }?.let { Xtream(it, cache) }
    private val accountKey get() = Integer.toHexString((account?.id ?: "").hashCode())
    private fun key(name: String) = "$name:$accountKey:${profile?.id}"

    // ---------- Entrada ----------
    fun start() {
        val saved = runCatching { JSONObject(vault["conta"]) }.getOrNull()
        if (saved == null) { outer = Outer.GUIDE; return }
        account = Account(saved.str("s"), saved.str("u"), saved.str("p"), saved.str("m")); open()
    }
    fun open() = scope.launch {
        outer = Outer.LOADING; loadError = ""
        try { full = read(false); profiles = store.profiles(accountKey); outer = Outer.PROFILES }
        catch (e: CancellationException) { throw e } catch (e: Exception) { loadError = e.message ?: "Não consegui abrir a sua lista."; return@launch }
        if (cache.age > 12 * 3600_000L) refresh(true)
    }
    private suspend fun read(fresh: Boolean): Catalog = withContext(Dispatchers.Default) {
        val a = account!!; if (a.m3u.isNotEmpty()) loadM3u(a.m3u, cache, fresh) else Xtream(a, cache).load(fresh)
    }
    /** Devolve a mensagem de erro, ou vazio quando entrou. */
    suspend fun enter(a: Account): String {
        val old = account
        return try {
            if (a.m3u.isEmpty()) Xtream(a).check()
            account = a; cache.clear(); full = read(true)
            vault["conta"] = JSONObject().put("s", a.server).put("u", a.user).put("p", a.pass).put("m", a.m3u).toString()
            episodeCache.clear(); profiles = store.profiles(accountKey); outer = Outer.PROFILES; ""
        } catch (e: CancellationException) { account = old; throw e } catch (e: Exception) { account = old; e.message ?: "Não consegui entrar." }
    }
    fun refresh(quiet: Boolean = false) = scope.launch {
        if (refreshing) return@launch
        refreshing = true
        try { full = read(true); episodeCache.clear(); show(); if (!quiet) toast = "Lista atualizada." }
        catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) toast = "Não consegui atualizar a lista." } finally { refreshing = false }
    }
    fun leave() { vault["conta"] = ""; cache.clear(); account = null; full = Catalog(); catalog = full; profile = null; settings = false; details.clear(); outer = Outer.GUIDE }

    // ---------- Perfis ----------
    fun saveProfile(p: Profile) { profiles = if (profiles.any { it.id == p.id }) profiles.map { if (it.id == p.id) p else it } else profiles + p; store.profiles(accountKey, profiles) }
    fun removeProfile(p: Profile) {
        profiles = profiles - p; store.profiles(accountKey, profiles)
        store.prefs.edit().apply { listOf("vendo", "favoritos", "canais", "vistos").forEach { remove("$it:$accountKey:${p.id}") } }.apply()
    }
    fun choose(p: Profile) = scope.launch {
        profile = p; tab = Tab.HOME; details.clear()
        progress = store.list(key("vendo")).mapNotNull { o -> runCatching { Progress(itemOf(o.getJSONObject("i")), o.optJSONObject("e")?.let(::episodeOf), o.getLong("p"), o.getLong("d")) }.getOrNull() }
        favorites = store.list(key("favoritos")).mapNotNull { runCatching { itemOf(it) }.getOrNull() }
        favChannels = store.prefs.getStringSet(key("canais"), emptySet())!!.toSet(); seen = store.prefs.getStringSet(key("vistos"), emptySet())!!.toSet()
        hot = emptyList(); featured = emptyList(); show(); outer = Outer.MAIN
    }
    fun switchProfile() { settings = false; details.clear(); outer = Outer.PROFILES }

    private suspend fun show() {
        val c = withContext(Dispatchers.Default) { if (profile?.kids == true) forKids(full) else full }
        catalog = c; rows = withContext(Dispatchers.Default) { homeRows(c) }
        if (featured.isEmpty()) featured = withContext(Dispatchers.Default) { c.series.filter { it.art.isNotEmpty() }.sortedByDescending { it.added }.take(5).ifEmpty { c.movies.filter { it.cover.isNotEmpty() }.sortedByDescending { it.added }.take(5) } }
        loadHot()
    }
    fun loadHot() = scope.launch {
        val c = catalog; if (tmdb.key.isEmpty()) return@launch
        val now = async(Dispatchers.Default) { tmdb.popular("movie/now_playing", Kind.MOVIE, c) }
        val m = async(Dispatchers.Default) { tmdb.popular("movie/popular", Kind.MOVIE, c) }; val s = async(Dispatchers.Default) { tmdb.popular("tv/popular", Kind.SERIES, c) }
        hot = listOf(Shelf("Filmes em alta", m.await()), Shelf("Séries em alta", s.await())).filter { it.items.size > 2 }
        val top = (now.await().take(4) + s.await().take(3)).filter { it.art.isNotEmpty() }.ifEmpty { m.await().take(5) }
        if (c === catalog) { if (top.isNotEmpty()) featured = top; rows = withContext(Dispatchers.Default) { homeRows(c) } }
    }
    private fun homeRows(c: Catalog): List<Shelf> {
        val byMovie = c.movies.groupBy { it.cat }; val bySeries = c.series.groupBy { it.cat }
        fun cats(l: List<Category>, g: Map<String, List<Item>>) = l.filterNot(::adultCategory).mapNotNull { k -> g[k.id]?.takeIf { it.size > 2 }?.let { Shelf(k.name, it.take(20)) } }.take(9)
        val a = cats(c.movieCats, byMovie); val b = cats(c.seriesCats, bySeries)
        val adult = (c.movieCats + c.seriesCats).filter(::adultCategory).map { it.id }.toSet()
        fun fresh(t: String, l: List<Item>) = Shelf(t, l.asSequence().filter { it.added > 0 && it.cat !in adult }.sortedByDescending { it.added }.take(20).toList())
        return (hot + fresh("Filmes que chegaram", c.movies) + fresh("Séries atualizadas", c.series)).filter { it.items.size > 2 } + (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
    }
    private fun forKids(c: Catalog): Catalog {
        val m = c.movieCats.filter(::kidsCategory); val s = c.seriesCats.filter(::kidsCategory); val l = c.liveCats.filter(::kidsCategory)
        fun ids(x: List<Category>) = x.map { it.id }.toSet()
        val mi = ids(m); val si = ids(s); val li = ids(l)
        return Catalog(c.movies.filter { it.cat in mi }, c.series.filter { it.cat in si }, c.channels.filter { it.cat in li }, m, s, l, c.episodes)
    }

    // ---------- Título ----------
    private val detailCache = HashMap<String, Details>()
    private val episodeCache = HashMap<String, List<Episode>>()
    fun known(item: Item) = detailCache[item.key]
    suspend fun detailsOf(item: Item): Details = detailCache["${item.key}"] ?: withContext(Dispatchers.Default) {
        tmdb.details(item, catalog) ?: try {
            val i = xtream?.info(item) ?: JSONObject()
            val year = i.str("releasedate").ifEmpty { i.str("releaseDate") }.take(4).ifEmpty { item.year }
            Details(0, i.optJSONArray("backdrop_path")?.optString(0).orEmpty().ifEmpty { item.art }, "", "", i.str("plot").ifEmpty { i.str("description") }.ifEmpty { item.plot },
                listOf(year, i.str("genre").ifEmpty { item.genre }.lowercase()).filter { it.isNotEmpty() }, i.str("cast").ifEmpty { i.str("actors") }.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(10).map { Person(it, "", "") })
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Details(plot = item.plot, backdrop = item.art) }
    }.also { if (it.tmdb > 0) detailCache[item.key] = it }
    suspend fun episodes(item: Item): List<Episode> = episodeCache[item.id] ?: (full.episodes[item.id] ?: xtream?.episodes(item).orEmpty()).also { episodeCache[item.id] = it }
    suspend fun guide(c: Channel) = try { xtream?.guide(c.versions[0]).orEmpty() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    fun address(item: Item, episode: Episode?): String = when {
        episode != null -> episode.url.ifEmpty { full.episodes[item.id]?.firstOrNull { it.id == episode.id }?.url ?: xtream?.url(Kind.SERIES, episode.id, episode.ext).orEmpty() }
        item.url.isNotEmpty() -> item.url
        account?.m3u?.isNotEmpty() == true -> full.movies.firstOrNull { it.id == item.id }?.url.orEmpty()
        else -> xtream?.url(item.kind, item.id, item.ext).orEmpty()
    }

    // ---------- Assistir ----------
    fun progressOf(item: Item) = progress.firstOrNull { it.item.key == item.key }
    fun play(item: Item, episode: Episode? = null) = scope.launch {
        if (item.kind != Kind.SERIES) { playing = Playing(item); return@launch }
        val all = try { episodes(item) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        val want = episode ?: progressOf(item)?.episode
        val ep = want?.let { w -> all.firstOrNull { it.id == w.id } } ?: want ?: all.firstOrNull { it.season > 0 } ?: all.firstOrNull()
        if (ep == null) toast = "Esta série ainda não tem episódios na lista." else playing = Playing(item, ep, all)
    }
    fun play(c: Channel, among: List<Channel>) { playing = Playing(c.versions[0], channel = c, channels = among) }

    fun savePosition(p: Playing, pos: Long, dur: Long) {
        if (p.channel != null || dur <= 0 || (pos < 15_000 && progressOf(p.item) == null)) return
        val rest = progress.filter { it.item.key != p.item.key }; val item = p.item.copy(url = "")
        if (pos < dur * .95) { store(listOf(Progress(item, p.episode, pos, dur)) + rest); return }
        markSeen(if (p.episode != null) "ep:${p.episode.id}" else item.key)
        // Terminou o episódio: "Continuar" passa a apontar para o próximo.
        val next = p.episode?.let { e -> p.episodes.getOrNull(p.episodes.indexOfFirst { it.id == e.id } + 1) }
        store(if (next != null) listOf(Progress(item, next, 0, 0)) + rest else rest)
    }
    private fun store(l: List<Progress>) { progress = l.take(40); store.list(key("vendo"), progress.map { JSONObject().put("i", it.item.json()).put("e", it.episode?.json()).put("p", it.position).put("d", it.duration) }) }
    fun forget(item: Item) = store(progress.filter { it.item.key != item.key })
    private fun markSeen(k: String) { seen = seen + k; store.prefs.edit().putStringSet(key("vistos"), seen).apply() }
    fun isFavorite(item: Item) = favorites.any { it.key == item.key }
    fun toggle(item: Item) {
        val had = isFavorite(item); favorites = if (had) favorites.filter { it.key != item.key } else listOf(item.copy(url = "")) + favorites
        store.list(key("favoritos"), favorites.map { it.json() }); toast = if (had) "Saiu da Minha lista." else "Está na Minha lista."
    }
    fun toggle(c: Channel) { favChannels = if (c.key in favChannels) favChannels - c.key else favChannels + c.key; store.prefs.edit().putStringSet(key("canais"), favChannels).apply() }

    fun search(text: String): List<Any> {
        val words = plain(text).split(' ').filter { it.isNotEmpty() }; if (words.isEmpty()) return emptyList()
        fun hit(n: String) = plain(n).let { p -> words.all(p::contains) }
        fun rank(n: String) = plain(n).let { if (it.startsWith(words[0])) 0 else if (" ${words[0]}" in it) 1 else 2 }
        return catalog.channels.asSequence().filter { hit(it.name) }.take(6).toList() + (catalog.movies.asSequence() + catalog.series.asSequence()).filter { hit(it.name) }.take(300).sortedBy { rank(it.name) }.take(90).toList()
    }
}
