package app.nite

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.net.URLEncoder

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** Quem cola o link get.php já entrega servidor, usuário e senha. */
fun accountFromLink(text: String): Account? {
    val u = runCatching { android.net.Uri.parse(text.trim()) }.getOrNull() ?: return null
    if (u.path?.endsWith("get.php") != true) return null
    val user = u.getQueryParameter("username"); val pass = u.getQueryParameter("password")
    if (user.isNullOrEmpty() || pass.isNullOrEmpty()) return null
    return Account(server = "${u.scheme}://${u.encodedAuthority}", user = user, pass = pass)
}
fun serverOf(text: String): String {
    val t = text.trim().replace(Regex("(?i)/(player_api|get)\\.php.*$"), "").trimEnd('/')
    return if (t.isEmpty() || t.contains("://")) t else "http://$t"
}

// ---------- Xtream ----------
class Xtream(private val a: Account, private val cache: Cache? = null) {
    fun url(kind: Kind, id: String, ext: String): String {
        val who = "${enc(a.user)}/${enc(a.pass)}/$id"
        return when (kind) { Kind.LIVE -> "${a.server}/live/$who.m3u8"; Kind.MOVIE -> "${a.server}/movie/$who.${ext.ifEmpty { "mp4" }}"; Kind.SERIES -> "${a.server}/series/$who.${ext.ifEmpty { "mp4" }}" }
    }
    private fun api(query: String = "") = "${a.server}/player_api.php?username=${enc(a.user)}&password=${enc(a.pass)}$query"
    private suspend fun obj(query: String) = JSONObject(Net.text(api(query)))

    suspend fun check() {
        val o = try { obj("") } catch (e: CancellationException) { throw e } catch (e: HttpError) {
            throw ListError(if (e.code in listOf(401, 403)) "Usuário ou senha não conferem." else "O servidor respondeu com erro ${e.code}.")
        } catch (e: Exception) { throw ListError("Não consegui falar com esse servidor. Confira o endereço e a internet.") }
        val info = o.optJSONObject("user_info") ?: throw ListError("Esse endereço não parece ser de um servidor Xtream.")
        if (info.str("auth") != "1") throw ListError("Usuário ou senha não conferem.")
        if (info.str("status").let { it.equals("Expired", true) || it.equals("Banned", true) }) throw ListError("Essa conta está vencida ou bloqueada. Fale com o seu provedor.")
    }

    suspend fun load(fresh: Boolean = true): Catalog = coroutineScope {
        val vod = async { rows(fresh, "get_vod_streams") { f -> item(Kind.MOVIE, f, f["stream_id"]) } }
        val ser = async { rows(fresh, "get_series") { f -> item(Kind.SERIES, f, f["series_id"]) } }
        val live = async { rows(fresh, "get_live_streams") { f -> item(Kind.LIVE, f, f["stream_id"]) } }
        val cats = listOf("get_vod_categories", "get_series_categories", "get_live_categories").map { action ->
            async { rows(fresh, action) { f -> f["category_id"]?.let { Category(it, f["category_name"].orEmpty()) } } }
        }
        // Provedores repetem títulos e categorias; item repetido derruba as fileiras.
        val c = Catalog(vod.await().distinctBy { it.id }, ser.await().distinctBy { it.id }, group(live.await().distinctBy { it.id }), cats[0].await().distinctBy { it.id }, cats[1].await().distinctBy { it.id }, cats[2].await().distinctBy { it.id })
        if (c.empty) throw ListError("Entrei na conta, mas a lista veio vazia.")
        c
    }

    private fun item(kind: Kind, f: Map<String, String>, id: String?): Item? {
        if (id.isNullOrEmpty()) return null
        return Item(kind, id, f["name"].orEmpty().ifEmpty { f["title"].orEmpty() }.trim().ifEmpty { return null }, f["stream_icon"] ?: f["cover"].orEmpty(), f["category_id"].orEmpty(),
            f["container_extension"].orEmpty(), "",
            (f["added"] ?: f["last_modified"])?.toLongOrNull() ?: 0, f["backdrop_path"].orEmpty(), f["plot"].orEmpty().take(600), f["genre"].orEmpty(), (f["tmdb"] ?: f["tmdb_id"])?.toIntOrNull() ?: 0)
    }

    /** Listas têm dezenas de milhares de títulos: lê um por um, sem carregar o texto inteiro na memória. */
    private suspend fun <T> rows(fresh: Boolean, action: String, make: (Map<String, String>) -> T?): List<T> {
        val url = api("&action=$action")
        // Uma cópia estragada ou uma conexão que caiu não pode sumir com uma parte da lista: baixa de novo antes de desistir.
        repeat(2) { again ->
            try { return if (cache != null) cache.read(action, url, fresh || again > 0) { readRows(it, make) } else Net.open(url) { readRows(it, make) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { cache?.drop(action) }
        }
        return emptyList()
    }

    suspend fun episodes(item: Item): List<Episode> {
        val o = obj("&action=get_series_info&series_id=${item.id}")
        val seasons = o.optJSONObject("episodes")
        val lists = if (seasons != null) seasons.keys().asSequence().map { it to seasons.optJSONArray(it).objects() }.toList()
        else { val arr = o.optJSONArray("episodes"); (0 until (arr?.length() ?: 0)).map { "${it + 1}" to arr!!.optJSONArray(it).objects() } }
        return lists.flatMap { (s, eps) ->
            eps.mapIndexed { i, e ->
                val info = e.optJSONObject("info"); val num = e.optInt("episode_num", i + 1)
                Episode(e.str("id"), s.toIntOrNull() ?: e.optInt("season", 1), num, episodeTitle(e.str("title"), num),
                    "",
                    info?.str("movie_image").orEmpty(), info?.str("plot").orEmpty(), info?.optInt("duration_secs") ?: 0, e.str("container_extension"))
            }
        }.distinctBy { it.id }.sortedWith(compareBy({ it.season }, { it.num }))
    }
    suspend fun info(item: Item): JSONObject = (if (item.kind == Kind.SERIES) obj("&action=get_series_info&series_id=${item.id}") else obj("&action=get_vod_info&vod_id=${item.id}")).optJSONObject("info") ?: JSONObject()

    data class Show(val title: String, val start: Long, val end: Long)
    suspend fun guide(channel: Item): List<Show> = obj("&action=get_short_epg&limit=3&stream_id=${channel.id}").optJSONArray("epg_listings").objects().mapNotNull {
        val t = runCatching { String(android.util.Base64.decode(it.str("title"), 0)).trim() }.getOrDefault("")
        if (t.isEmpty()) null else Show(t, it.str("start_timestamp").toLongOrNull() ?: 0, it.str("stop_timestamp").toLongOrNull() ?: 0)
    }
}

private val EP_HEAD = Regex("""(?i)^.*S\d+\s*E\d+[\s:.\-–|]*""")
fun episodeTitle(raw: String, num: Int) = raw.replace(EP_HEAD, "").trim().ifEmpty { "Episódio $num" }

fun <T> readRows(input: InputStream, make: (Map<String, String>) -> T?): List<T> {
    val out = ArrayList<T>()
    JsonReader(input.bufferedReader()).use { r ->
        r.isLenient = true
        val obj = r.peek() == JsonToken.BEGIN_OBJECT
        // Texto solto é página de erro ou cópia estragada, e não uma lista vazia.
        if (r.peek() == JsonToken.STRING || r.peek() == JsonToken.NAME) throw java.io.IOException("não é uma lista")
        if (!obj && r.peek() != JsonToken.BEGIN_ARRAY) return out
        // Alguns painéis devolvem um objeto numerado no lugar da lista.
        if (obj) r.beginObject() else r.beginArray()
        while (r.hasNext()) {
            if (obj) r.nextName()
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
            val f = HashMap<String, String>(); r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                when (r.peek()) {
                    JsonToken.STRING, JsonToken.NUMBER -> f[k] = r.nextString()
                    JsonToken.BEGIN_ARRAY -> { r.beginArray(); while (r.hasNext()) if (r.peek() == JsonToken.STRING) { val v = r.nextString(); if (k !in f && v.startsWith("http")) f[k] = v } else r.skipValue(); r.endArray() }
                    else -> r.skipValue()
                }
            }
            r.endObject(); make(f)?.let(out::add)
        }
    }
    return out
}

// ---------- Canais: a mesma emissora em FHD, HD e SD vira uma linha só ----------
private val NOISE = Regex("""\b(4K|UHD|H265|HEVC|H264|FHD|HD|SD|TV|CANAL|VIP|ALTERNATIVO|LEG|DUB|SP|RJ|BR|SAT|NET|CLARO)\b""")
private val SPACES = Regex("""\s+""")
fun channelName(n: String) = n.uppercase().replace('|', ' ').replace(BRACKET, "").replace(Regex("[-:.]"), " ").replace(NOISE, "").replace(Regex("""\s\d+$"""), "").replace(Regex("[¹²³]"), "").replace(SPACES, " ").trim().ifEmpty { n }
private val BRACKET = Regex("""\[.*?]|\(.*?\)""")
fun group(list: List<Item>): List<Channel> = list.groupBy { channelName(it.name) }.map { (n, v) -> Channel(nice(n), v.firstOrNull { it.cover.isNotEmpty() }?.cover.orEmpty(), v[0].cat, v) }
private fun nice(n: String) = n.split(' ').joinToString(" ") { w -> if (w.length <= 3) w else w.lowercase().replaceFirstChar(Char::uppercase) }
private val QUALITY = Regex("""(?i)\b(4K|UHD|FHD|HD|SD|H265|HEVC)\b""")
fun quality(i: Item, at: Int) = QUALITY.find(i.name)?.value?.uppercase() ?: "Opção ${at + 1}"

// ---------- M3U ----------
private val EP = Regex("""(?i)^(.*?)[\s\-–|:.]*\bS(\d{1,2})\s*[.\-]?\s*E(\d{1,4})\b[\s\-–|:.]*(.*)$""")
private val FILE = Regex("""(?i)\.(mp4|mkv|avi|mov|m4v|webm)$""")
private val PANEL = Regex("""(?i)^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.ts)?$""")
private fun hash(s: String): String { var h = 1125899906842597L; for (c in s) h = 31 * h + c.code; return java.lang.Long.toUnsignedString(h, 36) }
private fun attr(line: String, name: String): String {
    val i = line.indexOf("$name=\"", ignoreCase = true); if (i < 0) return ""
    val from = i + name.length + 2; val to = line.indexOf('"', from); return if (to < 0) "" else line.substring(from, to).trim()
}

fun parseM3u(lines: BufferedReader): Catalog {
    val movies = ArrayList<Item>(); val live = ArrayList<Item>(); val series = LinkedHashMap<String, Item>(); val eps = HashMap<String, MutableList<Episode>>()
    val cats = Kind.entries.associateWith { LinkedHashMap<String, Category>() }
    var name = ""; var logo = ""; var group = ""; var seen = false
    fun cat(k: Kind) = cats.getValue(k).getOrPut(group.ifEmpty { "Outros" }) { Category("$k-${hash(group)}", group.ifEmpty { "Outros" }) }.id
    while (true) {
        val line = (lines.readLine() ?: break).trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                seen = true
                val rest = line.substring(line.lastIndexOf('"') + 1); val comma = rest.indexOf(',')
                name = (if (comma >= 0) rest.substring(comma + 1) else "").trim().ifEmpty { attr(line, "tvg-name") }; logo = attr(line, "tvg-logo"); group = attr(line, "group-title")
            }
            line.startsWith("#EXTGRP:", true) -> if (group.isEmpty()) group = line.substring(8).trim()
            line.isNotEmpty() && !line.startsWith("#") -> {
                val path = line.substringBefore('?'); val file = FILE.containsMatchIn(path); val e = if (file || path.contains("/series/", true)) EP.find(name) else null
                if (name.isNotEmpty() && line.startsWith("http", true)) when {
                    e != null -> {
                        val title = e.groupValues[1].trim().ifEmpty { group.ifEmpty { name } }; val id = "m" + hash(title.lowercase())
                        series.getOrPut(id) { Item(Kind.SERIES, id, title, logo, cat(Kind.SERIES)) }
                        val num = e.groupValues[3].toInt()
                        eps.getOrPut(id) { ArrayList() }.add(Episode(hash(line), e.groupValues[2].toInt(), num, e.groupValues[4].trim().ifEmpty { "Episódio $num" }, line))
                    }
                    file || path.contains("/movie/", true) -> movies.add(Item(Kind.MOVIE, hash(line), name, logo, cat(Kind.MOVIE), path.substringAfterLast('.', ""), line))
                    else -> live.add(Item(Kind.LIVE, hash(line), name, logo, cat(Kind.LIVE), url = PANEL.find(path)?.destructured?.let { (b, u, p, i) -> "$b/live/$u/$p/$i.m3u8" } ?: line))
                }
                name = ""
            }
        }
    }
    if (!seen) throw ListError("Este link não trouxe uma lista M3U.")
    val sorted = eps.mapValues { (_, l) -> l.distinctBy { it.id }.sortedWith(compareBy({ it.season }, { it.num })) }
    return Catalog(movies.distinctBy { it.id }, series.values.toList(), group(live.distinctBy { it.id }), cats.getValue(Kind.MOVIE).values.toList(), cats.getValue(Kind.SERIES).values.toList(), cats.getValue(Kind.LIVE).values.toList(), sorted)
}
suspend fun loadM3u(url: String, cache: Cache? = null, fresh: Boolean = true): Catalog = try {
    if (cache != null) cache.read("lista", url, fresh) { parseM3u(it.bufferedReader()) } else Net.open(url) { parseM3u(it.bufferedReader()) }
} catch (e: CancellationException) { throw e } catch (e: ListError) { throw e } catch (e: HttpError) { throw ListError("O endereço da lista respondeu com erro ${e.code}.")
} catch (e: Exception) { throw ListError("Não consegui baixar a lista. Confira o link e a internet.") }
